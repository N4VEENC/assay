package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class RespondentCsvImporterTest {
  @Test void acceptsHeaderAliasesQuotedNamesAndSemicolonFiles() {
    var parsed = RespondentCsvImporter.parse("\uFEFFS.No;Users;Mail ID\r\n1;\"Ravi, Patel\";RAVI@Example.com\r\n");

    assertTrue(parsed.errors().isEmpty());
    assertEquals(1, parsed.entries().size());
    assertEquals("Ravi, Patel", parsed.entries().get(0).name());
    assertEquals("ravi@example.com", parsed.entries().get(0).email());
  }

  @Test void reportsAllRowIssuesAndExistingEmailsWithoutProducingValidImportRows() {
    var parsed = RespondentCsvImporter.parse("Name,Email ID\r\n,valid@example.com\r\nSam,not-an-email\r\nJo,existing@example.com\r\nA,duplicate@example.com\r\nB,DUPLICATE@example.com\r\n");
    var errors = RespondentCsvImporter.existingEmailErrors(parsed, Set.of("existing@example.com"), parsed.errors());

    assertTrue(errors.stream().anyMatch(error -> error.get("row").equals(2) && error.get("column").equals("Name")));
    assertTrue(errors.stream().anyMatch(error -> error.get("row").equals(3) && error.get("message").equals("Enter a valid email address")));
    assertTrue(errors.stream().anyMatch(error -> error.get("row").equals(4) && error.get("message").equals("Account already exists")));
    assertTrue(errors.stream().anyMatch(error -> error.get("row").equals(6) && error.get("message").toString().contains("Duplicate in this file")));
    assertEquals(2, parsed.entries().size());
  }

  @Test void rejectsAmbiguousAndMissingHeaders() {
    var parsed = RespondentCsvImporter.parse("Name,Full Name,Email\nA,A,a@example.com\n");

    assertTrue(parsed.entries().isEmpty());
    assertTrue(parsed.errors().stream().anyMatch(error -> error.get("row").equals(1) && error.get("column").equals("Header")));
  }
}
