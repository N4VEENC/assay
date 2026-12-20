package com.assay;

import java.util.Map;

record InsightsThresholds(
    double target,
    double strengthTopPct,
    double splitSd,
    double splitExtremePct,
    double lowConfidencePct,
    double consensusPct,
    double noStandardPct,
    double checkboxGapPct,
    double adoptedPct,
    double outlierIqr,
    int minRespondents) {

  static InsightsThresholds fromSettings(Map<String,Object> settings, double target) {
    Map<String,Object> values = settings == null ? Map.of() : settings;
    return new InsightsThresholds(
        finitePositive(target, 3.0, true),
        percent(values.get("strengthTopPct"), 75),
        finitePositive(values.get("splitSd"), 1.1, false),
        percent(values.get("splitExtremePct"), 25),
        percent(values.get("lowConfidencePct"), 25),
        percent(values.get("consensusPct"), 75),
        percent(values.get("noStandardPct"), 40),
        percent(values.get("checkboxGapPct"), 25),
        percent(values.get("adoptedPct"), 75),
        finitePositive(values.get("outlierIqr"), 1.5, false),
        positiveInt(values.get("minRespondents"), 10));
  }

  private static double percent(Object value, double fallback) {
    if (!(value instanceof Number number)) return fallback;
    double parsed = number.doubleValue();
    return Double.isFinite(parsed) && parsed >= 0 && parsed <= 100 ? parsed : fallback;
  }

  private static double finitePositive(Object value, double fallback, boolean allowZero) {
    if (!(value instanceof Number number)) return fallback;
    double parsed = number.doubleValue();
    return Double.isFinite(parsed) && (allowZero ? parsed >= 0 : parsed > 0) ? parsed : fallback;
  }

  private static int positiveInt(Object value, int fallback) {
    if (!(value instanceof Number number)) return fallback;
    double parsed = number.doubleValue();
    return Double.isFinite(parsed) && parsed >= 1 && parsed == Math.rint(parsed) && parsed <= Integer.MAX_VALUE
        ? (int) parsed : fallback;
  }
}
