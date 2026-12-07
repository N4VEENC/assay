package com.assay;

import jakarta.servlet.http.HttpServletResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.Deque;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
class AuthController {
  record Req(String name, String email, String password) {}
  record FirstPassword(String password) {}
  final JdbcTemplate db; final PasswordEncoder pe; final JwtEncoder enc;
  final Map<String,Deque<Instant>> failures=new ConcurrentHashMap<>();
  @Value("${app.cookie-secure}") boolean secure;

  AuthController(JdbcTemplate db, PasswordEncoder pe, JwtEncoder enc) { this.db = db; this.pe = pe; this.enc = enc; }

  @PostMapping("/register")
  @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
  Map<String, Object> register(@RequestBody Req r, HttpServletResponse res) {
    throw Util.err(403, "Respondent accounts are created by an admin");
  }

  @PostMapping("/login")
  Map<String, Object> login(@RequestBody Req r, HttpServletResponse res, HttpServletRequest request) {
    String key=(r.email()==null?"":r.email().trim().toLowerCase())+"|"+request.getRemoteAddr();
    Deque<Instant> attempts=failures.computeIfAbsent(key,k->new ConcurrentLinkedDeque<>());Instant cutoff=Instant.now().minus(Duration.ofMinutes(15));while(!attempts.isEmpty()&&attempts.peekFirst().isBefore(cutoff))attempts.pollFirst();
    if(attempts.size()>=5)throw Util.err(429,"Too many login attempts. Try again later.");
    List<Map<String, Object>> rows = db.queryForList("SELECT id,password_hash,status,must_change_password,temporary_password_expires_at FROM users WHERE email_normalized=?", r.email() == null ? "" : r.email().trim().toLowerCase());
    if (rows.isEmpty() || r.password() == null || !pe.matches(r.password(), (String) rows.get(0).get("password_hash")) || !"ACTIVE".equals(rows.get(0).get("status"))) { attempts.addLast(Instant.now());
      throw Util.err(401, "Invalid email or password");
    }
    attempts.clear();failures.remove(key);
    long id = ((Number) rows.get(0).get("id")).longValue();
    if (truthy(rows.get(0).get("must_change_password"))) {
      Timestamp expires = (Timestamp) rows.get(0).get("temporary_password_expires_at");
      if (expires == null || !expires.toInstant().isAfter(Instant.now())) throw Util.err(401, "Temporary password expired. Contact your admin.");
      return passwordChangeSession(id, (String) rows.get(0).get("password_hash"));
    }
    db.update("UPDATE users SET last_login_at=? WHERE id=?", Timestamp.from(Instant.now()), id);
    return session(id, res);
  }

  @PostMapping("/password/first-change")
  Map<String, Object> firstPasswordChange(@RequestBody FirstPassword body, Authentication authentication, HttpServletResponse res) {
    if (body == null || body.password() == null || body.password().length() < 8) throw Util.err(400, "Password must be at least 8 characters");
    if (!(authentication.getPrincipal() instanceof Jwt jwt) || !"PASSWORD_CHANGE".equals(jwt.getClaimAsString("purpose")))
      throw Util.err(403, "Password change is not allowed");
    long uid = Util.uid(authentication);
    List<Map<String, Object>> users = db.queryForList("SELECT password_hash,must_change_password,temporary_password_expires_at FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", uid);
    if (users.isEmpty() || !truthy(users.get(0).get("must_change_password"))) throw Util.err(401, "Password change session expired");
    Timestamp expires = (Timestamp) users.get(0).get("temporary_password_expires_at");
    if (expires == null || !expires.toInstant().isAfter(Instant.now())) throw Util.err(401, "Temporary password expired. Contact your admin.");
    String currentHash = (String) users.get(0).get("password_hash");
    if (!Util.sha(currentHash).equals(jwt.getClaimAsString("credential"))) throw Util.err(401, "Password change session expired");
    if (pe.matches(body.password(), currentHash)) throw Util.err(400, "Choose a password different from the temporary password");
    Timestamp activatedAt = Timestamp.from(Instant.now());
    int changed = db.update("UPDATE users SET password_hash=?,must_change_password=FALSE,temporary_password_expires_at=NULL,temporary_password_ciphertext=NULL,last_login_at=?,activated_at=? "
      + "WHERE id=? AND status='ACTIVE' AND must_change_password=TRUE AND password_hash=?",
      pe.encode(body.password()), activatedAt, activatedAt, uid, currentHash);
    if (changed != 1) throw Util.err(401, "Password change session expired");
    return session(uid, res);
  }

  @PostMapping("/refresh")
  Map<String, Object> refresh(@CookieValue(name = "assay_rt", required = false) String raw, @RequestHeader(value="X-Requested-With",required=false) String requested, HttpServletResponse res) {
    if(!"assay".equals(requested))throw Util.err(401,"Invalid refresh request");
    if (raw == null) throw Util.err(401, "No session");
    List<Map<String, Object>> rows = db.queryForList("SELECT r.id,r.user_id FROM refresh_tokens r JOIN users u ON u.id=r.user_id WHERE r.token_hash=? AND r.revoked_at IS NULL AND r.expires_at>? AND u.status='ACTIVE'", Util.sha(raw), Timestamp.from(Instant.now()));
    if (rows.isEmpty()) throw Util.err(401, "Session expired");
    if(db.update("UPDATE refresh_tokens SET revoked_at=? WHERE id=? AND revoked_at IS NULL", Timestamp.from(Instant.now()), rows.get(0).get("id"))!=1)throw Util.err(401,"Session expired");
    return session(((Number) rows.get(0).get("user_id")).longValue(), res);
  }

  @PostMapping("/logout")
  void logout(@CookieValue(name = "assay_rt", required = false) String raw, HttpServletResponse res) {
    if (raw != null) db.update("UPDATE refresh_tokens SET revoked_at=? WHERE token_hash=? AND revoked_at IS NULL", Timestamp.from(Instant.now()), Util.sha(raw));
    res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("assay_rt", "").httpOnly(true).secure(secure).sameSite("Lax").path("/api/auth").maxAge(0).build().toString());
    res.setStatus(204);
  }

  @GetMapping("/me")
  Map<String, Object> me(Authentication a) { return db.queryForMap("SELECT id,name,email,role FROM users WHERE id=?", Util.uid(a)); }

  private Map<String, Object> session(long uid, HttpServletResponse res) {
    Map<String, Object> u = db.queryForMap("SELECT id,name,email,role FROM users WHERE id=?", uid);
    String raw = Util.random(32);
    db.update("INSERT INTO refresh_tokens(user_id,token_hash,expires_at) VALUES(?,?,?)", uid, Util.sha(raw), Timestamp.from(Instant.now().plus(Duration.ofDays(7))));
    res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("assay_rt", raw).httpOnly(true).secure(secure).sameSite("Lax").path("/api/auth").maxAge(Duration.ofDays(7)).build().toString());
    Instant now = Instant.now();
    JwtClaimsSet c = JwtClaimsSet.builder().subject(String.valueOf(uid)).claim("role", u.get("role")).claim("email", u.get("email")).issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(15))).build();
    String token = enc.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), c)).getTokenValue();
    return Map.of("accessToken", token, "user", u);
  }

  private Map<String, Object> passwordChangeSession(long uid, String passwordHash) {
    Map<String, Object> user = db.queryForMap("SELECT id,name,email,role FROM users WHERE id=?", uid);
    Instant now = Instant.now();
    JwtClaimsSet claims = JwtClaimsSet.builder().subject(String.valueOf(uid)).claim("role", "PASSWORD_CHANGE")
        .claim("purpose", "PASSWORD_CHANGE").claim("credential", Util.sha(passwordHash)).issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(10))).build();
    String token = enc.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    return Map.of("mustChangePassword", true, "passwordChangeToken", token, "user", user);
  }

  private boolean truthy(Object value) { return Boolean.TRUE.equals(value) || value instanceof Number n && n.intValue() != 0; }
}
