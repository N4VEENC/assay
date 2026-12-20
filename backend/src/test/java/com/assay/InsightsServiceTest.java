package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class InsightsServiceTest {
  @Mock JdbcTemplate db;
  @Mock InsightsRepository repository;

  @Test
  void loadsOnlyTheSelectedVersionAndAppliesVersionSettings() {
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L))
        .thenReturn(List.of(Map.of("id", 10L)));
    when(db.queryForList("SELECT id,version_no AS versionNo,settings_json AS settings FROM form_versions WHERE id=? AND form_id=?", 30L, 10L))
        .thenReturn(List.of(Map.of("id", 30L, "versionNo", 3, "settings", "{\"target\":2.5,\"insights\":{\"consensusPct\":80}}")));
    when(db.queryForList("SELECT COALESCE(published_version_id,(SELECT MAX(v.id) FROM form_versions v WHERE v.form_id=f.id)) AS versionId FROM forms f WHERE f.id=?", 10L))
        .thenReturn(List.of(Map.of("versionId", 30L)));
    InsightsInput input = new InsightsInput(30, 3, 0, null, List.of(), List.of(), List.of());
    when(repository.load(10L, 30L, 3)).thenReturn(input);

    Map<String,Object> result = new InsightsService(db, repository).insights(10L, null, admin());

    assertEquals(2.5, map(result.get("thresholds")).get("target"));
    assertEquals(80.0, map(result.get("thresholds")).get("consensusPct"));
    assertEquals(30L, map(result.get("header")).get("versionId"));
    assertEquals(0, map(result.get("header")).get("submitted"));
    verify(repository).load(10L, 30L, 3);
  }

  @Test
  void nonOwnerAndForeignVersionReturnNotFound() {
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L)).thenReturn(List.of());
    ResponseStatusException ownerError = assertThrows(ResponseStatusException.class,
        () -> new InsightsService(db, repository).insights(10L, 30L, admin()));
    assertEquals(404, ownerError.getStatusCode().value());

    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L))
        .thenReturn(List.of(Map.of("id", 10L)));
    when(db.queryForList("SELECT id,version_no AS versionNo,settings_json AS settings FROM form_versions WHERE id=? AND form_id=?", 30L, 10L))
        .thenReturn(List.of());
    ResponseStatusException versionError = assertThrows(ResponseStatusException.class,
        () -> new InsightsService(db, repository).insights(10L, 30L, admin()));
    assertEquals(404, versionError.getStatusCode().value());
  }

  private static JwtAuthenticationToken admin() {
    Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("1").claim("role", "ADMIN").build();
    return new JwtAuthenticationToken(jwt);
  }

  @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value) { return (Map<String,Object>) value; }
}
