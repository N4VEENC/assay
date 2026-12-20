package com.assay;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AssayApplication.class, AuthController.class, FormController.class, BuilderController.class, FillController.class, ResponseController.class, RespondentController.class, RespondentAdminController.class})
@Import(SecurityConfig.class)
class SecurityRulesTest {
  @Autowired MockMvc mvc;
  @MockBean JdbcTemplate db;
  @MockBean InsightsService insightsService;
  @MockBean RespondentAssessmentService respondentAssessments;
  @MockBean RespondentAdminService respondentAdmin;
  @MockBean Importer importer;
  @MockBean JwtDecoder decoder;

  @Test void healthIsPublic() throws Exception { mvc.perform(get("/api/health")).andExpect(status().isOk()); }
  @Test void adminRouteRejectsMissingToken() throws Exception { mvc.perform(get("/api/forms/overview")).andExpect(status().isUnauthorized()); }
  @Test void adminRouteRejectsRespondentRole() throws Exception {
    mvc.perform(get("/api/forms/overview").with(jwt().jwt(j -> j.subject("2").claim("role","RESPONDENT"))))
      .andExpect(status().isForbidden());
  }
  @Test void builderResourcePathsRejectRespondentRole() throws Exception {
    for(String path:new String[]{"/api/sections/1","/api/dimensions/1","/api/questions/1"})
      mvc.perform(get(path).with(jwt().jwt(j->j.subject("2").claim("role","RESPONDENT")))).andExpect(status().isForbidden());
  }
  @Test void respondentPathsRejectAdminRole() throws Exception {
    mvc.perform(get("/api/submissions/1").with(jwt().jwt(j->j.subject("1").claim("role","ADMIN"))))
      .andExpect(status().isForbidden());
  }

  @Test void respondentAssessmentRoutesRejectMissingTokensAndAdmins() throws Exception {
    mvc.perform(get("/api/respondent/assessments")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/respondent/assessments")
        .with(jwt().jwt(j -> j.subject("1").claim("role", "ADMIN"))))
      .andExpect(status().isForbidden());
    mvc.perform(post("/api/respondent/assessments/10/start")
        .with(jwt().jwt(j -> j.subject("1").claim("role", "ADMIN"))))
      .andExpect(status().isForbidden());
  }

  @Test void respondentAccountAdministrationRejectsRespondentsAndAnonymousUsers() throws Exception {
    mvc.perform(get("/api/admin/respondents")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/respondents/2/temporary-password")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/respondents/2/temporary-password")
        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_RESPONDENT"))))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/respondents").with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
    mvc.perform(post("/api/admin/respondents").contentType("application/json").content("{\"name\":\"Ravi\",\"email\":\"ravi@example.com\"}")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
    mvc.perform(post("/api/admin/respondents/2/temporary-password")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
    mvc.perform(post("/api/admin/respondents/import").with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
  }

  @Test void publicRespondentRegistrationIsDisabled() throws Exception {
    mvc.perform(post("/api/auth/register").contentType("application/json")
        .content("{\"name\":\"Ravi\",\"email\":\"ravi@example.com\",\"password\":\"password123\"}"))
      .andExpect(status().isForbidden());
  }

  @Test void formAssignmentsRejectEmailsWithoutRespondentAccounts() throws Exception {
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=? AND deleted_at IS NULL", 10L, 1L))
      .thenReturn(List.of(Map.of("id", 10L)));
    when(db.queryForList("SELECT id FROM users WHERE email_normalized=? AND role='RESPONDENT' AND status='ACTIVE'", "ghost@example.com"))
      .thenReturn(List.of());

    mvc.perform(put("/api/forms/10/assignments").contentType("application/json")
        .content("{\"emails\":[\"ghost@example.com\"]}")
        .with(jwt().jwt(j -> j.subject("1").claim("role", "ADMIN")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
      .andExpect(status().isBadRequest());

    verify(db, never()).update("DELETE FROM form_assignments WHERE form_id=?", 10L);
  }

  @Test void firstPasswordChangeRejectsNormalAccessTokens() throws Exception {
    mvc.perform(post("/api/auth/password/first-change").contentType("application/json").content("{\"password\":\"password123\"}"))
      .andExpect(status().isUnauthorized());
    mvc.perform(post("/api/auth/password/first-change").contentType("application/json").content("{\"password\":\"password123\"}")
        .with(jwt().jwt(j -> j.subject("1").claim("role", "ADMIN"))))
      .andExpect(status().isForbidden());
    mvc.perform(post("/api/auth/password/first-change").contentType("application/json").content("{\"password\":\"password123\"}")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
  }

  @Test void adminCannotOpenOrDownloadAnUnsubmittedResponse() throws Exception {
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L))
      .thenReturn(List.of(Map.of("id", 10L)));
    for (String suffix : List.of("", "/export")) {
      mvc.perform(get("/api/forms/10/submissions/20" + suffix)
          .with(jwt().jwt(j -> j.subject("1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isNotFound());
    }
    verify(db).queryForList(contains("s.id=? AND s.form_id=? AND s.status='SUBMITTED'"), eq(20L), eq(10L));
    verify(db).queryForList(contains("sub.id=? AND sub.form_id=? AND sub.status='SUBMITTED'"), eq(20L), eq(10L));
  }

  @Test void archiveAndRestoreRequireFormOwnership() throws Exception {
    var owner = jwt().jwt(j -> j.subject("1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    var other = jwt().jwt(j -> j.subject("2")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    when(db.update(contains("deleted_at=?,status='CLOSED' WHERE id=? AND owner_id=?"), any(Timestamp.class), eq(10L), eq(1L))).thenReturn(1);
    when(db.update(contains("deleted_at=NULL,status='CLOSED' WHERE id=? AND owner_id=? AND deleted_at IS NOT NULL"), eq(10L), eq(1L))).thenReturn(1);
    mvc.perform(delete("/api/forms/10").with(other)).andExpect(status().isNotFound());
    mvc.perform(post("/api/forms/10/restore").with(other)).andExpect(status().isNotFound());
    mvc.perform(delete("/api/forms/10").with(owner)).andExpect(status().isNoContent());
    mvc.perform(post("/api/forms/10/restore").with(owner)).andExpect(status().isNoContent());
  }

  @Test void respondentCannotChangeAccountStatus() throws Exception {
    mvc.perform(put("/api/admin/respondents/2/status").contentType("application/json").content("{\"status\":\"DISABLED\"}")
        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_RESPONDENT"))))
        .andExpect(status().isForbidden());
  }

  @Test void formsOverviewOnlyOffersUsableShareLinks() throws Exception {
    var open = new HashMap<String, Object>(Map.of("id", 10L, "storedStatus", "PUBLISHED", "assignedCount", 0L, "copyToken", "open-link"));
    var closed = new HashMap<String, Object>(Map.of("id", 11L, "storedStatus", "CLOSED", "assignedCount", 0L, "copyToken", "closed-link"));
    var expired = new HashMap<String, Object>(Map.of("id", 12L, "storedStatus", "PUBLISHED", "assignedCount", 0L,
        "copyToken", "expired-link", "expiresAt", Timestamp.from(Instant.now().minusSeconds(60))));
    when(db.queryForList(contains("f.owner_id=? AND f.deleted_at IS NULL"), eq(1L))).thenReturn(List.of(open, closed, expired));

    mvc.perform(get("/api/forms/overview").with(jwt().jwt(j -> j.subject("1"))
        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].link").value(org.hamcrest.Matchers.endsWith("/f/open-link")))
        .andExpect(jsonPath("$[1].link").doesNotExist())
        .andExpect(jsonPath("$[2].link").doesNotExist());
  }

  @Test void longExportUsesEachSubmissionVersionAndNoCrossVersionQuestions() throws Exception {
    var owner = jwt().jwt(j -> j.subject("1").claim("role", "ADMIN")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L))
        .thenReturn(List.of(Map.of("id", 10L)));
    when(db.queryForList("SELECT id FROM form_versions WHERE id=? AND form_id=?", 30L, 10L))
        .thenReturn(List.of(Map.of("id", 30L)));
    when(db.queryForList(contains("SELECT s.id,s.version_id AS versionId"), eq(10L)))
        .thenReturn(List.of(Map.of("id", 50L, "versionId", 30L, "name", "John Smith", "email", "john@example.com", "status", "SUBMITTED", "submitted_at", "2026-12-09 10:13:00")));
    when(db.queryForList(contains("WHERE q.version_id=? ORDER BY s.sort_order,q.sort_order"), eq(30L)))
        .thenReturn(List.of(Map.of("id", 301L, "externalId", "A01", "text", "Name", "type", "SHORT", "section", "Profile", "dimension", "Respondent")));
    when(db.queryForList("SELECT id,selected_option_id,value_text,value_number,value_date,remarks FROM answers WHERE submission_id=? AND question_id=?", 50L, 301L))
        .thenReturn(List.of(new HashMap<String,Object>() {{ put("id",601L); put("value_text","John Smith"); put("selected_option_id",null); put("value_number",null); put("value_date",null); put("remarks",null); }}));

    mvc.perform(get("/api/forms/10/export?format=long&versionId=30").with(owner))
        .andExpect(status().isOk())
        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Content-Disposition", org.hamcrest.Matchers.containsString("responses-long.csv")));

    verify(db, never()).queryForList(contains("WHERE v.form_id=? ORDER BY v.version_no"), eq(10L));
  }

  @Test void savingQuestionUpdatesItsFormsActivity() throws Exception {
    when(db.queryForList(contains("q.*,f.id AS formId"), eq(20L), eq(1L)))
        .thenReturn(List.of(Map.of("formId", 10L, "section_id", 30L, "sort_order", 1)));
    when(db.queryForList("SELECT id FROM dimensions WHERE id=? AND section_id=?", 40L, 30L))
        .thenReturn(List.of(Map.of("id", 40L)));

    mvc.perform(put("/api/questions/20").contentType("application/json")
        .content("{\"text\":\"Updated question\",\"type\":\"SHORT\",\"dimensionId\":40}")
        .with(jwt().jwt(j -> j.subject("1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isOk());
    verify(db).update(eq("UPDATE forms SET updated_at=? WHERE id=?"), any(Timestamp.class), eq(10L));
  }

  @Test void archivedFormOwnerCanPreviewAndExport() throws Exception {
    var owner = jwt().jwt(j -> j.subject("1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    var other = jwt().jwt(j -> j.subject("2")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    var form = new HashMap<String, Object>(Map.of("id", 10L, "title", "Archived assessment", "assignedCount", 0L));
    var version = new HashMap<String, Object>(Map.of("id", 30L, "versionNo", 1, "status", "PUBLISHED", "settings", "{}"));
    when(db.queryForList(contains("f.deleted_at IS NOT NULL AND f.id=?"), eq(1L), eq(10L))).thenReturn(List.of(form));
    when(db.queryForList(contains("FROM form_versions WHERE form_id=? ORDER BY version_no DESC LIMIT 1"), eq(10L))).thenReturn(List.of(version));
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L)).thenReturn(List.of(Map.of("id", 10L)));
    when(db.queryForList("SELECT id FROM form_versions WHERE id=? AND form_id=?", 30L, 10L)).thenReturn(List.of(Map.of("id", 30L)));

    mvc.perform(get("/api/forms/10/builder").with(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.form.displayStatus").value("ARCHIVED"));
    mvc.perform(get("/api/forms/10/export?format=wide&versionId=30").with(owner)).andExpect(status().isOk());
    mvc.perform(get("/api/forms/10/builder").with(other)).andExpect(status().isNotFound());
    mvc.perform(get("/api/forms/10/export?format=wide&versionId=30").with(other)).andExpect(status().isNotFound());
    verify(db, never()).queryForList("SELECT id FROM form_versions WHERE form_id=? AND status='DRAFT'", 10L);
  }

  @Test void respondentCannotResumeArchivedSubmission() throws Exception {
    when(db.queryForList(contains("f.deleted_at"), eq(20L), eq(2L)))
        .thenReturn(List.of(Map.of("deleted_at", Timestamp.from(Instant.now()))));
    mvc.perform(get("/api/submissions/20").with(jwt().jwt(j -> j.subject("2"))
        .authorities(new SimpleGrantedAuthority("ROLE_RESPONDENT")))).andExpect(status().isGone());
  }

  @Test void disabledRespondentAccessTokenIsRejected() {
    var config = new SecurityConfig();
    var key = config.jwtKey("test-signing-key-long-enough-for-hs256");
    var actualDecoder = config.jwtDecoder(key, db);
    var claims = JwtClaimsSet.builder().subject("41").claim("role", "RESPONDENT")
        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    var token = config.jwtEncoder(key).encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims));
    when(db.queryForList("SELECT id FROM users WHERE id=? AND role='RESPONDENT' AND status='ACTIVE'", Long.class, 41L))
        .thenReturn(List.of(41L)).thenReturn(List.of());
    assertEquals("41", actualDecoder.decode(token.getTokenValue()).getSubject());
    assertThrows(JwtValidationException.class, () -> actualDecoder.decode(token.getTokenValue()));
  }

  @Test void publicLinkResumesExistingSubmissionWithoutAnAssignment() throws Exception {
    when(db.queryForList(contains("WHERE f.share_token=?"), eq("public-link")))
      .thenReturn(List.of(new HashMap<String,Object>() {{ put("id",10L); put("title","Public form"); put("description",""); put("status","PUBLISHED"); put("vid",4L); put("opens_at",null); put("expires_at",null); }}));
    when(db.queryForObject("SELECT COUNT(*) FROM form_assignments WHERE form_id=?", Integer.class, 10L))
      .thenReturn(0);
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", 10L, 2L))
        .thenReturn(List.of(Map.of("id",99L,"status","DRAFT","versionId",4L)));

    mvc.perform(post("/api/fill/public-link/start")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT").claim("email", "person@example.com"))
            .authorities(new SimpleGrantedAuthority("ROLE_RESPONDENT"))))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.submissionId").value(99L))
      .andExpect(jsonPath("$.status").value("DRAFT"));
  }

  @Test void permanentDeletionRejectsWrongRolesAndActiveForms() throws Exception {
    mvc.perform(delete("/api/forms/10/permanent")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());

    when(db.queryForObject("SELECT COUNT(*) FROM forms WHERE id=? AND owner_id=? AND deleted_at IS NOT NULL", Integer.class, 10L, 1L))
        .thenReturn(0);
    mvc.perform(delete("/api/forms/10/permanent")
        .with(jwt().jwt(j -> j.subject("1").claim("role", "ADMIN")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
      .andExpect(status().isNotFound());
  }

  @Test void permanentRespondentDeletionRejectsRespondentsAndAllowsAdmins() throws Exception {
    mvc.perform(delete("/api/admin/respondents/41/permanent")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());

    mvc.perform(delete("/api/admin/respondents/41/permanent")
        .with(jwt().jwt(j -> j.subject("1").claim("role", "ADMIN")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
      .andExpect(status().isNoContent());
    verify(respondentAdmin).deletePermanent(41L);
  }

  @Test void wideExportIncludesSubmittedResponsesAcrossVersions() throws Exception {
    var owner = jwt().jwt(j -> j.subject("1").claim("role", "ADMIN")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=?", 10L, 1L))
        .thenReturn(List.of(Map.of("id", 10L)));
    when(db.queryForList("SELECT id FROM form_versions WHERE id=? AND form_id=?", 30L, 10L))
        .thenReturn(List.of(Map.of("id", 30L)));
    when(db.queryForList(contains("WHERE s.form_id=? AND s.status='SUBMITTED'"), eq(10L)))
        .thenReturn(List.of(Map.of("id", 50L, "versionId", 20L, "name", "Older respondent", "email", "older@example.com", "status", "SUBMITTED", "submitted_at", "2026-12-09 10:13:00")));
    when(db.queryForList(contains("JOIN form_versions v ON v.id=q.version_id"), eq(10L)))
        .thenReturn(List.of(Map.of("id", 301L, "externalId", "A01", "text", "Name", "type", "SHORT")));
    when(db.queryForList(contains("FROM questions q LEFT JOIN answers a"), eq(50L), eq(20L)))
        .thenReturn(List.of(new HashMap<String,Object>() {{ put("externalId","A01"); put("questionId",301L); put("type","SHORT"); put("id",601L); put("selected_option_id",null); put("value_text","Karthik Rajan"); put("value_number",null); put("value_date",null); }}));
    when(db.queryForObject(contains("FROM answers a JOIN question_options"), eq(Object.class), eq(50L)))
        .thenReturn(null);

    mvc.perform(get("/api/forms/10/export?format=wide&versionId=30").with(owner))
        .andExpect(status().isOk())
        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("Karthik Rajan")));
  }

  @Test void pendingPasswordExportRequiresAdminRole() throws Exception {
    mvc.perform(get("/api/admin/respondents/export/pending-passwords"))
      .andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/respondents/export/pending-passwords")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))
            .authorities(new SimpleGrantedAuthority("ROLE_RESPONDENT"))))
      .andExpect(status().isForbidden());
  }
}
