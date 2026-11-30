package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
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

  @Test void startingAnotherUsersAssignmentReturnsNotFoundBeforeLookingUpSubmission() {
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com")))
        .thenReturn(List.of());

    ResponseStatusException error = assertThrows(ResponseStatusException.class,
        () -> service.startAssigned(10L, respondent()));

    assertEquals(404, error.getStatusCode().value());
    verify(db).queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com"));
  }

  @Test void assignedStartResumesTheExistingSubmission() {
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com")))
        .thenReturn(List.of(Map.of("id", 10L, "storedStatus", "PUBLISHED", "linkStatus", "ACTIVE",
            "versionId", 4L)));
    when(db.queryForList("SELECT id,status FROM submissions WHERE form_id=? AND user_id=?", 10L, 42L))
        .thenReturn(List.of(Map.of("id", 99L, "status", "DRAFT")));

    Map<String, Object> result = service.startAssigned(10L, respondent());

    assertEquals(99L, result.get("submissionId"));
    assertEquals("DRAFT", result.get("status"));
  }
}
