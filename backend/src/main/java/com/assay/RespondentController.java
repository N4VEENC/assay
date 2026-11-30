package com.assay;

import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/respondent/assessments")
class RespondentController {
  private final RespondentAssessmentService service;

  RespondentController(RespondentAssessmentService service) { this.service = service; }

  @GetMapping
  List<Map<String, Object>> list(Authentication authentication) { return service.listFor(authentication); }

  @PostMapping("/{formId}/start")
  Map<String, Object> start(@PathVariable long formId, Authentication authentication) {
    return service.startAssigned(formId, authentication);
  }
}
