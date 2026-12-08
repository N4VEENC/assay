package com.assay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class RespondentCsvImporter {
  record Candidate(int row, String name, String email, String emailColumn) {}
  record Entry(int row, String name, String email) {}
  record Parsed(List<Candidate> candidates, List<Entry> entries, List<Map<String, Object>> errors) {}

  private static final Set<String> NAME_HEADERS = Set.of("name", "user", "users", "username", "fullname", "respondentname");
  private static final Set<String> EMAIL_HEADERS = Set.of("email", "emailid", "emailaddress", "emailaddr", "mail", "mailid");

  private RespondentCsvImporter() {}

  static Parsed parse(String source) {
    String csv = source == null ? "" : source.replace("\uFEFF", "");
    List<Map<String, Object>> errors = new ArrayList<>();
    List<Candidate> candidates = new ArrayList<>();
    List<Entry> entries = new ArrayList<>();
    List<List<String>> rows = Importer.parse(csv, delimiter(csv));
    rows.removeIf(row -> row.stream().allMatch(String::isBlank));
    if (rows.isEmpty()) {
      errors.add(error(1, "File", "File is empty"));
      return new Parsed(candidates, entries, errors);
    }

    List<String> headers = rows.get(0);
    int nameIndex = -1, emailIndex = -1;
    String nameColumn = "Name", emailColumn = "Email";
    for (int i = 0; i < headers.size(); i++) {
      String header = headers.get(i).trim();
      String normalized = header.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
      if (NAME_HEADERS.contains(normalized)) {
        if (nameIndex >= 0) errors.add(error(1, "Header", "Use only one name column; found '" + nameColumn + "' and '" + header + "'"));
        else { nameIndex = i; nameColumn = header.isEmpty() ? "Name" : header; }
      }
      if (EMAIL_HEADERS.contains(normalized)) {
        if (emailIndex >= 0) errors.add(error(1, "Header", "Use only one email column; found '" + emailColumn + "' and '" + header + "'"));
        else { emailIndex = i; emailColumn = header.isEmpty() ? "Email" : header; }
      }
    }
    if (nameIndex < 0) errors.add(error(1, "Name", "Missing name column. Use Name, User, Users, Username, Full Name, or Respondent Name"));
    if (emailIndex < 0) errors.add(error(1, "Email", "Missing email column. Use Email, Email ID, Email Address, Mail, or Mail ID"));
    if (!errors.isEmpty()) return new Parsed(candidates, entries, errors);

    Map<String, Integer> firstEmailRow = new HashMap<>();
    for (int i = 1; i < rows.size(); i++) {
      List<String> row = rows.get(i);
      int rowNumber = i + 1;
      String name = cell(row, nameIndex).trim();
      String email = cell(row, emailIndex).trim().toLowerCase(Locale.ROOT);
      boolean validName = !name.isEmpty() && name.length() <= 150;
      boolean validEmail = email.length() <= 255 && email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
      if (name.isEmpty()) errors.add(error(rowNumber, nameColumn, "Name is required"));
      else if (name.length() > 150) errors.add(error(rowNumber, nameColumn, "Name must be 150 characters or fewer"));
      if (email.isEmpty()) errors.add(error(rowNumber, emailColumn, "Email is required"));
      else if (!validEmail) errors.add(error(rowNumber, emailColumn, "Enter a valid email address"));

      if (validEmail) {
        candidates.add(new Candidate(rowNumber, name, email, emailColumn));
        Integer first = firstEmailRow.putIfAbsent(email, rowNumber);
        if (first != null) errors.add(error(rowNumber, emailColumn, "Duplicate in this file (also on row " + first + ")"));
      }
      if (validName && validEmail && firstEmailRow.get(email) == rowNumber) {
        entries.add(new Entry(rowNumber, name, email));
      }
    }
    return new Parsed(candidates, entries, errors);
  }

  static List<Map<String, Object>> existingEmailErrors(Parsed parsed, Set<String> existingEmails, List<Map<String, Object>> errors) {
    List<Map<String, Object>> all = new ArrayList<>(errors);
    for (Candidate candidate : parsed.candidates()) {
      if (existingEmails.contains(candidate.email())) all.add(error(candidate.row(), candidate.emailColumn(), "Account already exists"));
    }
    return all;
  }

  private static char delimiter(String csv) {
    boolean quoted = false;
    int commas = 0, semicolons = 0;
    for (int i = 0; i < csv.length(); i++) {
      char c = csv.charAt(i);
      if (c == '"') {
        if (quoted && i + 1 < csv.length() && csv.charAt(i + 1) == '"') i++;
        else quoted = !quoted;
      } else if (!quoted && (c == '\r' || c == '\n')) break;
      else if (!quoted && c == ',') commas++;
      else if (!quoted && c == ';') semicolons++;
    }
    return semicolons > commas ? ';' : ',';
  }

  private static String cell(List<String> row, int index) { return index < row.size() ? row.get(index) : ""; }

  private static Map<String, Object> error(int row, String column, String message) {
    Map<String, Object> value = new LinkedHashMap<>();
    value.put("row", row);
    value.put("column", column);
    value.put("message", message);
    return value;
  }
}

class RespondentImportFailed extends RuntimeException {
  final List<Map<String, Object>> errors;
  RespondentImportFailed(List<Map<String, Object>> errors) { super("Respondent import failed"); this.errors = errors; }
}
