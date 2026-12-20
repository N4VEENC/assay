package com.assay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class InsightsRepository {
  private final JdbcTemplate db;

  InsightsRepository(JdbcTemplate db) {
    this.db = db;
  }

  InsightsInput load(long formId, long versionId, int versionNo) {
    List<Map<String,Object>> structure = db.queryForList(
        "SELECT sec.id AS sectionId,sec.code AS sectionCode,sec.name AS sectionName,sec.sort_order AS sectionOrder,"
        + "d.id AS dimensionId,d.name AS dimensionName,d.sort_order AS dimensionOrder,"
        + "q.id AS questionId,q.external_id AS externalId,q.question_text AS questionText,q.question_type AS questionType,"
        + "q.config_json AS config,q.sort_order AS questionOrder "
        + "FROM sections sec LEFT JOIN dimensions d ON d.section_id=sec.id "
        + "LEFT JOIN questions q ON q.dimension_id=d.id AND q.section_id=sec.id AND q.version_id=sec.version_id "
        + "WHERE sec.version_id=? ORDER BY sec.sort_order,d.sort_order,q.sort_order", versionId);
    List<Map<String,Object>> optionRows = db.queryForList(
        "SELECT o.id AS optionId,o.question_id AS questionId,o.label,o.sort_order AS sortOrder,o.score,o.is_na AS isNa "
        + "FROM question_options o JOIN questions q ON q.id=o.question_id WHERE q.version_id=? ORDER BY q.sort_order,o.sort_order", versionId);
    List<Map<String,Object>> answerRows = db.queryForList(
        "SELECT a.question_id AS questionId,a.selected_option_id AS optionId,o.label,COUNT(DISTINCT a.id) AS answerCount "
        + "FROM answers a JOIN questions q ON q.id=a.question_id JOIN submissions sub ON sub.id=a.submission_id "
        + "LEFT JOIN question_options o ON o.id=a.selected_option_id "
        + "WHERE sub.form_id=? AND sub.version_id=? AND sub.status='SUBMITTED' AND " + Util.HAS + " "
        + "GROUP BY a.question_id,a.selected_option_id,o.label,o.sort_order ORDER BY a.question_id,o.sort_order", formId, versionId);
    List<Map<String,Object>> scaleRows = db.queryForList(
        "SELECT a.question_id AS questionId,a.value_number AS valueNumber,COUNT(*) AS valueCount "
        + "FROM answers a JOIN questions q ON q.id=a.question_id JOIN submissions sub ON sub.id=a.submission_id "
        + "WHERE sub.form_id=? AND sub.version_id=? AND sub.status='SUBMITTED' AND q.question_type='SCALE' AND a.value_number IS NOT NULL "
        + "GROUP BY a.question_id,a.value_number ORDER BY a.question_id,a.value_number", formId, versionId);
    List<Map<String,Object>> specialRows = db.queryForList(
        "SELECT a.question_id AS questionId,a.value_text AS valueText,COUNT(*) AS valueCount "
        + "FROM answers a JOIN questions q ON q.id=a.question_id JOIN submissions sub ON sub.id=a.submission_id "
        + "WHERE sub.form_id=? AND sub.version_id=? AND sub.status='SUBMITTED' AND a.value_text IN ('DONT_KNOW','NOT_APPLICABLE') "
        + "GROUP BY a.question_id,a.value_text ORDER BY a.question_id,a.value_text", formId, versionId);
    List<Map<String,Object>> multiRows = db.queryForList(
        "SELECT a.question_id AS questionId,ao.option_id AS optionId,COUNT(*) AS optionCount "
        + "FROM answer_options ao JOIN answers a ON a.id=ao.answer_id JOIN questions q ON q.id=a.question_id "
        + "JOIN submissions sub ON sub.id=a.submission_id "
        + "WHERE sub.form_id=? AND sub.version_id=? AND sub.status='SUBMITTED' AND q.question_type='MULTI' "
        + "GROUP BY a.question_id,ao.option_id ORDER BY a.question_id,ao.option_id", formId, versionId);
    List<Map<String,Object>> numberRows = db.queryForList(
        "SELECT a.question_id AS questionId,a.value_number AS valueNumber "
        + "FROM answers a JOIN questions q ON q.id=a.question_id JOIN submissions sub ON sub.id=a.submission_id "
        + "WHERE sub.form_id=? AND sub.version_id=? AND sub.status='SUBMITTED' AND q.question_type='NUMBER' AND a.value_number IS NOT NULL "
        + "ORDER BY a.question_id,a.value_number", formId, versionId);
    Map<String,Object> header = db.queryForMap(
        "SELECT (SELECT COUNT(*) FROM submissions sub WHERE sub.form_id=? AND sub.version_id=? AND sub.status='SUBMITTED') AS submitted,"
        + "(SELECT COUNT(*) FROM form_assignments fa WHERE fa.form_id=?) AS assigned", formId, versionId, formId);

    Map<Long,Map<String,Object>> questionRows = new LinkedHashMap<>();
    Map<Long,InsightSection> sections = new LinkedHashMap<>();
    Map<Long,InsightDimension> dimensions = new LinkedHashMap<>();
    for (Map<String,Object> row : structure) {
      long sectionId = number(row.get("sectionId")).longValue();
      sections.putIfAbsent(sectionId, new InsightSection(sectionId, Objects.toString(row.get("sectionCode"), ""),
          Objects.toString(row.get("sectionName"), ""), number(row.get("sectionOrder")).intValue()));
      if (row.get("dimensionId") == null) continue;
      long dimensionId = number(row.get("dimensionId")).longValue();
      dimensions.putIfAbsent(dimensionId, new InsightDimension(dimensionId, sectionId,
          Objects.toString(row.get("dimensionName"), ""), number(row.get("dimensionOrder")).intValue()));
      if (row.get("questionId") != null) questionRows.putIfAbsent(number(row.get("questionId")).longValue(), row);
    }

    Map<Long,List<InsightOption>> optionsByQuestion = new HashMap<>();
    for (Map<String,Object> row : optionRows) {
      long qid = number(row.get("questionId")).longValue();
      optionsByQuestion.computeIfAbsent(qid, ignored -> new ArrayList<>()).add(new InsightOption(
          number(row.get("optionId")).longValue(), Objects.toString(row.get("label"), ""),
          number(row.get("sortOrder")).intValue(), row.get("score") == null ? null : number(row.get("score")).doubleValue(), truthy(row.get("isNa"))));
    }

    Map<Long,Integer> answeredCounts = new HashMap<>();
    Map<Long,Map<Long,Integer>> choiceCounts = new HashMap<>();
    for (Map<String,Object> row : answerRows) {
      long qid = number(row.get("questionId")).longValue();
      int count = number(row.get("answerCount")).intValue();
      answeredCounts.merge(qid, count, Integer::sum);
      if (row.get("optionId") != null) {
        choiceCounts.computeIfAbsent(qid, ignored -> new LinkedHashMap<>()).put(number(row.get("optionId")).longValue(), count);
      }
    }

    Map<Long,Map<Integer,Integer>> scaleCounts = new HashMap<>();
    for (Map<String,Object> row : scaleRows) {
      long qid = number(row.get("questionId")).longValue();
      scaleCounts.computeIfAbsent(qid, ignored -> new LinkedHashMap<>()).put(number(row.get("valueNumber")).intValue(), number(row.get("valueCount")).intValue());
    }
    Map<Long,Integer> dontKnowCounts = new HashMap<>(), notApplicableCounts = new HashMap<>();
    for (Map<String,Object> row : specialRows) {
      long qid = number(row.get("questionId")).longValue();
      if ("DONT_KNOW".equals(row.get("valueText"))) dontKnowCounts.put(qid, number(row.get("valueCount")).intValue());
      if ("NOT_APPLICABLE".equals(row.get("valueText"))) notApplicableCounts.put(qid, number(row.get("valueCount")).intValue());
    }
    Map<Long,Map<Long,Integer>> multiCounts = new HashMap<>();
    for (Map<String,Object> row : multiRows) {
      long qid = number(row.get("questionId")).longValue();
      multiCounts.computeIfAbsent(qid, ignored -> new LinkedHashMap<>()).put(number(row.get("optionId")).longValue(), number(row.get("optionCount")).intValue());
    }
    Map<Long,List<Double>> numberValues = new HashMap<>();
    for (Map<String,Object> row : numberRows) {
      long qid = number(row.get("questionId")).longValue();
      numberValues.computeIfAbsent(qid, ignored -> new ArrayList<>()).add(number(row.get("valueNumber")).doubleValue());
    }

    List<InsightQuestion> questions = new ArrayList<>();
    for (Map.Entry<Long,Map<String,Object>> entry : questionRows.entrySet()) {
      long id = entry.getKey();
      Map<String,Object> row = entry.getValue();
      questions.add(new InsightQuestion(id, row.get("externalId") == null ? null : row.get("externalId").toString(),
          Objects.toString(row.get("questionText"), ""), Objects.toString(row.get("questionType"), ""),
          number(row.get("sectionId")).longValue(), number(row.get("dimensionId")).longValue(),
          Util.jsonMap(row.get("config")), answeredCounts.getOrDefault(id, 0),
          scaleCounts.getOrDefault(id, Map.of()), dontKnowCounts.getOrDefault(id, 0),
          notApplicableCounts.getOrDefault(id, 0), choiceCounts.getOrDefault(id, Map.of()),
          multiCounts.getOrDefault(id, Map.of()), numberValues.getOrDefault(id, List.of()),
          optionsByQuestion.getOrDefault(id, List.of())));
    }
    int submitted = number(header.get("submitted")).intValue();
    int assignments = number(header.get("assigned")).intValue();
    return new InsightsInput(versionId, versionNo, submitted, assignments == 0 ? null : assignments,
        List.copyOf(sections.values()), List.copyOf(dimensions.values()), List.copyOf(questions));
  }

  private static java.math.BigDecimal number(Object value) {
    if (value instanceof java.math.BigDecimal decimal) return decimal;
    if (value instanceof Number number) return new java.math.BigDecimal(number.toString());
    return new java.math.BigDecimal(Objects.toString(value, "0"));
  }

  private static boolean truthy(Object value) {
    if (value instanceof Boolean bool) return bool;
    if (value instanceof Number number) return number.intValue() != 0;
    return "true".equalsIgnoreCase(Objects.toString(value, "")) || "1".equals(value);
  }
}
