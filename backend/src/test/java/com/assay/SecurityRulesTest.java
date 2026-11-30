package com.assay;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {AssayApplication.class, AuthController.class, FormController.class, ResponseController.class, RespondentController.class, RespondentAdminController.class})
@Import(SecurityConfig.class)
class SecurityRulesTest {
  @Autowired MockMvc mvc;
  @MockBean JdbcTemplate db;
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
    mvc.perform(get("/api/admin/respondents").with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
    mvc.perform(post("/api/admin/respondents").contentType("application/json").content("{\"name\":\"Ravi\",\"email\":\"ravi@example.com\"}")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
    mvc.perform(post("/api/admin/respondents/2/temporary-password")
        .with(jwt().jwt(j -> j.subject("2").claim("role", "RESPONDENT"))))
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
    when(db.queryForList("SELECT id FROM forms WHERE id=? AND owner_id=? AND deleted_at IS NULL", 10L, 1L))
      .thenReturn(List.of(Map.of("id", 10L)));
    for (String suffix : List.of("", "/export")) {
      mvc.perform(get("/api/forms/10/submissions/20" + suffix)
          .with(jwt().jwt(j -> j.subject("1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isNotFound());
    }
    verify(db).queryForList(contains("s.id=? AND s.form_id=? AND s.status='SUBMITTED'"), eq(20L), eq(10L));
    verify(db).queryForList(contains("sub.id=? AND sub.form_id=? AND sub.status='SUBMITTED'"), eq(20L), eq(10L));
  }
}
