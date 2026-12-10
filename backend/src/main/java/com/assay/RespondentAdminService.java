package com.assay;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RespondentAdminService {
  private static final Duration TEMPORARY_PASSWORD_LIFETIME = Duration.ofDays(7);
  private final JdbcTemplate db;
  private final PasswordEncoder passwords;
  private final TemporaryPasswordCipher temporaryPasswords;

  RespondentAdminService(JdbcTemplate db, PasswordEncoder passwords, TemporaryPasswordCipher temporaryPasswords) {
    this.db = db;
    this.passwords = passwords;
    this.temporaryPasswords = temporaryPasswords;
  }

  List<Map<String, Object>> list(String query, boolean disabled) {
    String term = "%" + (query == null ? "" : query.trim().toLowerCase(Locale.ROOT)) + "%";
    List<Map<String, Object>> rows = db.queryForList("SELECT id,name,email,status,must_change_password AS mustChangePassword,"
        + "temporary_password_expires_at AS temporaryPasswordExpiresAt,activated_at AS activatedAt,"
        + "(must_change_password AND temporary_password_ciphertext IS NOT NULL AND status='ACTIVE') AS hasTemporaryPassword,"
        + "created_at AS createdAt,last_login_at AS lastLoginAt "
        + "FROM users WHERE role='RESPONDENT' AND status=? AND (LOWER(name) LIKE ? OR email_normalized LIKE ?) "
        + "ORDER BY name,email", disabled ? "DISABLED" : "ACTIVE", term, term);
    for (Map<String, Object> row : rows) {
      Object value = row.get("hasTemporaryPassword");
      row.put("hasTemporaryPassword", Boolean.TRUE.equals(value) || value instanceof Number number && number.intValue() != 0);
    }
    return rows;
  }

  Map<String, Object> temporaryPassword(long id) {
    var rows = db.queryForList("SELECT email_normalized,temporary_password_ciphertext,temporary_password_expires_at FROM users "
        + "WHERE id=? AND role='RESPONDENT' AND status='ACTIVE' AND must_change_password=TRUE AND temporary_password_ciphertext IS NOT NULL", id);
    if (rows.isEmpty()) throw Util.err(404, "No temporary password is available");
    var row = rows.get(0);
    try {
      String password = temporaryPasswords.decrypt((String) row.get("temporary_password_ciphertext"), (String) row.get("email_normalized"));
      Timestamp expires = (Timestamp) row.get("temporary_password_expires_at");
      return Map.of("temporaryPassword", password, "temporaryPasswordExpiresAt", expires.toInstant().toString());
    } catch (IllegalStateException error) {
      throw Util.err(409, "Generate a new temporary password to replace this one");
    }
  }

  @Transactional
  void setStatus(long id, String status) {
    boolean disable = "DISABLED".equals(status);
    if (!disable && !"ACTIVE".equals(status)) throw Util.err(400, "Invalid account status");
    int changed = db.update("UPDATE users SET status=? WHERE id=? AND role='RESPONDENT' AND status=?",
        status, id, disable ? "ACTIVE" : "DISABLED");
    if (changed == 0) throw Util.err(404, "Respondent not found");
    if (disable) revokeRefreshTokens(id);
  }

  @Transactional
  Map<String, Object> create(String name, String email) {
    return create(name, email, null);
  }

  @Transactional
  Map<String, Object> create(String name, String email, String temporaryPasswordExpiresAt) {
    String cleanName = name == null ? "" : name.trim();
    if (cleanName.isEmpty() || cleanName.length() > 150) throw Util.err(400, "Name is required and must be 150 characters or fewer");
    String cleanEmail = normalizeEmail(email);
    if (cleanEmail.length() > 255 || !cleanEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw Util.err(400, "Enter a valid email address");
    if (!db.queryForList("SELECT id FROM users WHERE email_normalized=?", cleanEmail).isEmpty()) throw Util.err(409, "An account with this email already exists");
    return createWithTemporaryPassword(cleanName, cleanEmail, resolveExpiry(temporaryPasswordExpiresAt));
  }

  @Transactional
  Map<String, Object> importCsv(String csv) {
    return importCsv(csv, null);
  }

  @Transactional
  Map<String, Object> importCsv(String csv, String temporaryPasswordExpiresAt) {
    Timestamp expiresAt = resolveExpiry(temporaryPasswordExpiresAt);
    RespondentCsvImporter.Parsed parsed = RespondentCsvImporter.parse(csv);
    Set<String> emailSet = new LinkedHashSet<>();
    parsed.candidates().forEach(candidate -> emailSet.add(candidate.email()));
    Set<String> existingEmails = new LinkedHashSet<>();
    if (!emailSet.isEmpty()) {
      String placeholders = String.join(",", java.util.Collections.nCopies(emailSet.size(), "?"));
      existingEmails.addAll(db.queryForList("SELECT email_normalized FROM users WHERE email_normalized IN (" + placeholders + ")",
          String.class, emailSet.toArray()));
    }
    List<Map<String, Object>> errors = RespondentCsvImporter.existingEmailErrors(parsed, existingEmails, parsed.errors());
    if (!errors.isEmpty()) throw new RespondentImportFailed(errors);
    if (parsed.entries().isEmpty()) throw new RespondentImportFailed(List.of(Map.of("row", 1, "column", "File", "message", "File has no respondent rows")));

    List<Map<String, Object>> created = new java.util.ArrayList<>();
    for (RespondentCsvImporter.Entry entry : parsed.entries()) {
      Map<String, Object> account = createWithTemporaryPassword(entry.name(), entry.email(), expiresAt);
      Map<String, Object> summary = new java.util.LinkedHashMap<>();
      summary.put("id", account.get("id"));
      summary.put("name", account.get("name"));
      summary.put("email", account.get("email"));
      created.add(summary);
    }
    return Map.of("count", created.size(), "respondents", created);
  }

  @Transactional
  Map<String, Object> regenerate(long respondentId) {
    return regenerate(respondentId, null);
  }

  @Transactional
  Map<String, Object> regenerate(long respondentId, String temporaryPasswordExpiresAt) {
    List<Map<String, Object>> respondents = db.queryForList("SELECT id,name,email FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", respondentId);
    if (respondents.isEmpty()) throw Util.err(404, "Respondent not found");
    Map<String, Object> respondent = respondents.get(0);
    String password = Util.random(18);
    Timestamp expiresAt = resolveExpiry(temporaryPasswordExpiresAt);
    String encrypted = temporaryPasswords.encrypt(password, normalizeEmail((String) respondent.get("email")));
    int changed = db.update("UPDATE users SET password_hash=?,must_change_password=TRUE,temporary_password_expires_at=?,activated_at=NULL,temporary_password_ciphertext=? WHERE id=? AND status='ACTIVE'",
        passwords.encode(password), expiresAt, encrypted, respondentId);
    if (changed == 0) throw Util.err(404, "Respondent not found");
    revokeRefreshTokens(respondentId);
    return temporaryPasswordResponse(respondentId, respondent.get("name"), respondent.get("email"), password, expiresAt);
  }

  @Transactional
  void deletePermanent(long respondentId) {
    List<Map<String, Object>> respondents = db.queryForList(
        "SELECT id,email_normalized FROM users WHERE id=? AND role='RESPONDENT' AND status='DISABLED'",
        respondentId);
    if (respondents.isEmpty()) throw Util.err(404, "Disabled respondent not found");

    String email = (String) respondents.get(0).get("email_normalized");
    db.update("DELETE FROM form_assignments WHERE email=?", email);
    db.update("DELETE FROM submissions WHERE user_id=?", respondentId);
    db.update("DELETE FROM refresh_tokens WHERE user_id=?", respondentId);
    int deleted = db.update("DELETE FROM users WHERE id=? AND role='RESPONDENT' AND status='DISABLED'", respondentId);
    if (deleted == 0) throw Util.err(404, "Disabled respondent not found");
  }

  byte[] exportPendingPasswordsCsv() {
    List<Map<String, Object>> rows = db.queryForList("SELECT name,email_normalized,temporary_password_ciphertext,temporary_password_expires_at FROM users "
        + "WHERE role='RESPONDENT' AND status='ACTIVE' AND must_change_password=TRUE AND temporary_password_ciphertext IS NOT NULL "
        + "ORDER BY name,email_normalized");
    StringBuilder csv = new StringBuilder("\uFEFF");
    appendCsvRow(csv, List.of("S.No","Name","Email","Temporary Password","Expires At","Status"));
    int serial = 0;
    Instant now = Instant.now();
    for (Map<String, Object> row : rows) {
      String email = String.valueOf(row.get("email_normalized"));
      String password;
      try {
        password = temporaryPasswords.decrypt((String) row.get("temporary_password_ciphertext"), email);
      } catch (IllegalStateException | ClassCastException error) {
        continue;
      }
      Timestamp expires = (Timestamp) row.get("temporary_password_expires_at");
      String expiresAt = expires == null ? "" : expires.toInstant().toString();
      String status = expires == null || expires.toInstant().isAfter(now) ? "Pending password change" : "Expired";
      appendCsvRow(csv, List.of(String.valueOf(++serial), String.valueOf(row.get("name")), email, password, expiresAt, status));
    }
    return csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
  }

  private void appendCsvRow(StringBuilder csv, List<String> values) {
    csv.append(values.stream().map(this::csvCell).collect(java.util.stream.Collectors.joining(","))).append("\r\n");
  }

  private String csvCell(String value) {
    String safe = value == null ? "" : value;
    if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
    return "\"" + safe.replace("\"", "\"\"") + "\"";
  }

  private void revokeRefreshTokens(long id) {
    db.update("UPDATE refresh_tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL", Timestamp.from(Instant.now()), id);
  }

  private Map<String, Object> createWithTemporaryPassword(String name, String email, Timestamp expiresAt) {
    String password = Util.random(18);
    Timestamp expiry = expiresAt == null ? expiry() : expiresAt;
    try {
      long id = Util.insert(db, "INSERT INTO users(name,email,email_normalized,password_hash,role,status,must_change_password,temporary_password_expires_at,temporary_password_ciphertext) VALUES(?,?,?,?, 'RESPONDENT','ACTIVE',TRUE,?,?)",
          name, email, email, passwords.encode(password), expiry, temporaryPasswords.encrypt(password, email));
      return temporaryPasswordResponse(id, name, email, password, expiry);
    } catch (DuplicateKeyException e) {
      throw Util.err(409, "An account with this email already exists");
    }
  }

  private Map<String, Object> temporaryPasswordResponse(long id, Object name, Object email, String password, Timestamp expiresAt) {
    return Map.of("id", id, "name", name, "email", email, "role", "RESPONDENT", "temporaryPassword", password, "temporaryPasswordExpiresAt", expiresAt.toInstant().toString());
  }

  private Timestamp expiry() { return Timestamp.from(Instant.now().plus(TEMPORARY_PASSWORD_LIFETIME)); }
  private String normalizeEmail(String email) { return email == null ? "" : email.trim().toLowerCase(Locale.ROOT); }

  private Timestamp resolveExpiry(String temporaryPasswordExpiresAt) {
    if (temporaryPasswordExpiresAt == null || temporaryPasswordExpiresAt.isBlank()) return expiry();
    try {
      Timestamp expires = Timestamp.from(Instant.parse(temporaryPasswordExpiresAt));
      if (!expires.toInstant().isAfter(Instant.now())) throw Util.err(400, "Temporary password expiry must be in the future");
      return expires;
    } catch (DateTimeParseException e) {
      throw Util.err(400, "Invalid expiry date format, use ISO 8601 format");
    }
  }
}
