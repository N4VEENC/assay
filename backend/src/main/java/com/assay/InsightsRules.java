package com.assay;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

record InsightOption(long id, String label, int sortOrder, Double score, boolean isNa) { }
record InsightSection(long id, String code, String name, int sortOrder) { }
record InsightDimension(long id, long sectionId, String name, int sortOrder) { }
record InsightQuestion(long id, String externalId, String text, String type, long sectionId, long dimensionId,
    Map<String,Object> config, int answeredCount, Map<Integer,Integer> scaleCounts,
    int dontKnowCount, int notApplicableCount, Map<Long,Integer> choiceCounts,
    Map<Long,Integer> multiCounts, List<Double> numberValues, List<InsightOption> options) { }
record InsightsInput(long versionId, int versionNo, int submitted, Integer assigned,
    List<InsightSection> sections, List<InsightDimension> dimensions, List<InsightQuestion> questions) { }

final class InsightsRules {
  private static final List<String> FLAG_CODES = List.of("GAP", "STRENGTH", "SPLIT", "LOW_CONFIDENCE",
      "CONSENSUS", "NO_CLEAR_STANDARD", "CHECKBOX_GAP", "WIDELY_ADOPTED", "OUTLIER");
  private static final Map<String,String> FLAG_LABELS = Map.of(
      "GAP", "Gap", "STRENGTH", "Strength", "SPLIT", "Split opinion", "LOW_CONFIDENCE", "Low confidence",
      "CONSENSUS", "Consensus", "NO_CLEAR_STANDARD", "No clear standard", "CHECKBOX_GAP", "Gap (checkbox)",
      "WIDELY_ADOPTED", "Widely adopted", "OUTLIER", "Outlier");
  private static final Set<String> INCLUDED = Set.of("SCALE", "SINGLE", "DROPDOWN", "YES_NO", "LIKERT", "MULTI", "NUMBER");

  private InsightsRules() { }

  static boolean atLeast(int count, int n, double pct) {
    if (n <= 0) return false;
    BigDecimal left = BigDecimal.valueOf(count).multiply(BigDecimal.valueOf(100));
    BigDecimal right = BigDecimal.valueOf(n).multiply(BigDecimal.valueOf(pct));
    return left.compareTo(right) >= 0;
  }

  static boolean below(int count, int n, double pct) {
    if (n <= 0) return false;
    BigDecimal left = BigDecimal.valueOf(count).multiply(BigDecimal.valueOf(100));
    BigDecimal right = BigDecimal.valueOf(n).multiply(BigDecimal.valueOf(pct));
    return left.compareTo(right) < 0;
  }

  static Double mean(List<Double> values) {
    return values == null || values.isEmpty() ? null : values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
  }

  static Double median(List<Double> values) {
    if (values == null || values.isEmpty()) return null;
    List<Double> sorted = values.stream().sorted().toList();
    int mid = sorted.size() / 2;
    return sorted.size() % 2 == 0 ? (sorted.get(mid - 1).doubleValue() + sorted.get(mid).doubleValue()) / 2.0 : sorted.get(mid).doubleValue();
  }

  static Double populationSd(List<Double> values) {
    if (values == null || values.isEmpty()) return null;
    double mean = mean(values);
    double variance = values.stream().mapToDouble(value -> Math.pow(value - mean, 2)).sum() / values.size();
    return Math.sqrt(variance);
  }

  static double[] quartiles(List<Double> values) {
    if (values == null || values.size() < 2) return new double[] { Double.NaN, Double.NaN };
    List<Double> sorted = values.stream().sorted().toList();
    int middle = sorted.size() / 2;
    List<Double> lower = sorted.subList(0, middle);
    List<Double> upper = sorted.subList((sorted.size() + 1) / 2, sorted.size());
    return new double[] { median(lower), median(upper) };
  }

  static List<Map<String,Object>> bins(List<Double> values) {
    if (values == null || values.isEmpty()) return List.of();
    double min = values.stream().mapToDouble(Double::doubleValue).min().orElseThrow();
    double max = values.stream().mapToDouble(Double::doubleValue).max().orElseThrow();
    if (Double.compare(min, max) == 0) return List.of(bin(min, max, values.size()));
    double width = (max - min) / 5.0;
    int[] counts = new int[5];
    for (double value : values) {
      int index = Math.min(4, (int) Math.floor((value - min) / width));
      counts[index]++;
    }
    List<Map<String,Object>> result = new ArrayList<>();
    for (int i = 0; i < 5; i++) result.add(bin(min + i * width, i == 4 ? max : min + (i + 1) * width, counts[i]));
    return result;
  }

  private static Map<String,Object> bin(double from, double to, int count) {
    Map<String,Object> row = new LinkedHashMap<>();
    row.put("from", round2(from));
    row.put("to", round2(to));
    row.put("count", count);
    return row;
  }

  static boolean splitBySd(double sd, int min, int max, double threshold) {
    return Double.isFinite(sd) && sd >= threshold * (max - min) / 3.0;
  }

  static boolean splitByExtremes(int minCount, int maxCount, int numericCount, double threshold) {
    return atLeast(minCount, numericCount, threshold) && atLeast(maxCount, numericCount, threshold);
  }

  static Map<String,Object> analyze(InsightsInput input, InsightsThresholds thresholds) {
    List<Map<String,Object>> analyzed = new ArrayList<>();
    Map<Long,List<Double>> scoreValuesByQuestion = new LinkedHashMap<>();
    Map<Long,List<Map<String,Object>>> flagsByQuestion = new LinkedHashMap<>();
    Map<String,Integer> findings = new LinkedHashMap<>();
    FLAG_CODES.forEach(code -> findings.put(code, 0));

    for (InsightQuestion question : input.questions()) {
      if (!INCLUDED.contains(question.type())) continue;
      Map<String,Object> output = analyzeQuestion(question, input.submitted(), thresholds);
      analyzed.add(output);
      @SuppressWarnings("unchecked")
      List<Map<String,Object>> flags = (List<Map<String,Object>>) output.get("flags");
      flagsByQuestion.put(question.id(), flags);
      for (Map<String,Object> flag : flags) findings.compute((String) flag.get("code"), (key, value) -> value + 1);
      List<Double> scoreValues = scoreValues(question);
      if (!scoreValues.isEmpty()) scoreValuesByQuestion.put(question.id(), scoreValues);
    }

    Map<Long,List<InsightQuestion>> questionsByDimension = input.questions().stream().filter(q -> INCLUDED.contains(q.type()))
        .collect(Collectors.groupingBy(InsightQuestion::dimensionId, LinkedHashMap::new, Collectors.toList()));
    Map<Long,List<InsightQuestion>> questionsBySection = input.questions().stream().filter(q -> INCLUDED.contains(q.type()))
        .collect(Collectors.groupingBy(InsightQuestion::sectionId, LinkedHashMap::new, Collectors.toList()));

    List<Map<String,Object>> sectionRows = new ArrayList<>();
    Map<Long,Double> sectionScores = new LinkedHashMap<>();
    int scoredSections = 0;
    int sectionsAtOrAboveTarget = 0;
    int scoredQuestionCount = scoreValuesByQuestion.size();
    int questionsAtOrAboveTarget = 0;
    List<Double> allScores = new ArrayList<>();
    scoreValuesByQuestion.values().forEach(allScores::addAll);
    for (Map.Entry<Long,List<Double>> entry : scoreValuesByQuestion.entrySet()) {
      Double qMean = mean(entry.getValue());
      if (qMean != null && qMean >= thresholds.target()) questionsAtOrAboveTarget++;
    }

    for (InsightSection section : input.sections()) {
      List<InsightQuestion> sectionQuestions = questionsBySection.getOrDefault(section.id(), List.of());
      List<Double> secValues = sectionQuestions.stream().flatMap(q -> scoreValuesByQuestion.getOrDefault(q.id(), List.of()).stream()).toList();
      Double secScore = round2(mean(secValues));
      if (secScore != null) {
        scoredSections++;
        sectionsAtOrAboveTarget += secScore >= thresholds.target() ? 1 : 0;
        sectionScores.put(section.id(), secScore);
      }
      List<Map<String,Object>> dimensionRows = new ArrayList<>();
      for (InsightDimension dimension : input.dimensions().stream().filter(d -> d.sectionId() == section.id()).toList()) {
        dimensionRows.add(rollup(dimension.id(), dimension.name(), questionsByDimension.getOrDefault(dimension.id(), List.of()),
            scoreValuesByQuestion, flagsByQuestion, thresholds.target(), true));
      }
      Map<String,Object> row = rollup(section.id(), section.code(), sectionQuestions, scoreValuesByQuestion,
          flagsByQuestion, thresholds.target(), false);
      row.put("code", section.code());
      row.put("name", section.name());
      row.put("dimensions", dimensionRows);
      sectionRows.add(row);
    }

    Map<String,Object> overall = new LinkedHashMap<>();
    overall.put("score", round2(mean(allScores)));
    overall.put("target", thresholds.target());
    overall.put("scoredQuestions", scoredQuestionCount);
    overall.put("questionsAtOrAboveTarget", questionsAtOrAboveTarget);
    overall.put("scoredSections", scoredSections);
    overall.put("sectionsAtOrAboveTarget", sectionsAtOrAboveTarget);
    overall.put("lowestSection", sectionExtreme(input.sections(), sectionScores, false));
    overall.put("highestSection", sectionExtreme(input.sections(), sectionScores, true));

    int ignoredQuestions = (int) input.questions().stream().filter(q -> !INCLUDED.contains(q.type())).count();
    Map<String,Object> header = new LinkedHashMap<>();
    header.put("versionId", input.versionId());
    header.put("versionNo", input.versionNo());
    header.put("submitted", input.submitted());
    header.put("assigned", input.assigned());
    header.put("completionPct", input.assigned() == null || input.assigned() == 0 ? null
        : round1(input.submitted() * 100.0 / input.assigned()));
    header.put("overall", round2(mean(allScores)));
    header.put("target", thresholds.target());
    List<InsightQuestion> scoredScales = input.questions().stream()
      .filter(question -> "SCALE".equals(question.type()) && scoreValuesByQuestion.containsKey(question.id())).toList();
    int scaleMin = scoredScales.stream().map(question -> number(question.config() == null ? null : question.config().get("min"), 1).intValue())
      .min(Integer::compareTo).orElse(1);
    int scaleMax = scoredScales.stream().map(question -> number(question.config() == null ? null : question.config().get("max"), 4).intValue())
      .max(Integer::compareTo).orElse(4);
    header.put("scaleMin", scaleMin);
    header.put("scaleMax", scaleMax);
    header.put("smallSample", input.submitted() < thresholds.minRespondents());
    header.put("minRespondents", thresholds.minRespondents());
    header.put("ignoredQuestions", ignoredQuestions);

    Map<String,Object> result = new LinkedHashMap<>();
    result.put("header", header);
    result.put("overall", overall);
    result.put("findings", findings);
    result.put("sections", sectionRows);
    result.put("questions", analyzed);
    result.put("priority", priority(analyzed, thresholds.target()));
    result.put("thresholds", thresholdMap(thresholds));
    return result;
  }

  private static Map<String,Object> analyzeQuestion(InsightQuestion question, int submitted, InsightsThresholds thresholds) {
    Map<String,Object> result = new LinkedHashMap<>();
    result.put("questionId", question.id());
    result.put("externalId", question.externalId());
    result.put("text", question.text());
    result.put("type", question.type());
    result.put("sectionId", question.sectionId());
    result.put("dimensionId", question.dimensionId());
    result.put("answeredCount", question.answeredCount());
    result.put("skippedCount", Math.max(0, submitted - question.answeredCount()));
    result.put("score", round2(mean(scoreValues(question))));
    List<Map<String,Object>> flags;
    switch (question.type()) {
      case "SCALE" -> {
        Map<String,Object> config = question.config() == null ? Map.of() : question.config();
        int min = number(config.get("min"), 1).intValue();
        int max = number(config.get("max"), 4).intValue();
        result.put("scale", Map.of("min", min, "max", max));
        List<Double> values = expand(question.scaleCounts());
        int numericCount = values.size();
        Double avg = mean(values), med = median(values), sd = populationSd(values);
        int topTwo = countRange(question.scaleCounts(), max - 1, max);
        int bottomTwo = countRange(question.scaleCounts(), min, min + 1);
        int minCount = question.scaleCounts().getOrDefault(min, 0);
        int maxCount = question.scaleCounts().getOrDefault(max, 0);
        Map<String,Object> stats = new LinkedHashMap<>();
        stats.put("numericCount", numericCount);
        stats.put("mean", round2(avg));
        stats.put("median", round2(med));
        stats.put("sd", round2(sd));
        stats.put("topTwoCount", topTwo);
        stats.put("topTwoPct", round1(pct(topTwo, numericCount)));
        stats.put("bottomTwoCount", bottomTwo);
        stats.put("bottomTwoPct", round1(pct(bottomTwo, numericCount)));
        stats.put("dontKnowCount", question.dontKnowCount());
        stats.put("notApplicableCount", question.notApplicableCount());
        stats.put("dontKnowPct", round1(pct(question.dontKnowCount(), question.answeredCount())));
        result.put("stats", stats);
        result.put("distribution", scaleDistribution(question, min, max, numericCount));
        flags = scaleFlags(question, values, min, max, minCount, maxCount, topTwo, avg, sd, thresholds, submitted);
      }
      case "SINGLE", "DROPDOWN", "YES_NO", "LIKERT" -> {
        List<Map<String,Object>> distribution = optionDistribution(question, false);
        result.put("distribution", distribution);
        Map<String,Object> top = topOption(distribution);
        result.put("top", top);
        if ("LIKERT".equals(question.type())) {
          int agree = 0, disagree = 0;
          for (InsightOption option : question.options()) {
            String normalized = option.label().trim().toLowerCase(Locale.ROOT);
            int count = question.choiceCounts().getOrDefault(option.id(), 0);
            if (normalized.contains("disagree")) disagree += count;
            else if (normalized.contains("agree")) agree += count;
          }
          if (agree + disagree > 0) {
            result.put("agreeCount", agree);
            result.put("agreePct", round1(pct(agree, question.answeredCount())));
            result.put("disagreeCount", disagree);
            result.put("disagreePct", round1(pct(disagree, question.answeredCount())));
          }
        }
        flags = choiceFlags(question, distribution, thresholds, submitted);
      }
      case "MULTI" -> {
        List<Map<String,Object>> options = optionDistribution(question, true);
        result.put("options", options);
        int selected = options.stream().mapToInt(option -> ((Number) option.get("count")).intValue()).sum();
        result.put("averageSelected", question.answeredCount() == 0 ? null : round1(selected / (double) question.answeredCount()));
        flags = multiFlags(question, options, thresholds, submitted);
      }
      case "NUMBER" -> {
        List<Double> values = question.numberValues().stream().sorted().toList();
        double[] quartiles = quartiles(values);
        Map<String,Object> stats = new LinkedHashMap<>();
        stats.put("min", values.isEmpty() ? null : round2(values.get(0)));
        stats.put("median", round2(median(values)));
        stats.put("mean", round2(mean(values)));
        stats.put("max", values.isEmpty() ? null : round2(values.get(values.size() - 1)));
        stats.put("q1", Double.isNaN(quartiles[0]) ? null : round2(quartiles[0]));
        stats.put("q3", Double.isNaN(quartiles[1]) ? null : round2(quartiles[1]));
        stats.put("n", values.size());
        result.put("stats", stats);
        result.put("bins", bins(values));
        if (Boolean.TRUE.equals(question.config() == null ? null : question.config().get("allowDontKnow")))
          result.put("dontKnowCount", question.dontKnowCount());
        flags = numberFlags(question, values, quartiles, thresholds, submitted);
      }
      default -> flags = List.of();
    }
    result.put("flags", flags);
    return result;
  }

  private static List<Map<String,Object>> scaleFlags(InsightQuestion q, List<Double> values, int min, int max,
      int minCount, int maxCount, int topTwo, Double avg, Double sd, InsightsThresholds t, int submitted) {
    List<Map<String,Object>> flags = new ArrayList<>();
    int n = values.size();
    if (n > 0 && avg != null && avg < t.target()) {
      flags.add(flag("GAP", "Mean " + decimal(avg) + " · target " + decimal(t.target()) + " · " + evidenceCount(topTwo, n)
          + " rate " + (max - 1) + " or " + max, submitted, t));
    }
    if (n > 0 && avg != null && avg >= t.target() && atLeast(topTwo, n, t.strengthTopPct())) {
      flags.add(flag("STRENGTH", "Mean " + decimal(avg) + " · " + evidenceCount(topTwo, n) + " rate " + (max - 1) + " or " + max, submitted, t));
    }
    if (n > 0 && sd != null && (splitBySd(sd, min, max, t.splitSd()) || splitByExtremes(minCount, maxCount, n, t.splitExtremePct()))) {
      flags.add(flag("SPLIT", "SD " + decimal(sd) + " · " + evidenceCount(minCount, n) + " rate " + min + " · "
          + evidenceCount(maxCount, n) + " rate " + max, submitted, t));
    }
    if (atLeast(q.dontKnowCount(), q.answeredCount(), t.lowConfidencePct())) {
      flags.add(flag("LOW_CONFIDENCE", "Don't know " + evidenceCount(q.dontKnowCount(), q.answeredCount())
          + " · mean from " + n + " answers", submitted, t));
    }
    return flags;
  }

  private static List<Map<String,Object>> choiceFlags(InsightQuestion q, List<Map<String,Object>> distribution,
      InsightsThresholds t, int submitted) {
    List<Map<String,Object>> flags = new ArrayList<>();
    Map<String,Object> top = topOption(distribution);
    if (top == null) return flags;
    int count = ((Number) top.get("count")).intValue();
    String label = Objects.toString(top.get("label"), "");
    if (atLeast(count, q.answeredCount(), t.consensusPct())) {
      flags.add(flag("CONSENSUS", label + " " + evidenceCount(count, q.answeredCount()), submitted, t));
    }
    if (Set.of("SINGLE", "DROPDOWN").contains(q.type()) && below(count, q.answeredCount(), t.noStandardPct())) {
      flags.add(flag("NO_CLEAR_STANDARD", "Top: " + label + " " + evidenceCount(count, q.answeredCount()), submitted, t));
    }
    return flags;
  }

  private static List<Map<String,Object>> multiFlags(InsightQuestion q, List<Map<String,Object>> options,
      InsightsThresholds t, int submitted) {
    List<Map<String,Object>> flags = new ArrayList<>();
    if (q.answeredCount() == 0 || options.isEmpty()) return flags;
    Map<Long,Integer> optionOrder = q.options().stream().collect(Collectors.toMap(InsightOption::id,
      InsightOption::sortOrder, (first, ignored) -> first));
    Map<String,Object> lowest = options.stream().min(Comparator
      .comparingInt((Map<String,Object> option) -> ((Number) option.get("count")).intValue())
      .thenComparingInt(option -> optionOrder.getOrDefault(((Number) option.get("optionId")).longValue(), Integer.MAX_VALUE))).orElseThrow();
    int lowestCount = ((Number) lowest.get("count")).intValue();
    if (below(lowestCount, q.answeredCount(), t.checkboxGapPct())) {
      flags.add(flag("CHECKBOX_GAP", lowest.get("label") + " " + evidenceCount(lowestCount, q.answeredCount()), submitted, t));
    }
    for (Map<String,Object> option : options) {
      int count = ((Number) option.get("count")).intValue();
      if (atLeast(count, q.answeredCount(), t.adoptedPct())) {
        flags.add(flag("WIDELY_ADOPTED", option.get("label") + " " + evidenceCount(count, q.answeredCount()), submitted, t));
      }
    }
    return flags;
  }

  private static List<Map<String,Object>> numberFlags(InsightQuestion q, List<Double> values, double[] quartiles,
      InsightsThresholds t, int submitted) {
    List<Map<String,Object>> flags = new ArrayList<>();
    if (Boolean.TRUE.equals(q.config() == null ? null : q.config().get("allowDontKnow"))
        && atLeast(q.dontKnowCount(), q.answeredCount(), t.lowConfidencePct())) {
      flags.add(flag("LOW_CONFIDENCE", "Don't know " + evidenceCount(q.dontKnowCount(), q.answeredCount())
          + " · mean from " + values.size() + " answers", submitted, t));
    }
    if (values.size() >= 4 && !Double.isNaN(quartiles[0]) && !Double.isNaN(quartiles[1])) {
      double iqr = quartiles[1] - quartiles[0];
      long outliers = values.stream().filter(value -> value < quartiles[0] - t.outlierIqr() * iqr
          || value > quartiles[1] + t.outlierIqr() * iqr).count();
      if (outliers > 0) flags.add(flag("OUTLIER", outliers + " of " + values.size() + " far from the rest · median "
          + decimal(median(values)) + " · max " + decimal(values.get(values.size() - 1)), submitted, t));
    }
    return flags;
  }

  private static List<Map<String,Object>> optionDistribution(InsightQuestion question, boolean rankByCount) {
    List<InsightOption> ordered = question.options().stream().sorted(Comparator.comparingInt(InsightOption::sortOrder)).toList();
    if (rankByCount) ordered = ordered.stream().sorted(Comparator
        .comparingInt((InsightOption option) -> question.multiCounts().getOrDefault(option.id(), 0)).reversed()
        .thenComparingInt(InsightOption::sortOrder)).toList();
    List<Map<String,Object>> result = new ArrayList<>();
    for (InsightOption option : ordered) {
      int count = (rankByCount ? question.multiCounts() : question.choiceCounts()).getOrDefault(option.id(), 0);
      Map<String,Object> row = new LinkedHashMap<>();
      row.put("optionId", option.id());
      row.put("label", option.label());
      row.put("count", count);
      row.put("pct", round1(pct(count, question.answeredCount())));
      result.add(row);
    }
    return result;
  }

  private static List<Map<String,Object>> scaleDistribution(InsightQuestion question, int min, int max, int numericCount) {
    Map<String,Object> config = question.config() == null ? Map.of() : question.config();
    Map<String,Object> labels = config.get("labels") instanceof Map<?,?> raw ? stringMap(raw) : Map.of();
    List<Map<String,Object>> result = new ArrayList<>();
    for (int value = min; value <= max; value++) {
      int count = question.scaleCounts().getOrDefault(value, 0);
      Map<String,Object> row = new LinkedHashMap<>();
      row.put("label", Objects.toString(labels.get(String.valueOf(value)), String.valueOf(value)));
      row.put("value", value);
      row.put("count", count);
      row.put("pct", round1(pct(count, numericCount)));
      result.add(row);
    }
    if (question.dontKnowCount() > 0) result.add(specialDistribution("Don't know", question.dontKnowCount(), question.answeredCount()));
    if (question.notApplicableCount() > 0) result.add(specialDistribution("N/A", question.notApplicableCount(), question.answeredCount()));
    return result;
  }

  private static Map<String,Object> specialDistribution(String label, int count, int denominator) {
    Map<String,Object> row = new LinkedHashMap<>();
    row.put("label", label);
    row.put("value", null);
    row.put("count", count);
    row.put("pct", round1(pct(count, denominator)));
    return row;
  }

  private static Map<String,Object> topOption(List<Map<String,Object>> distribution) {
    if (distribution.isEmpty()) return null;
    Map<String,Object> top = distribution.get(0);
    for (Map<String,Object> option : distribution) {
      if (((Number) option.get("count")).intValue() > ((Number) top.get("count")).intValue()) top = option;
    }
    return new LinkedHashMap<>(top);
  }

  private static List<Double> scoreValues(InsightQuestion question) {
    List<Double> values = new ArrayList<>();
    if ("SCALE".equals(question.type())) {
      for (Map.Entry<Integer,Integer> entry : question.scaleCounts().entrySet())
        for (int i = 0; i < entry.getValue(); i++) values.add(entry.getKey().doubleValue());
    } else if (!"MULTI".equals(question.type()) && !"RANKING".equals(question.type())) {
      Map<Long,InsightOption> options = question.options().stream().collect(Collectors.toMap(InsightOption::id, option -> option));
      question.choiceCounts().forEach((optionId, count) -> {
        InsightOption option = options.get(optionId);
        if (option != null && option.score() != null && !option.isNa())
          for (int i = 0; i < count; i++) values.add(option.score());
      });
    }
    return values;
  }

  private static Map<String,Object> rollup(long id, String label, List<InsightQuestion> questions,
      Map<Long,List<Double>> scoreValuesByQuestion, Map<Long,List<Map<String,Object>>> flagsByQuestion,
      double target, boolean dimension) {
    List<Double> values = questions.stream().flatMap(q -> scoreValuesByQuestion.getOrDefault(q.id(), List.of()).stream()).toList();
    List<InsightQuestion> scoredQuestions = questions.stream().filter(q -> scoreValuesByQuestion.containsKey(q.id())).toList();
    List<Double> means = scoredQuestions.stream().map(q -> mean(scoreValuesByQuestion.get(q.id()))).toList();
    Map<String,Integer> flagCounts = new LinkedHashMap<>();
    for (InsightQuestion question : questions) for (Map<String,Object> flag : flagsByQuestion.getOrDefault(question.id(), List.of()))
      flagCounts.merge((String) flag.get("code"), 1, Integer::sum);
    Map<String,Object> row = new LinkedHashMap<>();
    row.put("id", id);
    if (dimension) row.put("name", label);
    row.put("score", round2(mean(values)));
    row.put("scoredQuestions", scoredQuestions.size());
    row.put("belowTargetQuestions", (int) means.stream().filter(value -> value < target).count());
    if (dimension) {
      row.put("questionMeanMin", means.isEmpty() ? null : round2(means.stream().mapToDouble(Double::doubleValue).min().orElseThrow()));
      row.put("questionMeanMax", means.isEmpty() ? null : round2(means.stream().mapToDouble(Double::doubleValue).max().orElseThrow()));
    }
    row.put("flagCounts", flagCounts);
    return row;
  }

  private static Map<String,Object> sectionExtreme(List<InsightSection> sections, Map<Long,Double> scores, boolean highest) {
    Comparator<InsightSection> comparator = Comparator.comparingDouble(section -> scores.get(section.id()));
    if (highest) comparator = comparator.reversed();
    return sections.stream().filter(section -> scores.containsKey(section.id())).sorted(comparator
        .thenComparingInt(InsightSection::sortOrder)).findFirst().map(section -> {
          Map<String,Object> row = new LinkedHashMap<>();
          row.put("sectionId", section.id());
          row.put("code", section.code());
          row.put("name", section.name());
          row.put("score", scores.get(section.id()));
          return row;
        }).orElse(null);
  }

  private static Map<String,Object> priority(List<Map<String,Object>> questions, double target) {
    List<Map<String,Object>> weakest = new ArrayList<>(), strongest = new ArrayList<>(), discuss = new ArrayList<>();
    List<Map<String,Object>> lowConfidence = new ArrayList<>(), checkboxGaps = new ArrayList<>(), consensus = new ArrayList<>();
    for (Map<String,Object> question : questions) {
      String type = (String) question.get("type");
      List<Map<String,Object>> flags = castFlags(question.get("flags"));
      Map<String,Object> split = findFlag(flags, "SPLIT");
      Map<String,Object> confidence = findFlag(flags, "LOW_CONFIDENCE"), checkbox = findFlag(flags, "CHECKBOX_GAP");
      Map<String,Object> consensusFlag = findFlag(flags, "CONSENSUS");
      if ("SCALE".equals(type)) {
        Map<String,Object> stats = castMap(question.get("stats"));
        Double value = asDouble(stats.get("mean"));
        if (value != null && value < target) weakest.add(priorityItem(question, value, "Mean " + decimal(value)));
        if (value != null && value >= target) strongest.add(priorityItem(question, value, "Mean " + decimal(value)));
        if (split != null) discuss.add(priorityItem(question, asDouble(stats.get("sd")), Objects.toString(split.get("evidence"), "")));
      }
      if (confidence != null) {
        Map<String,Object> stats = castMap(question.get("stats"));
        int denominator = ((Number) question.get("answeredCount")).intValue();
        int count = ((Number) stats.get("dontKnowCount")).intValue();
        lowConfidence.add(priorityItem(question, denominator == 0 ? 0 : count / (double) denominator, Objects.toString(confidence.get("evidence"), "")));
      }
      if (checkbox != null) {
        List<Map<String,Object>> optionRows = castFlags(question.get("options"));
        Map<String,Object> lowest = optionRows.stream().min(Comparator.comparingInt(row -> ((Number) row.get("count")).intValue())).orElse(Map.of());
        int n = ((Number) question.get("answeredCount")).intValue();
        int count = ((Number) lowest.getOrDefault("count", 0)).intValue();
        checkboxGaps.add(priorityItem(question, n == 0 ? 0 : count / (double) n, Objects.toString(checkbox.get("evidence"), "")));
      }
      if (consensusFlag != null) {
        Map<String,Object> top = castMap(question.get("top"));
        int n = ((Number) question.get("answeredCount")).intValue();
        int count = ((Number) top.getOrDefault("count", 0)).intValue();
        consensus.add(priorityItem(question, n == 0 ? 0 : count / (double) n, Objects.toString(consensusFlag.get("evidence"), "")));
      }
    }
    Comparator<Map<String,Object>> tieBreak = Comparator.comparing((Map<String,Object> row) -> Objects.toString(row.get("externalId"), ""))
        .thenComparingLong(row -> ((Number) row.get("questionId")).longValue());
    weakest.sort(Comparator.comparingDouble((Map<String,Object> row) -> ((Number) row.get("value")).doubleValue()).thenComparing(tieBreak));
    strongest.sort(Comparator.comparingDouble((Map<String,Object> row) -> ((Number) row.get("value")).doubleValue()).reversed().thenComparing(tieBreak));
    discuss.sort(Comparator.comparingDouble((Map<String,Object> row) -> ((Number) row.get("value")).doubleValue()).reversed().thenComparing(tieBreak));
    lowConfidence.sort(Comparator.comparingDouble((Map<String,Object> row) -> ((Number) row.get("value")).doubleValue()).reversed().thenComparing(tieBreak));
    checkboxGaps.sort(Comparator.comparingDouble((Map<String,Object> row) -> ((Number) row.get("value")).doubleValue()).thenComparing(tieBreak));
    consensus.sort(Comparator.comparingDouble((Map<String,Object> row) -> ((Number) row.get("value")).doubleValue()).reversed().thenComparing(tieBreak));
    Map<String,Object> result = new LinkedHashMap<>();
    result.put("weakest", firstFive(weakest));
    result.put("strongest", firstFive(strongest));
    result.put("discuss", firstFive(discuss));
    result.put("lowConfidence", firstFive(lowConfidence));
    result.put("checkboxGaps", firstFive(checkboxGaps));
    result.put("consensus", firstFive(consensus));
    return result;
  }

  private static Map<String,Object> priorityItem(Map<String,Object> question, Object value, String evidence) {
    Map<String,Object> row = new LinkedHashMap<>();
    row.put("questionId", question.get("questionId"));
    row.put("externalId", question.get("externalId"));
    row.put("text", question.get("text"));
    row.put("value", value);
    row.put("evidence", evidence);
    return row;
  }

  private static List<Map<String,Object>> firstFive(List<Map<String,Object>> rows) {
    return rows.stream().limit(5).toList();
  }

  private static Map<String,Object> flag(String code, String evidence, int submitted, InsightsThresholds thresholds) {
    Map<String,Object> row = new LinkedHashMap<>();
    row.put("code", code);
    row.put("label", FLAG_LABELS.get(code));
    row.put("evidence", evidence);
    row.put("lowSample", submitted < thresholds.minRespondents());
    return row;
  }

  private static Map<String,Object> thresholdMap(InsightsThresholds t) {
    Map<String,Object> result = new LinkedHashMap<>();
    result.put("target", t.target());
    result.put("strengthTopPct", t.strengthTopPct());
    result.put("splitSd", t.splitSd());
    result.put("splitExtremePct", t.splitExtremePct());
    result.put("lowConfidencePct", t.lowConfidencePct());
    result.put("consensusPct", t.consensusPct());
    result.put("noStandardPct", t.noStandardPct());
    result.put("checkboxGapPct", t.checkboxGapPct());
    result.put("adoptedPct", t.adoptedPct());
    result.put("outlierIqr", t.outlierIqr());
    result.put("minRespondents", t.minRespondents());
    return result;
  }

  private static List<Double> expand(Map<Integer,Integer> counts) {
    List<Double> values = new ArrayList<>();
    counts.forEach((value, count) -> { for (int i = 0; i < count; i++) values.add(value.doubleValue()); });
    return values;
  }

  private static int countRange(Map<Integer,Integer> counts, int min, int max) {
    return counts.entrySet().stream().filter(entry -> entry.getKey() >= min && entry.getKey() <= max)
        .mapToInt(Map.Entry::getValue).sum();
  }

  private static double pct(int count, int n) { return n <= 0 ? 0 : count * 100.0 / n; }
  private static BigDecimal number(Object value, BigDecimal fallback) { return value instanceof Number number ? new BigDecimal(number.toString()) : fallback; }
  private static BigDecimal number(Object value, int fallback) { return number(value, BigDecimal.valueOf(fallback)); }
  private static Map<String,Object> stringMap(Map<?,?> input) {
    Map<String,Object> result = new LinkedHashMap<>();
    input.forEach((key, value) -> result.put(String.valueOf(key), value));
    return result;
  }
  @SuppressWarnings("unchecked") private static Map<String,Object> castMap(Object value) { return value instanceof Map<?,?> ? (Map<String,Object>) value : Map.of(); }
  @SuppressWarnings("unchecked") private static List<Map<String,Object>> castFlags(Object value) { return value instanceof List<?> ? (List<Map<String,Object>>) value : List.of(); }
  private static Map<String,Object> findFlag(List<Map<String,Object>> flags, String code) { return flags.stream().filter(flag -> code.equals(flag.get("code"))).findFirst().orElse(null); }
  private static Double asDouble(Object value) { return value instanceof Number number ? number.doubleValue() : null; }
  private static Double round2(Double value) { return value == null ? null : BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue(); }
  private static Double round1(Double value) { return value == null ? null : BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue(); }
  private static String decimal(double value) { return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toPlainString(); }
  private static String decimal(Double value) { return value == null ? "—" : decimal(value.doubleValue()); }
  private static String evidenceCount(int count, int n) { return count + " of " + n + " (" + Math.round(pct(count, n)) + "%)"; }
}
