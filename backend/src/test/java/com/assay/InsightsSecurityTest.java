package com.assay;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ResponseController.class)
@Import(SecurityConfig.class)
class InsightsSecurityTest {
  @Autowired MockMvc mvc;
  @MockBean JdbcTemplate database;
  @MockBean InsightsService insightsService;

  @Test
  void insightsEndpointRequiresAdmin() throws Exception {
    mvc.perform(get("/api/forms/10/insights")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/forms/10/insights/export")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/forms/10/insights").with(jwt().jwt(jwt -> jwt.subject("2").claim("role", "RESPONDENT"))))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/forms/10/insights/export").with(jwt().jwt(jwt -> jwt.subject("2").claim("role", "RESPONDENT"))))
      .andExpect(status().isForbidden());
  }

  @Test
  void serviceNotFoundForNonOwnerAndForeignVersion() throws Exception {
    when(insightsService.insights(eq(10L), eq(null), any(Authentication.class)))
        .thenThrow(Util.err(404, "Form not found"));
    mvc.perform(get("/api/forms/10/insights").with(admin())).andExpect(status().isNotFound());
    mvc.perform(get("/api/forms/10/insights/export").with(admin())).andExpect(status().isNotFound());

    when(insightsService.insights(eq(10L), eq(99L), any(Authentication.class)))
        .thenThrow(Util.err(404, "Version not found"));
    mvc.perform(get("/api/forms/10/insights?versionId=99").with(admin())).andExpect(status().isNotFound());
    mvc.perform(get("/api/forms/10/insights/export?versionId=99").with(admin())).andExpect(status().isNotFound());
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor admin() {
    return jwt().jwt(token -> token.subject("1").claim("role", "ADMIN"))
        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
  }
}
