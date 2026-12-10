package com.assay;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import javax.crypto.spec.SecretKeySpec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class RespondentAdminServiceTest {
  @Mock JdbcTemplate db;
  @Mock PasswordEncoder passwords;
  RespondentAdminService service;
  TemporaryPasswordCipher cipher;

  @BeforeEach void setUp() throws Exception {
    cipher = new TemporaryPasswordCipher(new SecretKeySpec("test-key-for-temporary-password-encryption".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    service = new RespondentAdminService(db, passwords, cipher);
  }

  @Test void createNormalizesEmailAndReturnsTheGeneratedPassword() {
    when(db.queryForList("SELECT id FROM users WHERE email_normalized=?", "ravi@example.com")).thenReturn(List.of());
    when(passwords.encode(anyString())).thenReturn("bcrypt-hash");
    doAnswer(invocation -> {
      KeyHolder holder = invocation.getArgument(1);
      holder.getKeyList().add(Map.of("id", 41L));
      return 1;
    }).when(db).update(any(PreparedStatementCreator.class), any(KeyHolder.class));

    Map<String, Object> created = service.create(" Ravi Patel ", " Ravi@Example.com ");

    assertEquals(41L, created.get("id"));
    assertEquals("Ravi Patel", created.get("name"));
    assertEquals("ravi@example.com", created.get("email"));
    assertEquals("RESPONDENT", created.get("role"));
    assertTrue(((String) created.get("temporaryPassword")).length() >= 20);
    assertTrue(Instant.parse((String) created.get("temporaryPasswordExpiresAt")).isAfter(Instant.now()));
  }

  @Test void duplicateAccountEmailIsRejected() {
    when(db.queryForList("SELECT id FROM users WHERE email_normalized=?", "ravi@example.com"))
        .thenReturn(List.of(Map.of("id", 5L)));

    ResponseStatusException error = assertThrows(ResponseStatusException.class,
        () -> service.create("Ravi", "ravi@example.com"));

    assertEquals(409, error.getStatusCode().value());
    verifyNoInteractions(passwords);
  }

  @Test void csvValidationErrorsCreateNoAccounts() {
    when(db.queryForList(anyString(), eq(String.class), any(Object[].class))).thenReturn(List.of());
    String csv = "Name,Email ID\nRavi,ravi@example.com\nRavi Duplicate,RAVI@example.com\n";

    RespondentImportFailed error = assertThrows(RespondentImportFailed.class, () -> service.importCsv(csv));

    assertTrue(error.errors.stream().anyMatch(item -> item.get("message").toString().contains("Duplicate in this file")));
    verifyNoInteractions(passwords);
    verify(db, org.mockito.Mockito.never()).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
  }

  @Test void regeneratingPasswordRequiresChangeAndRevokesRefreshTokens() {
    when(db.queryForList("SELECT id,name,email FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", 41L))
        .thenReturn(List.of(Map.of("id", 41L, "name", "Ravi Patel", "email", "ravi@example.com")));
    when(passwords.encode(anyString())).thenReturn("new-bcrypt-hash");
    when(db.update(eq("UPDATE users SET password_hash=?,must_change_password=TRUE,temporary_password_expires_at=?,activated_at=NULL,temporary_password_ciphertext=? WHERE id=? AND status='ACTIVE'"),
        eq("new-bcrypt-hash"), any(Timestamp.class), anyString(), eq(41L))).thenReturn(1);
    when(db.update(eq("UPDATE refresh_tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL"), any(Timestamp.class), eq(41L))).thenReturn(1);

    Map<String, Object> generated = service.regenerate(41L);

    assertEquals("ravi@example.com", generated.get("email"));
    assertTrue(((String) generated.get("temporaryPassword")).length() >= 20);
    var encrypted = org.mockito.ArgumentCaptor.forClass(String.class);
    verify(db).update(contains("temporary_password_ciphertext=?"), eq("new-bcrypt-hash"), any(Timestamp.class), encrypted.capture(), eq(41L));
    assertTrue(!encrypted.getValue().equals(generated.get("temporaryPassword")));
    assertEquals(generated.get("temporaryPassword"), cipher.decrypt(encrypted.getValue(), "ravi@example.com"));
    verify(db).update(contains("refresh_tokens SET revoked_at=?"), any(Timestamp.class), eq(41L));
  }

  @Test void retrievesThePendingPasswordFromEncryptedStorage() {
    String email = "ravi@example.com";
    String password = "test-temporary-password";
    String query = "SELECT email_normalized,temporary_password_ciphertext,temporary_password_expires_at FROM users "
        + "WHERE id=? AND role='RESPONDENT' AND status='ACTIVE' AND must_change_password=TRUE AND temporary_password_ciphertext IS NOT NULL";
    when(db.queryForList(query, 41L)).thenReturn(List.of(Map.of("email_normalized", email,
        "temporary_password_ciphertext", cipher.encrypt(password, email),
        "temporary_password_expires_at", Timestamp.from(Instant.now().plusSeconds(60))))).thenReturn(List.of());
    assertEquals(password, service.temporaryPassword(41L).get("temporaryPassword"));
    assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.temporaryPassword(41L)).getStatusCode().value());
  }

  @Test void disablingRespondentRevokesRefreshTokens() {
    when(db.update("UPDATE users SET status=? WHERE id=? AND role='RESPONDENT' AND status=?", "DISABLED", 41L, "ACTIVE"))
        .thenReturn(1);
    service.setStatus(41L, "DISABLED");
    verify(db).update(contains("refresh_tokens SET revoked_at=?"), any(Timestamp.class), eq(41L));
  }

  @Test void reEnablingOnlyChangesADisabledRespondent() {
    String update = "UPDATE users SET status=? WHERE id=? AND role='RESPONDENT' AND status=?";
    when(db.update(update, "ACTIVE", 41L, "DISABLED")).thenReturn(1);
    service.setStatus(41L, "ACTIVE");
    verify(db).update(update, "ACTIVE", 41L, "DISABLED");
    assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.setStatus(1L, "ACTIVE")).getStatusCode().value());
  }

  @Test void permanentlyDeletingDisabledRespondentDeletesAssignmentsSubmissionsAndAccount() {
    when(db.queryForList("SELECT id,email_normalized FROM users WHERE id=? AND role='RESPONDENT' AND status='DISABLED'", 41L))
        .thenReturn(List.of(Map.of("id", 41L, "email_normalized", "ravi@example.com")));
    when(db.update("DELETE FROM users WHERE id=? AND role='RESPONDENT' AND status='DISABLED'", 41L)).thenReturn(1);
    when(db.update("DELETE FROM form_assignments WHERE email=?", "ravi@example.com")).thenReturn(1);
    when(db.update("DELETE FROM submissions WHERE user_id=?", 41L)).thenReturn(1);
    when(db.update("DELETE FROM refresh_tokens WHERE user_id=?", 41L)).thenReturn(1);

    service.deletePermanent(41L);

    verify(db).update("DELETE FROM form_assignments WHERE email=?", "ravi@example.com");
    verify(db).update("DELETE FROM submissions WHERE user_id=?", 41L);
    verify(db).update("DELETE FROM refresh_tokens WHERE user_id=?", 41L);
    verify(db).update("DELETE FROM users WHERE id=? AND role='RESPONDENT' AND status='DISABLED'", 41L);
  }

  @Test void permanentlyDeletingActiveRespondentIsRejected() {
    when(db.queryForList("SELECT id,email_normalized FROM users WHERE id=? AND role='RESPONDENT' AND status='DISABLED'", 41L))
        .thenReturn(List.of());

    assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.deletePermanent(41L)).getStatusCode().value());
  }

  @Test void exportsOnlyRecoverablePendingPasswordsAsProtectedCsv() {
    String email = "=ravi@example.com";
    String password = "test-temporary-password";
    when(db.queryForList("SELECT name,email_normalized,temporary_password_ciphertext,temporary_password_expires_at FROM users "
        + "WHERE role='RESPONDENT' AND status='ACTIVE' AND must_change_password=TRUE AND temporary_password_ciphertext IS NOT NULL "
        + "ORDER BY name,email_normalized"))
        .thenReturn(List.of(Map.of("name", "=Ravi Patel", "email_normalized", email,
            "temporary_password_ciphertext", cipher.encrypt(password, email),
            "temporary_password_expires_at", Timestamp.from(Instant.now().plusSeconds(3600)))));

    String csv = new String(service.exportPendingPasswordsCsv(), StandardCharsets.UTF_8);

    assertTrue(csv.startsWith("\uFEFF"));
    assertTrue(csv.contains("\"S.No\",\"Name\",\"Email\",\"Temporary Password\",\"Expires At\",\"Status\""));
    assertTrue(csv.contains("\"'=Ravi Patel\""));
    assertTrue(csv.contains("\"'=ravi@example.com\""));
    assertTrue(csv.contains("\"test-temporary-password\""));
    assertTrue(csv.contains("\"Pending password change\""));
  }

  @Test void acceptsCustomFutureTemporaryPasswordExpiry() {
    String expiry = Instant.now().plusSeconds(86400).toString();
    when(db.queryForList("SELECT id FROM users WHERE email_normalized=?", "ravi@example.com")).thenReturn(List.of());
    when(passwords.encode(anyString())).thenReturn("bcrypt-hash");
    doAnswer(invocation -> { KeyHolder holder = invocation.getArgument(1); holder.getKeyList().add(Map.of("id",41L)); return 1; })
      .when(db).update(any(PreparedStatementCreator.class), any(KeyHolder.class));

    Map<String,Object> created = service.create("Ravi","ravi@example.com",expiry);

    assertEquals(expiry, created.get("temporaryPasswordExpiresAt"));
  }

  @Test void rejectsPastTemporaryPasswordExpiry() {
    when(db.queryForList("SELECT id FROM users WHERE email_normalized=?", "ravi@example.com")).thenReturn(List.of());
    String past = Instant.now().minusSeconds(60).toString();
    ResponseStatusException error = assertThrows(ResponseStatusException.class,
      () -> service.create("Ravi","ravi@example.com",past));
    assertEquals(400,error.getStatusCode().value());
  }
}
