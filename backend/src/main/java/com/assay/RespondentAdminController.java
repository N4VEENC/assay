package com.assay;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin/respondents")
class RespondentAdminController {
  record CreateRequest(String name, String email, String temporaryPasswordExpiresAt) {}
  record StatusRequest(String status) {}
  record ExpiryRequest(String temporaryPasswordExpiresAt) {}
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
    return service.create(request == null ? null : request.name(), request == null ? null : request.email(),
        request == null ? null : request.temporaryPasswordExpiresAt());
  }

  @PostMapping(value = "/import", consumes = "multipart/form-data")
  @ResponseStatus(HttpStatus.CREATED)
  Map<String, Object> importCsv(@RequestParam("file") MultipartFile file,
      @RequestParam(value = "temporaryPasswordExpiresAt", required = false) String temporaryPasswordExpiresAt) throws IOException {
    return service.importCsv(new String(file.getBytes(), java.nio.charset.StandardCharsets.UTF_8), temporaryPasswordExpiresAt);
  }

  @ExceptionHandler(RespondentImportFailed.class)
  ResponseEntity<Map<String, Object>> importFailed(RespondentImportFailed error) {
    return ResponseEntity.status(422).body(Map.of("status", 422, "message", "Respondent import failed",
        "fieldErrors", List.of(), "importErrors", error.errors));
  }

  @PostMapping("/{id}/temporary-password")
  Map<String, Object> regenerate(@PathVariable long id, @RequestBody(required=false) ExpiryRequest request) {
    return service.regenerate(id, request == null ? null : request.temporaryPasswordExpiresAt());
  }

  @GetMapping("/{id}/temporary-password")
  ResponseEntity<Map<String, Object>> temporaryPassword(@PathVariable long id) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.temporaryPassword(id));
  }

  @DeleteMapping("/{id}/permanent")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deletePermanent(@PathVariable long id) { service.deletePermanent(id); }

  @GetMapping(value="/export/pending-passwords", produces="text/csv")
  ResponseEntity<byte[]> exportPendingPasswords() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"pending-temporary-passwords.csv\"")
        .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
        .body(service.exportPendingPasswordsCsv());
  }
}
