package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

@ExtendWith(MockitoExtension.class)
class ResponseSummaryMultiTest {
  @Mock JdbcTemplate db;

  @Test
  void multiDistributionUsesRespondentDenominatorAndLeavesUnansweredQuestionEmpty() {
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L))
        .thenReturn(List.of(Map.of("id", 10L)));
    when(db.queryForList("SELECT id FROM form_versions WHERE id=? AND form_id=?", 30L, 10L))
        .thenReturn(List.of(Map.of("id", 30L)));
    when(db.queryForList(contains("SELECT q.id AS questionId"), eq(30L)))
        .thenReturn(List.of(
            question(101L, "MULTI", "First multi question"),
            question(102L, "MULTI", "No selections")));
    when(db.queryForList(contains("FROM answer_options ao JOIN answers a"), eq(10L), eq(30L)))
        .thenReturn(List.of(
            Map.of("questionId", 101L, "label", "Development", "optionCount", 2L),
            Map.of("questionId", 101L, "label", "Quality assurance", "optionCount", 2L),
            Map.of("questionId", 101L, "label", "Production-like", "optionCount", 1L)));
    when(db.queryForList(contains("SELECT a.id,a.selected_option_id"), eq(10L), eq(30L), eq(101L)))
        .thenReturn(List.of(answer(1L), answer(2L)));
    when(db.queryForList(contains("SELECT a.id,a.selected_option_id"), eq(10L), eq(30L), eq(102L)))
        .thenReturn(List.of());

    ResponseController controller = new ResponseController(db);
    List<Map<String,Object>> result = controller.summary(10L, null, 30L, admin());

    assertEquals(2, result.get(0).get("answeredCount"));
    @SuppressWarnings("unchecked")
    List<Map<String,Object>> distribution = (List<Map<String,Object>>) result.get(0).get("distribution");
    assertEquals(3, distribution.size());
    assertEquals(100.0, distribution.get(0).get("pct"));
    assertEquals(100.0, distribution.get(1).get("pct"));
    assertEquals(50.0, distribution.get(2).get("pct"));
    assertEquals(250.0, distribution.stream().mapToDouble(row -> ((Number) row.get("pct")).doubleValue()).sum());
    assertEquals(List.of(), result.get(1).get("distribution"));
    assertEquals(0, result.get(1).get("answeredCount"));
  }

  private static Map<String,Object> question(long id, String type, String text) {
    Map<String,Object> q = new HashMap<>();
    q.put("questionId", id);
    q.put("externalId", null);
    q.put("sectionId", 11L);
    q.put("sectionCode", "A");
    q.put("sectionName", "Section A");
    q.put("dimensionName", "General");
    q.put("text", text);
    q.put("type", type);
    q.put("config", null);
    return q;
  }

  private static Map<String,Object> answer(long id) {
    Map<String,Object> answer = new HashMap<>();
    answer.put("id", id);
    answer.put("selected_option_id", null);
    answer.put("value_text", null);
    answer.put("value_number", null);
    answer.put("value_date", null);
    answer.put("label", null);
    answer.put("score", null);
    answer.put("is_na", null);
    return answer;
  }

  private static JwtAuthenticationToken admin() {
    Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("1").claim("role", "ADMIN").build();
    return new JwtAuthenticationToken(jwt);
  }
}
