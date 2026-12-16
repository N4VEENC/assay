package com.assay;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.Test;

class ImporterTest {
  @Test void parsesQuotedCommasAndEscapedQuotes() {
    assertEquals(List.of(List.of("name","question"),List.of("A","What, exactly?"),List.of("B","She said \"yes\"")),
      Importer.parse("name,question\r\nA,\"What, exactly?\"\r\nB,\"She said \"\"yes\"\"\"", ','));
  }

  @Test void parsesSemicolonsAndUtf8BomInputAfterRemoval() {
    String input="Q_ID;Question\nA1;\"A question; with a semicolon\"";
    assertEquals("A question; with a semicolon",Importer.parse(input,';').get(1).get(1));
  }

  @Test void reportsAllCsvRowProblemsBeforeWriting() {
    String csv="Q_ID,Section,Dimension,Question,Response_Type,Response_Options,Mandatory\n"
      +"A1,A,Core,First,text,,Yes\n"
      +"A1,A,Core,,mystery,,No\n";
    ImportFailed failure=assertThrows(ImportFailed.class,()->new Importer(null).run("Bad",csv,1));
    assertTrue(failure.errors.stream().anyMatch(e->"Q_ID".equals(e.get("column"))&&e.get("message").toString().contains("Duplicate")));
    assertTrue(failure.errors.stream().anyMatch(e->"Question".equals(e.get("column"))));
    assertTrue(failure.errors.stream().anyMatch(e->"Response_Type".equals(e.get("column"))));
  }

  @Test void parsesScaleLabelsAndOptionalResponses() {
    assertArrayEquals(new int[]{1,4},Importer.scaleBounds("Scale 1-4"));
    assertArrayEquals(new int[]{1,9},Importer.scaleBounds("scale 1-9"));
    assertArrayEquals(new int[]{2,8},Importer.scaleBounds("Scale 2 - 8"));
    Importer.ScaleDefinition parsed=Importer.parseScaleOptions(List.of("1 = Not in place","2 = Ad hoc","3 = Defined & mostly followed","4 = Optimized & measured","Don't know"),1,4);
    assertNotNull(parsed);
    assertEquals(1,parsed.min());
    assertEquals(4,parsed.max());
    assertEquals("Ad hoc",parsed.labels().get("2"));
    assertEquals(List.of(java.util.Map.of("value","DONT_KNOW","label","Don't know")),parsed.specialOptions());
    assertEquals("NOT_APPLICABLE",Importer.parseScaleOptions(List.of("1 = Low","2 = Some","3 = Significant","4 = High","N/A"),1,4).specialOptions().get(0).get("value"));
    Importer.ScaleDefinition ninePoint=Importer.parseScaleOptions(List.of("1 = Lowest","2 = Low","3 = Somewhat low","4 = Below average","5 = Average","6 = Above average","7 = Somewhat high","8 = High","9 = Highest"),1,9);
    assertNotNull(ninePoint);
    assertEquals("Highest",ninePoint.labels().get("9"));
  }

  @Test void rejectsIncompleteOrUnknownScaleOptions() {
    assertNull(Importer.parseScaleOptions(List.of("1 = Low","2 = Some","3 = High","4 = Very high","Maybe"),1,4));
    assertNull(Importer.parseScaleOptions(List.of("1 = Low","2 = Some","3 = High","4 = Very high","4 = Duplicate"),1,4));
    assertNull(Importer.parseScaleOptions(List.of("1 = Low","2 = High","4 = Very high"),1,4));
    assertNull(Importer.parseScaleOptions(List.of("0 = Below","1 = Low","2 = High","3 = Very high"),1,3));
    assertNull(Importer.scaleBounds("Scale 0-4"));
    assertNull(Importer.scaleBounds("Scale 1-10"));
    assertNull(Importer.scaleBounds("Scale 4-4"));
    assertNull(Importer.scaleBounds("Scale 1-999999999999999999999"));
  }

  @Test void readsTheSuppliedQuestionnaireShape() throws Exception {
    Path sample=Path.of("..","sample","QE_Assessment_PreRead_Questionnaire_App_Leads.csv");
    assumeTrue(Files.exists(sample),"Optional questionnaire sample CSV is not included in this checkout");
    String text=Files.readString(sample).replace("\uFEFF","");
    List<List<String>> rows=Importer.parse(text,',');
    assertEquals(73,rows.size());
    int section=rows.get(0).indexOf("Section"),dimension=rows.get(0).indexOf("Dimension"),mandatory=rows.get(0).indexOf("Mandatory"),type=rows.get(0).indexOf("Response_Type"),options=rows.get(0).indexOf("Response_Options");
    assertEquals(11,rows.subList(1,rows.size()).stream().map(r->r.get(section)).distinct().count());
    assertEquals(23,rows.subList(1,rows.size()).stream().map(r->r.get(section)+"|"+r.get(dimension)).distinct().count());
    assertEquals(53,rows.subList(1,rows.size()).stream().filter(r->r.get(mandatory).equalsIgnoreCase("Y")).count());
    assertEquals(18,rows.subList(1,rows.size()).stream().filter(r->r.get(type).equalsIgnoreCase("Scale 1-4")).count());
    assertTrue(rows.subList(1,rows.size()).stream().anyMatch(r->Arrays.stream(r.get(options).split("\\|")).anyMatch(x->x.trim().equalsIgnoreCase("Don't know"))));
  }
}
