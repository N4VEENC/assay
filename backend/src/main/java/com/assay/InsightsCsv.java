package com.assay;

import java.util.List;
import java.util.stream.Collectors;

final class InsightsCsv {
  private InsightsCsv() { }

  static void line(StringBuilder csv, List<String> values) {
    csv.append(values.stream().map(InsightsCsv::cell).collect(Collectors.joining(","))).append("\r\n");
  }

  static String cell(String value) {
    String safe = value == null ? "" : value;
    if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
    return "\"" + safe.replace("\"", "\"\"") + "\"";
  }
}