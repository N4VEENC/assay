package com.assay;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class RespondentAssessmentServiceTest {
  @Mock JdbcTemplate db;
  @InjectMocks RespondentAssessmentService service;

  private JwtAuthenticationToken respondent() {
    Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("42")
        .claim("email", " Person@Example.com ").build();
    return new JwtAuthenticationToken(jwt);
  }

  @Test void listUsesTheAuthenticatedUserAndNormalizedEmail() {
    when(db.queryForList(contains("WHERE fa.email=?"), eq(42L), eq("person@example.com")))
        .thenReturn(List.of());

    assertEquals(List.of(), service.listFor(respondent()));

    verify(db).queryForList(contains("LEFT JOIN submissions s ON s.form_id=f.id AND s.user_id=?"),
        eq(42L), eq("person@example.com"));
  }

  @Test void publicLinkSubmissionAppearsWithoutAnAssignment() {
    when(db.queryForList(contains("WHERE fa.email=?"), eq(42L), eq("person@example.com")))
        .thenReturn(List.of());
    when(db.queryForList(contains("FROM submissions s JOIN forms f"), eq("person@example.com"), eq(42L)))
        .thenReturn(List.of(Map.of(
            "formId", 10L,
            "title", "Public form",
            "storedStatus", "PUBLISHED",
            "linkStatus", "ACTIVE",
            "submissionId", 99L,
            "submissionStatus", "DRAFT",
            "totalCount", 5,
            "answeredCount", 2)));

    List<Map<String, Object>> result = service.listFor(respondent());

    assertEquals(1, result.size());
    assertEquals("Public form", result.get(0).get("title"));
    assertEquals(99L, result.get(0).get("submissionId"));
    assertEquals("DRAFT", result.get(0).get("submissionStatus"));
  }

  @Test void startingAnotherUsersAssignmentReturnsNotFoundBeforeLookingUpSubmission() {
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com")))
        .thenReturn(List.of());

    ResponseStatusException error = assertThrows(ResponseStatusException.class,
        () -> service.startAssigned(10L, respondent()));

    assertEquals(404, error.getStatusCode().value());
    verify(db).queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com"));
  }

  @Test void republishPreservesUnchangedCheckboxSelections() {
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com")))
        .thenReturn(List.of(Map.of("id", 10L, "storedStatus", "PUBLISHED", "linkStatus", "ACTIVE",
            "versionId", 4L)));
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", 10L, 42L))
        .thenReturn(List.of(Map.of("id", 99L, "status", "DRAFT", "versionId", 3L)));
    when(db.queryForMap("SELECT settings_json FROM form_versions WHERE id=?", 4L))
        .thenReturn(Map.of("settings_json", "{}"));
    when(db.queryForList("SELECT id,external_id AS externalId,question_text AS text,question_type AS type FROM questions WHERE version_id=?", 4L))
        .thenReturn(List.of(Map.of("id", 400L, "externalId", "M01", "type", "MULTI")));
    when(db.queryForList(contains("FROM answers a JOIN questions q"), eq(99L)))
        .thenReturn(List.of(Map.of("id", 501L, "externalId", "M01", "oldType", "MULTI")));
    when(db.queryForList(contains("FROM answer_options ao JOIN question_options"), eq(501L)))
        .thenReturn(List.of(Map.of("label", "Monolith", "rank_no", 1), Map.of("label", "Hybrid", "rank_no", 2)));
    when(db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1", Long.class, 400L, "Monolith"))
        .thenReturn(List.of(700L));
    when(db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1", Long.class, 400L, "Hybrid"))
        .thenReturn(List.of(701L));
    lenient().when(db.update(any(PreparedStatementCreator.class), any(KeyHolder.class))).thenAnswer(invocation -> {
      KeyHolder holder=invocation.getArgument(1);
      holder.getKeyList().add(Map.of("GENERATED_KEY", 502L));
      return 1;
    });

    Map<String, Object> result = service.startAssigned(10L, respondent());

    assertEquals(99L, result.get("submissionId"));
    assertEquals("DRAFT", result.get("status"));
    verify(db).queryForList(contains("FROM answer_options ao JOIN question_options"), eq(501L));
    verify(db).update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)", 502L, 700L, 1);
    verify(db).update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)", 502L, 701L, 2);
  }

  @Test void assignedStartResumesTheExistingSubmission() {
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com")))
        .thenReturn(List.of(Map.of("id", 10L, "storedStatus", "PUBLISHED", "linkStatus", "ACTIVE",
            "versionId", 4L)));
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", 10L, 42L))
        .thenReturn(List.of(Map.of("id", 99L, "status", "DRAFT", "versionId", 4L)));

    Map<String, Object> result = service.startAssigned(10L, respondent());

    assertEquals(99L, result.get("submissionId"));
    assertEquals("DRAFT", result.get("status"));
  }
}
