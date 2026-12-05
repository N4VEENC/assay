package com.assay;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RespondentAdminService {
  private static final Duration TEMPORARY_PASSWORD_LIFETIME = Duration.ofHours(48);
  private final JdbcTemplate db;
  private final PasswordEncoder passwords;

  RespondentAdminService(JdbcTemplate db, PasswordEncoder passwords) {
    this.db = db;
    this.passwords = passwords;
  }

  List<Map<String, Object>> list(String query) {
    String term = "%" + (query == null ? "" : query.trim().toLowerCase(Locale.ROOT)) + "%";
    return db.queryForList("SELECT id,name,email,must_change_password AS mustChangePassword,"
        + "temporary_password_expires_at AS temporaryPasswordExpiresAt,activated_at AS activatedAt,"
        + "created_at AS createdAt,last_login_at AS lastLoginAt "
        + "FROM users WHERE role='RESPONDENT' AND status='ACTIVE' AND (LOWER(name) LIKE ? OR email_normalized LIKE ?) "
        + "ORDER BY name,email", term, term);
  }

  @Transactional
  Map<String, Object> create(String name, String email) {
    String cleanName = name == null ? "" : name.trim();
    if (cleanName.isEmpty() || cleanName.length() > 150) throw Util.err(400, "Name is required and must be 150 characters or fewer");
    String cleanEmail = normalizeEmail(email);
    if (cleanEmail.length() > 255 || !cleanEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw Util.err(400, "Enter a valid email address");
    if (!db.queryForList("SELECT id FROM users WHERE email_normalized=?", cleanEmail).isEmpty()) throw Util.err(409, "An account with this email already exists");
    return createWithTemporaryPassword(cleanName, cleanEmail);
  }

  @Transactional
  Map<String, Object> regenerate(long respondentId) {
    List<Map<String, Object>> respondents = db.queryForList("SELECT id,name,email FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", respondentId);
    if (respondents.isEmpty()) throw Util.err(404, "Respondent not found");
    Map<String, Object> respondent = respondents.get(0);
    String password = Util.random(18);
    Timestamp expiresAt = expiry();
    db.update("UPDATE users SET password_hash=?,must_change_password=TRUE,temporary_password_expires_at=?,activated_at=NULL WHERE id=?", passwords.encode(password), expiresAt, respondentId);
    db.update("UPDATE refresh_tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL", Timestamp.from(Instant.now()), respondentId);
    return temporaryPasswordResponse(respondentId, respondent.get("name"), respondent.get("email"), password, expiresAt);
  }

  private Map<String, Object> createWithTemporaryPassword(String name, String email) {
    String password = Util.random(18);
    Timestamp expiresAt = expiry();
    try {
      long id = Util.insert(db, "INSERT INTO users(name,email,email_normalized,password_hash,role,status,must_change_password,temporary_password_expires_at) VALUES(?,?,?,?, 'RESPONDENT','ACTIVE',TRUE,?)",
          name, email, email, passwords.encode(password), expiresAt);
      return temporaryPasswordResponse(id, name, email, password, expiresAt);
    } catch (DuplicateKeyException e) {
      throw Util.err(409, "An account with this email already exists");
    }
  }

  private Map<String, Object> temporaryPasswordResponse(long id, Object name, Object email, String password, Timestamp expiresAt) {
    return Map.of("id", id, "name", name, "email", email, "role", "RESPONDENT", "temporaryPassword", password, "temporaryPasswordExpiresAt", expiresAt.toInstant().toString());
  }

  private Timestamp expiry() { return Timestamp.from(Instant.now().plus(TEMPORARY_PASSWORD_LIFETIME)); }
  private String normalizeEmail(String email) { return email == null ? "" : email.trim().toLowerCase(Locale.ROOT); }
}
