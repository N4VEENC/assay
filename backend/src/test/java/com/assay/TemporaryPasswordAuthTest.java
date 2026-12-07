package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class TemporaryPasswordAuthTest {
  @Mock JdbcTemplate db;
  @Mock PasswordEncoder passwords;
  @Mock JwtEncoder encoder;
  private AuthController controller;

  @BeforeEach void setUp() { controller = new AuthController(db, passwords, encoder); }

  @Test void validTemporaryPasswordReturnsOnlyAChangeChallenge() {
    Timestamp expires = Timestamp.from(Instant.now().plusSeconds(3600));
    when(db.queryForList("SELECT id,password_hash,status,must_change_password,temporary_password_expires_at FROM users WHERE email_normalized=?", "ravi@example.com"))
        .thenReturn(List.of(Map.of("id", 41L, "password_hash", "hash", "status", "ACTIVE", "must_change_password", true, "temporary_password_expires_at", expires)));
    when(passwords.matches("temp-secret", "hash")).thenReturn(true);
    when(db.queryForMap("SELECT id,name,email,role FROM users WHERE id=?", 41L))
        .thenReturn(Map.of("id", 41L, "name", "Ravi", "email", "ravi@example.com", "role", "RESPONDENT"));
    when(encoder.encode(any(JwtEncoderParameters.class))).thenReturn(jwt("challenge", 41L, "PASSWORD_CHANGE", "PASSWORD_CHANGE"));
    MockHttpServletResponse response = new MockHttpServletResponse();

    Map<String, Object> result = controller.login(new AuthController.Req(null, "Ravi@Example.com", "temp-secret"), response, new MockHttpServletRequest());

    assertEquals(true, result.get("mustChangePassword"));
    assertEquals("challenge", result.get("passwordChangeToken"));
    assertFalse(result.containsKey("accessToken"));
    assertEquals(null, response.getHeader("Set-Cookie"));
    verify(db, never()).update(eq("INSERT INTO refresh_tokens(user_id,token_hash,expires_at) VALUES(?,?,?)"), any(), any(), any());
  }

  @Test void expiredTemporaryPasswordCannotStartASession() {
    Timestamp expired = Timestamp.from(Instant.now().minusSeconds(1));
    when(db.queryForList("SELECT id,password_hash,status,must_change_password,temporary_password_expires_at FROM users WHERE email_normalized=?", "ravi@example.com"))
        .thenReturn(List.of(Map.of("id", 41L, "password_hash", "hash", "status", "ACTIVE", "must_change_password", true, "temporary_password_expires_at", expired)));
    when(passwords.matches("temp-secret", "hash")).thenReturn(true);

    ResponseStatusException error = assertThrows(ResponseStatusException.class,
        () -> controller.login(new AuthController.Req(null, "ravi@example.com", "temp-secret"), new MockHttpServletResponse(), new MockHttpServletRequest()));

    assertEquals(401, error.getStatusCode().value());
  }

  @Test void challengePasswordChangeCreatesANormalSession() {
    Timestamp expires = Timestamp.from(Instant.now().plusSeconds(3600));
    when(db.queryForList("SELECT password_hash,must_change_password,temporary_password_expires_at FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", 41L))
        .thenReturn(List.of(Map.of("password_hash", "temporary-hash", "must_change_password", true, "temporary_password_expires_at", expires)));
    when(passwords.encode("new-password-123")).thenReturn("new-hash");
    when(passwords.matches("new-password-123", "temporary-hash")).thenReturn(false);
    when(db.update(eq("UPDATE users SET password_hash=?,must_change_password=FALSE,temporary_password_expires_at=NULL,temporary_password_ciphertext=NULL,last_login_at=?,activated_at=? "
        + "WHERE id=? AND status='ACTIVE' AND must_change_password=TRUE AND password_hash=?"), eq("new-hash"), any(Timestamp.class), any(Timestamp.class), eq(41L), eq("temporary-hash"))).thenReturn(1);
    when(db.queryForMap("SELECT id,name,email,role FROM users WHERE id=?", 41L))
        .thenReturn(Map.of("id", 41L, "name", "Ravi", "email", "ravi@example.com", "role", "RESPONDENT"));
    when(db.update(eq("INSERT INTO refresh_tokens(user_id,token_hash,expires_at) VALUES(?,?,?)"), eq(41L), anyString(), any(Timestamp.class))).thenReturn(1);
    when(encoder.encode(any(JwtEncoderParameters.class))).thenReturn(jwt("access", 41L, "RESPONDENT", null));
    Authentication authentication = new JwtAuthenticationToken(jwt("challenge", 41L, "PASSWORD_CHANGE", "PASSWORD_CHANGE"));
    HttpServletResponse response = new MockHttpServletResponse();

    Map<String, Object> result = controller.firstPasswordChange(new AuthController.FirstPassword("new-password-123"), authentication, response);

    assertEquals("access", result.get("accessToken"));
    assertTrue(((HttpServletResponse) response).getHeader("Set-Cookie") != null);
    verify(db).update(eq("UPDATE users SET password_hash=?,must_change_password=FALSE,temporary_password_expires_at=NULL,temporary_password_ciphertext=NULL,last_login_at=?,activated_at=? "
        + "WHERE id=? AND status='ACTIVE' AND must_change_password=TRUE AND password_hash=?"), eq("new-hash"), any(Timestamp.class), any(Timestamp.class), eq(41L), eq("temporary-hash"));
  }

  @Test void firstPasswordChangeCannotReuseTemporaryPassword() {
    Timestamp expires = Timestamp.from(Instant.now().plusSeconds(3600));
    when(db.queryForList("SELECT password_hash,must_change_password,temporary_password_expires_at FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", 41L))
        .thenReturn(List.of(Map.of("password_hash", "temporary-hash", "must_change_password", true, "temporary_password_expires_at", expires)));
    when(passwords.matches("temporary-password", "temporary-hash")).thenReturn(true);
    Authentication authentication = new JwtAuthenticationToken(jwt("challenge", 41L, "PASSWORD_CHANGE", "PASSWORD_CHANGE"));

    ResponseStatusException error = assertThrows(ResponseStatusException.class,
        () -> controller.firstPasswordChange(new AuthController.FirstPassword("temporary-password"), authentication, new MockHttpServletResponse()));

    assertEquals(400, error.getStatusCode().value());
    verify(db, never()).update(eq("UPDATE users SET password_hash=?,must_change_password=FALSE,temporary_password_expires_at=NULL,temporary_password_ciphertext=NULL,last_login_at=?,activated_at=? "
        + "WHERE id=? AND status='ACTIVE' AND must_change_password=TRUE AND password_hash=?"), any(), any(), any(), any(), any());
  }

  @Test void firstPasswordChangeRejectsATokenIssuedBeforeReset() {
    Timestamp expires = Timestamp.from(Instant.now().plusSeconds(3600));
    when(db.queryForList("SELECT password_hash,must_change_password,temporary_password_expires_at FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", 41L))
        .thenReturn(List.of(Map.of("password_hash", "replacement-hash", "must_change_password", true, "temporary_password_expires_at", expires)));
    Authentication authentication = new JwtAuthenticationToken(jwt("challenge", 41L, "PASSWORD_CHANGE", "PASSWORD_CHANGE"));

    ResponseStatusException error = assertThrows(ResponseStatusException.class,
        () -> controller.firstPasswordChange(new AuthController.FirstPassword("new-password-123"), authentication, new MockHttpServletResponse()));

    assertEquals(401, error.getStatusCode().value());
  }

  private Jwt jwt(String token, long userId, String role, String purpose) {
    var builder = Jwt.withTokenValue(token).header("alg", "HS256").subject(String.valueOf(userId)).claim("role", role)
        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600));
    if (purpose != null) builder.claim("purpose", purpose).claim("credential", Util.sha("temporary-hash"));
    return builder.build();
  }
}
