package com.assay;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
class InsightsService {
  private final JdbcTemplate db;
  private final InsightsRepository repository;

  InsightsService(JdbcTemplate db, InsightsRepository repository) {
    this.db = db;
    this.repository = repository;
  }

  Map<String,Object> insights(long formId, Long requestedVersionId, Authentication authentication) {
    Util.ownIncludingArchived(db, formId, authentication);
    long versionId = resolveVersion(formId, requestedVersionId);
    Map<String,Object> version = db.queryForList(
        "SELECT id,version_no AS versionNo,settings_json AS settings FROM form_versions WHERE id=? AND form_id=?",
        versionId, formId).stream().findFirst().orElseThrow(() -> Util.err(404, "Version not found"));
    Map<String,Object> settings = Util.jsonMap(version.get("settings"));
    Map<String,Object> insightSettings = settings == null ? null : Util.jsonMap(settings.get("insights"));
    double target = settings != null && settings.get("target") instanceof Number value
        && Double.isFinite(value.doubleValue()) ? value.doubleValue() : 3.0;
    InsightsThresholds thresholds = InsightsThresholds.fromSettings(insightSettings, target);
    InsightsInput input = repository.load(formId, versionId, ((Number) version.get("versionNo")).intValue());
    return InsightsRules.analyze(input, thresholds);
  }

  String exportCsv(Map<String,Object> result) {
    @SuppressWarnings("unchecked") Map<String,Object> header = (Map<String,Object>) result.get("header");
    @SuppressWarnings("unchecked") Map<String,Object> overall = (Map<String,Object>) result.get("overall");
    @SuppressWarnings("unchecked") List<Map<String,Object>> sections = (List<Map<String,Object>>) result.get("sections");
    @SuppressWarnings("unchecked") List<Map<String,Object>> questions = (List<Map<String,Object>>) result.get("questions");
    StringBuilder csv = new StringBuilder("\uFEFF");
    InsightsCsv.line(csv, List.of("Level", "Section", "Dimension", "Q_ID", "Question", "Type", "Answered", "Score or mean", "Flags", "Evidence"));
    InsightsCsv.line(csv, List.of("OVERALL", "", "", "", "", "", text(header.get("submitted")), text(overall.get("score")),
        joinedFlags(questions), joinedEvidence(questions)));
    if (((Number) header.get("submitted")).intValue() == 0) return csv.toString();

    for (Map<String,Object> section : sections) {
      List<Map<String,Object>> sectionQuestions = questions.stream()
          .filter(question -> Objects.equals(question.get("sectionId"), section.get("id"))).toList();
      String sectionName = sectionTitle(section);
      InsightsCsv.line(csv, List.of("SECTION", sectionName, "", "", "", "", "", text(section.get("score")),
          joinedFlags(sectionQuestions), joinedEvidence(sectionQuestions)));
      @SuppressWarnings("unchecked") List<Map<String,Object>> dimensions = (List<Map<String,Object>>) section.get("dimensions");
      for (Map<String,Object> dimension : dimensions) {
        List<Map<String,Object>> dimensionQuestions = sectionQuestions.stream()
            .filter(question -> Objects.equals(question.get("dimensionId"), dimension.get("id"))).toList();
        InsightsCsv.line(csv, List.of("DIMENSION", sectionName, text(dimension.get("name")), "", "", "", "",
            text(dimension.get("score")), joinedFlags(dimensionQuestions), joinedEvidence(dimensionQuestions)));
      }
    }
    for (Map<String,Object> question : questions) {
      Map<String,Object> section = sections.stream().filter(row -> Objects.equals(row.get("id"), question.get("sectionId"))).findFirst().orElse(Map.of());
      @SuppressWarnings("unchecked") List<Map<String,Object>> dimensions = (List<Map<String,Object>>) section.getOrDefault("dimensions", List.of());
      Map<String,Object> dimension = dimensions.stream().filter(row -> Objects.equals(row.get("id"), question.get("dimensionId"))).findFirst().orElse(Map.of());
      InsightsCsv.line(csv, List.of("QUESTION", sectionTitle(section), text(dimension.get("name")),
          Objects.toString(question.get("externalId"), "Q" + question.get("questionId")), text(question.get("text")),
          text(question.get("type")), text(question.get("answeredCount")), questionMean(question),
          joinedQuestionFlags(question), joinedQuestionEvidence(question)));
    }
    return csv.toString();
  }

  private static String questionMean(Map<String,Object> question) {
    if (question.get("score") != null) return text(question.get("score"));
    Object statsValue = question.get("stats");
    if (!(statsValue instanceof Map<?,?> stats)) return "";
    Object mean = stats.get("mean");
    return text(mean);
  }

  private static String joinedFlags(List<Map<String,Object>> questions) {
    return questions.stream().flatMap(question -> questionFlags(question).stream())
        .map(flag -> text(flag.get("label"))).distinct().reduce((a, b) -> a + " | " + b).orElse("");
  }

  private static String joinedEvidence(List<Map<String,Object>> questions) {
    return questions.stream().flatMap(question -> questionFlags(question).stream())
        .map(flag -> text(flag.get("evidence"))).distinct().reduce((a, b) -> a + " | " + b).orElse("");
  }

  private static String joinedQuestionFlags(Map<String,Object> question) {
    return questionFlags(question).stream().map(flag -> text(flag.get("label"))).reduce((a, b) -> a + " | " + b).orElse("");
  }

  private static String joinedQuestionEvidence(Map<String,Object> question) {
    return questionFlags(question).stream().map(flag -> text(flag.get("evidence"))).reduce((a, b) -> a + " | " + b).orElse("");
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String,Object>> questionFlags(Map<String,Object> question) {
    Object flags = question.get("flags");
    return flags instanceof List<?> list ? (List<Map<String,Object>>) list : List.of();
  }

  private static String sectionTitle(Map<String,Object> section) {
    String code = text(section.get("code"));
    String name = text(section.get("name"));
    return code.isBlank() ? name : code + " · " + name;
  }

  private static String text(Object value) { return value == null ? "" : value.toString(); }

  private long resolveVersion(long formId, Long requestedVersionId) {
    if (requestedVersionId != null) return requestedVersionId;
    return db.queryForList(
        "SELECT COALESCE(published_version_id,(SELECT MAX(v.id) FROM form_versions v WHERE v.form_id=f.id)) AS versionId FROM forms f WHERE f.id=?",
        formId).stream().findFirst().map(row -> row.get("versionId")).filter(Number.class::isInstance)
        .map(Number.class::cast).map(Number::longValue).orElseThrow(() -> Util.err(404, "Version not found"));
  }
}
