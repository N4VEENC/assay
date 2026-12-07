package com.assay;

import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/respondents")
class RespondentAdminController {
  record CreateRequest(String name, String email) {}
  record StatusRequest(String status) {}
  private final RespondentAdminService service;

  RespondentAdminController(RespondentAdminService service) { this.service = service; }

  @GetMapping
  List<Map<String, Object>> list(@RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "false") boolean disabled) { return service.list(q, disabled); }

  @PutMapping("/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void status(@PathVariable long id, @RequestBody StatusRequest request) { service.setStatus(id, request.status()); }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Map<String, Object> create(@RequestBody CreateRequest request) {
    return service.create(request == null ? null : request.name(), request == null ? null : request.email());
  }

  @PostMapping("/{id}/temporary-password")
  Map<String, Object> regenerate(@PathVariable long id) { return service.regenerate(id); }

  @GetMapping("/{id}/temporary-password")
  ResponseEntity<Map<String, Object>> temporaryPassword(@PathVariable long id) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.temporaryPassword(id));
  }
}
