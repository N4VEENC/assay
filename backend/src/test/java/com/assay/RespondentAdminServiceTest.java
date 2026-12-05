package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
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
  @InjectMocks RespondentAdminService service;

  @Test void createNormalizesEmailAndReturnsTheGeneratedPasswordOnce() {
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

  @Test void regeneratingPasswordRequiresChangeAndRevokesRefreshTokens() {
    when(db.queryForList("SELECT id,name,email FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", 41L))
        .thenReturn(List.of(Map.of("id", 41L, "name", "Ravi Patel", "email", "ravi@example.com")));
    when(passwords.encode(anyString())).thenReturn("new-bcrypt-hash");
    when(db.update(eq("UPDATE users SET password_hash=?,must_change_password=TRUE,temporary_password_expires_at=?,activated_at=NULL WHERE id=?"),
        eq("new-bcrypt-hash"), any(Timestamp.class), eq(41L))).thenReturn(1);
    when(db.update(eq("UPDATE refresh_tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL"), any(Timestamp.class), eq(41L))).thenReturn(1);

    Map<String, Object> generated = service.regenerate(41L);

    assertEquals("ravi@example.com", generated.get("email"));
    assertTrue(((String) generated.get("temporaryPassword")).length() >= 20);
    verify(db).update(contains("activated_at=NULL"), eq("new-bcrypt-hash"), any(Timestamp.class), eq(41L));
    verify(db).update(contains("refresh_tokens SET revoked_at=?"), any(Timestamp.class), eq(41L));
  }
}
