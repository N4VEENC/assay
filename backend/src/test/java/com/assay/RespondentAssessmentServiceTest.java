package com.assay;

import java.util.LinkedHashMap;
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
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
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
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"),eq(10L),eq("person@example.com"))).thenReturn(List.of(Map.of("id",10L,"storedStatus","PUBLISHED","linkStatus","ACTIVE","versionId",4L)));
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?",10L,42L)).thenReturn(List.of(Map.of("id",99L,"status","DRAFT","versionId",3L)));
    when(db.queryForMap("SELECT settings_json FROM form_versions WHERE id=?",4L)).thenReturn(Map.of("settings_json","{}"));
    when(db.queryForList("SELECT q.id,q.external_id AS externalId,q.section_id AS sectionId,q.dimension_id AS dimensionId,q.question_text AS text,q.question_type AS type,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=? ORDER BY s.sort_order,q.sort_order",4L)).thenReturn(List.of(Map.of("id",400L,"externalId","M01","text","Architecture","type","MULTI","helpText","","mandatory",0,"validation","{}","config","{}","sectionCode","A","dimensionName","Profile")));
    Map<String,Object> oldAnswer=new LinkedHashMap<>();oldAnswer.put("id",501L);oldAnswer.put("oldQuestionId",300L);oldAnswer.put("externalId","M01");oldAnswer.put("text","Architecture");oldAnswer.put("oldType","MULTI");oldAnswer.put("helpText","");oldAnswer.put("mandatory",0);oldAnswer.put("validation","{}");oldAnswer.put("config","{}");oldAnswer.put("sectionCode","A");oldAnswer.put("dimensionName","Profile");oldAnswer.put("state","ANSWERED");
    when(db.queryForList("SELECT a.*,q.id AS oldQuestionId,q.external_id AS externalId,q.section_id AS oldSectionId,q.dimension_id AS oldDimensionId,q.question_text AS text,q.question_type AS oldType,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName,o.label AS selectedLabel FROM answers a JOIN questions q ON q.id=a.question_id JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE a.submission_id=?",99L)).thenReturn(List.of(oldAnswer));
    when(db.queryForList("SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order",300L)).thenReturn(List.of(Map.of("label","Monolith","score","1","is_na",false),Map.of("label","Hybrid","score","2","is_na",false)));
    when(db.queryForList("SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order",400L)).thenReturn(List.of(Map.of("label","Monolith","score","1","is_na",false),Map.of("label","Hybrid","score","2","is_na",false)));
    when(db.queryForList("SELECT o.label,ao.rank_no FROM answer_options ao JOIN question_options o ON o.id=ao.option_id WHERE ao.answer_id=? ORDER BY ao.rank_no",501L)).thenReturn(List.of(Map.of("label","Monolith","rank_no",1),Map.of("label","Hybrid","rank_no",2)));
    when(db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,400L,"Monolith")).thenReturn(List.of(700L));
    when(db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,400L,"Hybrid")).thenReturn(List.of(701L));
    lenient().when(db.update(any(PreparedStatementCreator.class),any(KeyHolder.class))).thenAnswer(i->{KeyHolder h=i.getArgument(1);h.getKeyList().add(Map.of("GENERATED_KEY",502L));return 1;});
    Map<String,Object> result=service.startAssigned(10L,respondent());
    assertEquals(99L,result.get("submissionId"));assertEquals("DRAFT",result.get("status"));
    verify(db).queryForList("SELECT o.label,ao.rank_no FROM answer_options ao JOIN question_options o ON o.id=ao.option_id WHERE ao.answer_id=? ORDER BY ao.rank_no",501L);
    verify(db).update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)",502L,700L,1);
    verify(db).update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)",502L,701L,2);
  }

  @Test void republishPreservesAnswersWithoutExternalId() {
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"), eq(10L), eq("person@example.com")))
        .thenReturn(List.of(Map.of("id", 10L, "storedStatus", "PUBLISHED", "linkStatus", "ACTIVE", "versionId", 4L)));
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", 10L, 42L))
        .thenReturn(List.of(Map.of("id", 99L, "status", "DRAFT", "versionId", 3L)));
    when(db.queryForMap("SELECT settings_json FROM form_versions WHERE id=?", 4L))
        .thenReturn(Map.of("settings_json", "{}"));
    when(db.queryForList(contains("SELECT q.id,q.external_id AS externalId,q.question_text AS text"), eq(4L)))
        .thenReturn(List.of(Map.of("id", 400L, "externalId", "", "text", "Architecture", "type", "SHORT", "sectionCode", "A", "dimensionName", "Profile")));
    when(db.queryForList(contains("FROM answers a JOIN questions q"), eq(99L)))
        .thenAnswer(invocation -> { Map<String,Object> oldAnswer=new LinkedHashMap<>(); oldAnswer.put("id",501L); oldAnswer.put("oldQuestionId",300L); oldAnswer.put("externalId",""); oldAnswer.put("text","Architecture"); oldAnswer.put("oldType","SHORT"); oldAnswer.put("helpText",""); oldAnswer.put("mandatory",0); oldAnswer.put("sectionCode","A"); oldAnswer.put("dimensionName","Profile"); oldAnswer.put("value_text","Microservices"); return List.of(oldAnswer); });
    when(db.queryForList("SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order", 300L)).thenReturn(List.of());
    when(db.queryForList("SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order", 400L)).thenReturn(List.of());
    lenient().when(db.update(any(PreparedStatementCreator.class), any(KeyHolder.class))).thenAnswer(invocation -> {
      KeyHolder holder=invocation.getArgument(1);
      holder.getKeyList().add(Map.of("GENERATED_KEY", 502L));
      return 1;
    });

    Map<String, Object> result = service.startAssigned(10L, respondent());

    assertEquals(99L, result.get("submissionId"));
  }

  @Test void republishClearsAnswerWhenQuestionTextChanges() {
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"),eq(10L),eq("person@example.com"))).thenReturn(List.of(Map.of("id",10L,"storedStatus","PUBLISHED","linkStatus","ACTIVE","versionId",4L)));
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?",10L,42L)).thenReturn(List.of(Map.of("id",99L,"status","DRAFT","versionId",3L)));
    when(db.queryForMap("SELECT settings_json FROM form_versions WHERE id=?",4L)).thenReturn(Map.of("settings_json","{}"));
    when(db.queryForList("SELECT q.id,q.external_id AS externalId,q.section_id AS sectionId,q.dimension_id AS dimensionId,q.question_text AS text,q.question_type AS type,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=? ORDER BY s.sort_order,q.sort_order",4L)).thenReturn(List.of(Map.of("id",400L,"externalId","M01","text","Architecture","type","SHORT","helpText","","mandatory",0,"validation","{}","config","{}","sectionCode","A","dimensionName","Profile")));
    Map<String,Object> oldAnswer=new LinkedHashMap<>();oldAnswer.put("id",501L);oldAnswer.put("oldQuestionId",300L);oldAnswer.put("externalId","M01");oldAnswer.put("text","Old question text");oldAnswer.put("oldType","SHORT");oldAnswer.put("helpText","");oldAnswer.put("mandatory",0);oldAnswer.put("validation","{}");oldAnswer.put("config","{}");oldAnswer.put("sectionCode","A");oldAnswer.put("dimensionName","Profile");oldAnswer.put("value_text","Existing answer");oldAnswer.put("state","ANSWERED");
    when(db.queryForList("SELECT a.*,q.id AS oldQuestionId,q.external_id AS externalId,q.section_id AS oldSectionId,q.dimension_id AS oldDimensionId,q.question_text AS text,q.question_type AS oldType,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName,o.label AS selectedLabel FROM answers a JOIN questions q ON q.id=a.question_id JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE a.submission_id=?",99L)).thenReturn(List.of(oldAnswer));
    when(db.queryForList("SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order",300L)).thenReturn(List.of());
    when(db.queryForList("SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order",400L)).thenReturn(List.of());

    Map<String,Object> result=service.startAssigned(10L,respondent());

    assertEquals(99L,result.get("submissionId"));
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
