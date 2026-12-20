package com.assay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class InsightsRulesTest {
  private static final InsightsThresholds DEFAULTS = InsightsThresholds.fromSettings(null, 3.0);

  @Test
  void fixtureStatisticsFlagsRollupsAndPriorityListsMatchSpecification() {
    Map<String,Object> result = InsightsRules.analyze(fixture(), DEFAULTS);
    Map<String,Map<String,Object>> questions = byExternalId(result);

    Map<String,Object> q12 = questions.get("Q12");
    Map<String,Object> q12Stats = map(q12.get("stats"));
    assertEquals(2.0, q12Stats.get("mean"));
    assertEquals(2.0, q12Stats.get("median"));
    assertEquals(0.84, q12Stats.get("sd"));
    assertEquals(5, q12Stats.get("topTwoCount"));
    assertEquals(List.of("GAP"), flagCodes(q12));
    assertEquals("Mean 2.0 · target 3.0 · 5 of 20 (25%) rate 3 or 4", map(list(q12.get("flags")).get(0)).get("evidence"));

    Map<String,Object> q27 = questions.get("Q27");
    assertEquals(2.75, map(q27.get("stats")).get("mean"));
    assertEquals(1.37, map(q27.get("stats")).get("sd"));
    assertEquals(List.of("GAP", "SPLIT"), flagCodes(q27));

    Map<String,Object> q31 = questions.get("Q31");
    assertEquals(3.4, map(q31.get("stats")).get("mean"));
    assertEquals(List.of("STRENGTH"), flagCodes(q31));

    Map<String,Object> q40 = questions.get("Q40");
    assertEquals(14, map(q40.get("stats")).get("numericCount"));
    assertEquals(2.36, map(q40.get("stats")).get("mean"));
    assertEquals(6, map(q40.get("stats")).get("dontKnowCount"));
    assertEquals(List.of("GAP", "LOW_CONFIDENCE"), flagCodes(q40));

    Map<String,Object> q8 = questions.get("Q8");
    assertEquals("Selenium", map(q8.get("top")).get("label"));
    assertEquals(List.of("CONSENSUS"), flagCodes(q8));
    Map<String,Object> q15 = questions.get("Q15");
    assertEquals(2.0, q15.get("averageSelected"));
    assertEquals(List.of("CHECKBOX_GAP", "WIDELY_ADOPTED"), flagCodes(q15));
    Map<String,Object> q18 = questions.get("Q18");
    Map<String,Object> numberStats = map(q18.get("stats"));
    assertEquals(1.0, numberStats.get("min"));
    assertEquals(4.0, numberStats.get("median"));
    assertEquals(6.2, numberStats.get("mean"));
    assertEquals(30.0, numberStats.get("max"));
    assertEquals(2.5, numberStats.get("q1"));
    assertEquals(7.5, numberStats.get("q3"));
    assertEquals(List.of(14, 4, 1, 0, 1), list(q18.get("bins")).stream().map(row -> ((Number) map(row).get("count")).intValue()).toList());
    assertEquals(List.of("OUTLIER"), flagCodes(q18));

    Map<String,Object> overall = map(result.get("overall"));
    assertEquals(2.65, overall.get("score"));
    assertEquals(4, overall.get("scoredQuestions"));
    assertEquals(1, overall.get("questionsAtOrAboveTarget"));
    assertEquals(3, overall.get("scoredSections"));
    assertEquals(1, overall.get("sectionsAtOrAboveTarget"));
    assertEquals(2.65, map(result.get("header")).get("overall"));

    List<Map<String,Object>> sections = list(result.get("sections")).stream().map(InsightsRulesTest::map).toList();
    assertEquals(2.38, sections.get(0).get("score"));
    assertEquals(3.4, sections.get(1).get("score"));
    assertEquals(2.36, sections.get(2).get("score"));
    Map<String,Object> automation = list(sections.get(0).get("dimensions")).stream().map(InsightsRulesTest::map).findFirst().orElseThrow();
    assertEquals(2.38, automation.get("score"));
    assertEquals(2.0, automation.get("questionMeanMin"));
    assertEquals(2.75, automation.get("questionMeanMax"));

    Map<String,Object> priority = map(result.get("priority"));
    assertEquals(List.of("Q12", "Q40", "Q27"), priorityIds(priority, "weakest"));
    assertEquals(List.of("Q31"), priorityIds(priority, "strongest"));
    assertEquals(List.of("Q27"), priorityIds(priority, "discuss"));
    assertEquals(List.of("Q40"), priorityIds(priority, "lowConfidence"));
    assertEquals(List.of("Q15"), priorityIds(priority, "checkboxGaps"));
    assertEquals(List.of("Q8"), priorityIds(priority, "consensus"));
  }

  @Test
  void thresholdParsingFallsBackForMissingAndInvalidValues() {
    InsightsThresholds thresholds = InsightsThresholds.fromSettings(Map.of(
        "strengthTopPct", 150, "splitSd", -1, "consensusPct", 80, "minRespondents", 0, "outlierIqr", "bad"), 4.0);
    assertEquals(4.0, thresholds.target());
    assertEquals(75.0, thresholds.strengthTopPct());
    assertEquals(1.1, thresholds.splitSd());
    assertEquals(80.0, thresholds.consensusPct());
    assertEquals(10, thresholds.minRespondents());
    assertEquals(1.5, thresholds.outlierIqr());
    assertEquals(40.0, InsightsThresholds.fromSettings(Map.of(), 3).noStandardPct());
  }

  @Test
  void percentageAndSplitBoundariesUseExactCounts() {
    assertFalse(InsightsRules.atLeast(14, 20, 75));
    assertTrue(InsightsRules.atLeast(15, 20, 75));
    assertTrue(InsightsRules.atLeast(16, 20, 75));
    assertTrue(InsightsRules.below(7, 20, 40));
    assertFalse(InsightsRules.below(8, 20, 40));
    assertFalse(InsightsRules.below(9, 20, 40));
    assertFalse(InsightsRules.atLeast(0, 0, 75));
    assertFalse(InsightsRules.below(0, 0, 75));

    assertFalse(InsightsRules.splitBySd(1.09, 1, 4, 1.1));
    assertTrue(InsightsRules.splitBySd(1.1, 1, 4, 1.1));
    assertTrue(InsightsRules.splitBySd(1.11, 1, 4, 1.1));
    assertFalse(InsightsRules.splitBySd(2.92, 1, 9, 1.1));
    assertTrue(InsightsRules.splitBySd(2.9333333333333336, 1, 9, 1.1));
    assertFalse(InsightsRules.splitBySd(0.1, 3, 5, 1.1));

    assertFalse(InsightsRules.splitByExtremes(4, 4, 20, 25));
    assertTrue(InsightsRules.splitByExtremes(5, 5, 20, 25));
    assertTrue(InsightsRules.splitByExtremes(6, 6, 20, 25));
    assertFalse(InsightsRules.splitByExtremes(1, 1, 0, 25));
  }

  @Test
  void flagRulesRespectTheSpecifiedBoundaries() {
    for (int count : List.of(14, 15, 16)) {
      Map<String,Object> single = analyzeOne(singleQuestionWithTop(count), 20);
      assertEquals(count >= 15, flagCodes(single).contains("CONSENSUS"));
    }
    for (int count : List.of(7, 8, 9)) {
      Map<String,Object> single = analyzeOne(singleQuestionWithTop(count), 20);
      assertEquals(count == 7, flagCodes(single).contains("NO_CLEAR_STANDARD"));
    }
    for (int topTwo : List.of(14, 15, 16)) {
      Map<String,Object> scale = analyzeOne(scaleQuestion(200 + topTwo, "SCALE", 1, 4,
          Map.of(1, 20 - topTwo, 4, topTwo), 20, 0, 30, 31), 20);
      assertEquals(topTwo >= 15, flagCodes(scale).contains("STRENGTH"));
    }
    for (int dontKnow : List.of(4, 5, 6)) {
      Map<String,Object> scale = analyzeOne(scaleQuestion(300 + dontKnow, "SCALE", 1, 4,
          Map.of(2, 20 - dontKnow), 20, dontKnow, 30, 31), 20);
      assertEquals(dontKnow >= 5, flagCodes(scale).contains("LOW_CONFIDENCE"));
    }
    for (int count : List.of(4, 5, 6)) {
      Map<String,Object> multi = analyzeOne(multiBoundaryQuestion(18, count), 20);
      assertEquals(count == 4, flagCodes(multi).contains("CHECKBOX_GAP"));
    }
    for (int count : List.of(14, 15, 16)) {
      Map<String,Object> multi = analyzeOne(multiBoundaryQuestion(count, count), 20);
      assertEquals(count >= 15, flagCodes(multi).contains("WIDELY_ADOPTED"));
    }
    for (double mean : List.of(2.99, 3.0, 3.01)) {
      int lowerCount = (int) Math.round((3.0 - mean) * 100);
      Map<Integer,Integer> counts = mean < 3 ? Map.of(2, lowerCount, 3, 100 - lowerCount)
          : mean == 3 ? Map.of(3, 100) : Map.of(3, 100 - (int) Math.round((mean - 3.0) * 100),
              4, (int) Math.round((mean - 3.0) * 100));
      Map<String,Object> scale = analyzeOne(scaleQuestion(400 + (int) Math.round(mean * 100), "SCALE", 1, 4, counts, 100, 0, 30, 31), 100);
      assertEquals(mean < 3, flagCodes(scale).contains("GAP"));
    }
  }

  @Test
  void smallSampleAndEmptyGeneralityFixtureReturnNullScores() {
    InsightsThresholds thresholds = InsightsThresholds.fromSettings(null, 3.0);
    assertTrue(map(InsightsRules.analyze(emptyFixture(9), thresholds).get("header")).get("smallSample").equals(true));
    assertFalse(map(InsightsRules.analyze(emptyFixture(10), thresholds).get("header")).get("smallSample").equals(true));
    assertFalse(map(InsightsRules.analyze(emptyFixture(11), thresholds).get("header")).get("smallSample").equals(true));

    Map<String,Object> empty = InsightsRules.analyze(emptyFixture(0), thresholds);
    assertNull(map(empty.get("overall")).get("score"));
    assertEquals(1, map(empty.get("header")).get("scaleMin"));
    assertEquals(4, map(empty.get("header")).get("scaleMax"));
    assertEquals(0, map(empty.get("header")).get("submitted"));
    assertTrue(list(empty.get("questions")).stream().allMatch(row -> flagCodes(map(row)).isEmpty()));
    assertNull(map(map(list(empty.get("questions")).get(0)).get("stats")).get("mean"));
    assertTrue(InsightsRules.splitBySd(2.94, 1, 9, 1.1));
  }

  @Test
  void singleAndMultiOnlyFormsHaveNullScoreRollupsButRetainFindings() {
    InsightQuestion single = singleQuestion(15, 5);
      InsightQuestion multi = multiQuestion(20);
    InsightsInput input = new InsightsInput(7, 2, 20, 20,
        List.of(new InsightSection(1, "A", "Only choices", 1)),
        List.of(new InsightDimension(2, 1, "Choices", 1)), List.of(single, multi));
    Map<String,Object> result = InsightsRules.analyze(input, DEFAULTS);
    assertNull(map(result.get("overall")).get("score"));
    assertNull(list(result.get("sections")).stream().map(InsightsRulesTest::map).findFirst().orElseThrow().get("score"));
    assertNull(list(map(list(result.get("sections")).get(0)).get("dimensions")).stream().map(InsightsRulesTest::map).findFirst().orElseThrow().get("score"));
    assertTrue(((Number) map(result.get("findings")).get("CONSENSUS")).intValue() > 0);
    assertTrue(((Number) map(result.get("findings")).get("CHECKBOX_GAP")).intValue() > 0);
  }

  @Test
  void identicalInputProducesIdenticalOutput() {
    Map<String,Object> first = InsightsRules.analyze(fixture(), DEFAULTS);
    Map<String,Object> second = InsightsRules.analyze(fixture(), DEFAULTS);
    assertEquals(first, second);
  }

  private static InsightsInput fixture() {
    List<InsightQuestion> questions = new ArrayList<>();
    questions.add(scaleQuestion(12, "SCALE", 1, 4, Map.of(1, 6, 2, 9, 3, 4, 4, 1), 20, 0, 10, 100));
    questions.add(scaleQuestion(27, "SCALE", 1, 4, Map.of(1, 7, 2, 1, 3, 2, 4, 10), 20, 0, 10, 100));
    questions.add(scaleQuestion(31, "SCALE", 1, 4, Map.of(2, 2, 3, 8, 4, 10), 20, 0, 11, 101));
    questions.add(scaleQuestion(40, "SCALE", 1, 4, Map.of(1, 3, 2, 5, 3, 4, 4, 2), 20, 6, 12, 102));
    questions.add(singleFixtureQuestion());
    questions.add(multiQuestion(20, 18, 14, 6, 2, 14, 105));
    questions.add(numberQuestion());
    return new InsightsInput(9, 3, 20, 20,
        List.of(new InsightSection(10, "A", "Test strategy", 1), new InsightSection(11, "B", "Delivery", 2),
            new InsightSection(12, "C", "Security", 3), new InsightSection(13, "D", "Operations", 4),
            new InsightSection(14, "E", "Environment", 5), new InsightSection(15, "F", "Runtime", 6)),
        List.of(new InsightDimension(100, 10, "Automation", 1), new InsightDimension(101, 11, "CI/CD", 1),
            new InsightDimension(102, 12, "Security", 1), new InsightDimension(104, 13, "Framework", 1),
            new InsightDimension(105, 14, "Test data", 1),
            new InsightDimension(106, 15, "Regression", 2)), questions);
  }

  private static InsightQuestion scaleQuestion(long id, String type, int min, int max, Map<Integer,Integer> values,
      int answered, int dontKnow, long sectionId, long dimensionId) {
    Map<String,Object> config = Map.of("min", min, "max", max, "labels", Map.of());
    int notApplicable = Math.max(0, answered - values.values().stream().mapToInt(Integer::intValue).sum() - dontKnow);
    return new InsightQuestion(id, "Q" + id, "Scale question " + id, type, sectionId, dimensionId, config, answered,
        values, dontKnow, notApplicable, Map.of(), Map.of(), List.of(), List.of());
  }

  private static InsightQuestion singleQuestion(int firstCount, int secondCount) {
    return singleQuestion(firstCount, secondCount, 30, 40);
  }

  private static InsightQuestion singleQuestion(int firstCount, int secondCount, long sectionId, long dimensionId) {
    List<InsightOption> options = List.of(new InsightOption(1, "First", 1, null, false),
        new InsightOption(2, "Second", 2, null, false));
    return new InsightQuestion(80 + firstCount, "Q8", "Primary framework", "SINGLE", sectionId, dimensionId,
        Map.of(), firstCount + secondCount, Map.of(), 0, 0, Map.of(1L, firstCount, 2L, secondCount), Map.of(), List.of(), options);
  }

  private static InsightQuestion singleFixtureQuestion() {
    List<InsightOption> options = List.of(new InsightOption(1, "Selenium", 1, null, false),
        new InsightOption(2, "Playwright", 2, null, false), new InsightOption(3, "Cypress", 3, null, false));
    return new InsightQuestion(88, "Q8", "Primary UI test framework", "SINGLE", 13, 104,
        Map.of(), 20, Map.of(), 0, 0, Map.of(1L, 15, 2L, 3, 3L, 2), Map.of(), List.of(), options);
  }

  private static InsightQuestion singleQuestionWithTop(int topCount) {
    int remainder = 20 - topCount;
    List<InsightOption> options = List.of(new InsightOption(1, "First", 1, null, false),
        new InsightOption(2, "Second", 2, null, false), new InsightOption(3, "Third", 3, null, false));
    return new InsightQuestion(81 + topCount, "Q81", "Choice boundary", "SINGLE", 30, 31, Map.of(), 20,
        Map.of(), 0, 0, Map.of(1L, topCount, 2L, (remainder + 1) / 2, 3L, remainder / 2), Map.of(), List.of(), options);
  }

  private static InsightQuestion multiQuestion(int answered) {
    return multiQuestion(answered, 18, 14, 6, 2, 30, 31);
  }

  private static InsightQuestion multiQuestion(int answered, int firstCount, int secondCount, int thirdCount,
      int fourthCount, long sectionId, long dimensionId) {
    List<InsightOption> options = List.of(new InsightOption(11, "Development", 1, null, false),
        new InsightOption(12, "Quality assurance", 2, null, false), new InsightOption(13, "Staging", 3, null, false),
        new InsightOption(14, "Production-like", 4, null, false));
    return new InsightQuestion(90, "Q15", "Test data environments", "MULTI", sectionId, dimensionId,
        Map.of(), answered, Map.of(), 0, 0, Map.of(), Map.of(11L, firstCount, 12L, secondCount, 13L, thirdCount, 14L, fourthCount),
        List.of(), options);
  }

  private static InsightQuestion multiBoundaryQuestion(int firstThreeCounts, int lowestCount) {
    List<InsightOption> options = List.of(new InsightOption(11, "A", 1, null, false),
        new InsightOption(12, "B", 2, null, false), new InsightOption(13, "C", 3, null, false),
        new InsightOption(14, "D", 4, null, false));
    return new InsightQuestion(91, "Q91", "Checkbox boundary", "MULTI", 30, 31, Map.of(), 20,
        Map.of(), 0, 0, Map.of(), Map.of(11L, firstThreeCounts, 12L, firstThreeCounts,
            13L, firstThreeCounts, 14L, lowestCount), List.of(), options);
  }

  private static InsightQuestion numberQuestion() {
    List<Double> values = List.of(1d, 1d, 2d, 2d, 2d, 3d, 3d, 3d, 4d, 4d, 4d, 5d, 5d, 6d, 7d, 8d, 9d, 10d, 15d, 30d);
    return new InsightQuestion(18, "Q18", "Days to run regression suite", "NUMBER", 15, 106,
        Map.of(), 20, Map.of(), 0, 0, Map.of(), Map.of(), values, List.of());
  }

  private static InsightsInput emptyFixture(int submitted) {
    InsightQuestion scale = scaleQuestion(501, "SCALE", 1, 9, Map.of(), 0, 0, 1, 1);
    InsightQuestion single = new InsightQuestion(502, "Q2", "Unanswered choice", "SINGLE", 1, 1,
        Map.of(), 0, Map.of(), 0, 0, Map.of(), Map.of(), List.of(),
        List.of(new InsightOption(1, "Yes", 1, null, false), new InsightOption(2, "No", 2, null, false)));
    return new InsightsInput(21, 1, submitted, null, List.of(new InsightSection(1, "A", "Empty", 1)),
        List.of(new InsightDimension(1, 1, "Unscored", 1)), List.of(scale, single));
  }

  private static Map<String,Object> analyzeOne(InsightQuestion question, int submitted) {
    InsightsInput input = new InsightsInput(1, 1, submitted, null,
        List.of(new InsightSection(question.sectionId(), "A", "Test", 1)),
        List.of(new InsightDimension(question.dimensionId(), question.sectionId(), "Dimension", 1)), List.of(question));
    return list(InsightsRules.analyze(input, DEFAULTS).get("questions")).stream().map(InsightsRulesTest::map).findFirst().orElseThrow();
  }

  private static Map<String,Map<String,Object>> byExternalId(Map<String,Object> result) {
    Map<String,Map<String,Object>> resultById = new LinkedHashMap<>();
    for (Object raw : list(result.get("questions"))) {
      Map<String,Object> row = map(raw);
      resultById.put(Objects.toString(row.get("externalId"), ""), row);
    }
    return resultById;
  }

  private static List<String> flagCodes(Map<String,Object> question) {
    return list(question.get("flags")).stream().map(InsightsRulesTest::map).map(flag -> (String) flag.get("code")).toList();
  }

  private static List<String> priorityIds(Map<String,Object> priority, String key) {
    return list(priority.get(key)).stream().map(InsightsRulesTest::map).map(row -> (String) row.get("externalId")).toList();
  }

  @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value) { return (Map<String,Object>) value; }
  @SuppressWarnings("unchecked") private static List<Object> list(Object value) { return (List<Object>) value; }
}
