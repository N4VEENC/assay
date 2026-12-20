package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class InsightsCsvTest {
  private final InsightsService service = new InsightsService(null, null);

  @Test
  void exportContainsHeaderAndEveryLevelAndPrefixesFormulaCells() {
    Map<String,Object> flag = Map.of("label", "Gap", "evidence", "Mean 2.0");
    List<Map<String,Object>> questions = List.of(
      question(1, "=SUM(A1)", flag), question(2, "+cmd", flag), question(3, "-cmd", flag), question(4, "@cmd", flag));
    Map<String,Object> dimension = Map.of("id", 20L, "name", "-Dimension", "score", 2.0, "dimensions", List.of());
    Map<String,Object> section = Map.of("id", 10L, "code", "A", "name", "+Section", "score", 2.0,
        "dimensions", List.of(dimension));
    Map<String,Object> result = Map.of("header", Map.of("submitted", 1), "overall", Map.of("score", 2.0),
        "sections", List.of(section), "questions", questions);

    String csv = service.exportCsv(result);

    assertTrue(csv.startsWith("\uFEFF\"Level\",\"Section\",\"Dimension\",\"Q_ID\",\"Question\",\"Type\",\"Answered\",\"Score or mean\",\"Flags\",\"Evidence\""));
    assertTrue(csv.contains("\"SECTION\",\"A · +Section\""));
    assertTrue(csv.contains("\"DIMENSION\",\"A · +Section\",\"'-Dimension\""));
    assertTrue(csv.contains("\"QUESTION\",\"A · +Section\",\"'-Dimension\",\"Q1\",\"'=SUM(A1)\""));
    assertTrue(csv.contains("\"Q2\",\"'+cmd\""));
    assertTrue(csv.contains("\"Q3\",\"'-cmd\""));
    assertTrue(csv.contains("\"Q4\",\"'@cmd\""));
    assertTrue(csv.contains("\"OVERALL\""));
    assertTrue(csv.contains("\"Gap\""));
  }

  @Test
  void emptyExportHasHeaderAndOverallOnly() {
    Map<String,Object> result = Map.of("header", Map.of("submitted", 0), "overall", Map.of("score", ""),
        "sections", List.of(), "questions", List.of());

    String[] lines = service.exportCsv(result).split("\r\n");

    assertEquals(2, lines.length);
    assertTrue(lines[0].startsWith("\uFEFF\"Level\""));
    assertTrue(lines[1].startsWith("\"OVERALL\""));
    assertFalse(lines[1].contains("SECTION"));
  }

  @Test
  void sharedCsvWriterPrefixesAllFormulaLeaders() {
    assertEquals("\"'=x\"", InsightsCsv.cell("=x"));
    assertEquals("\"'+x\"", InsightsCsv.cell("+x"));
    assertEquals("\"'-x\"", InsightsCsv.cell("-x"));
    assertEquals("\"'@x\"", InsightsCsv.cell("@x"));
  }

  private static Map<String,Object> question(long id, String text, Map<String,Object> flag) {
    return Map.of("questionId", id, "externalId", "Q" + id, "text", text, "type", "SCALE",
        "sectionId", 10L, "dimensionId", 20L, "answeredCount", 1, "score", 2.0,
        "stats", Map.of("mean", 2.0), "flags", List.of(flag));
  }
}