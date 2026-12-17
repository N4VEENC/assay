package com.assay;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ResponseFormattingTest {
  @Test void noneCheckboxCannotBeCombinedWithOtherSelections() {
    List<Map<String,Object>> options=List.of(
        Map.of("id",1L,"label","None"),
        Map.of("id",2L,"label","Option A"),
        Map.of("id",3L,"label","Option B"));

    assertFalse(FillController.noneSelectedWithOtherOptions(List.of(1L),options));
    assertFalse(FillController.noneSelectedWithOtherOptions(List.of(2L,3L),options));
    assertTrue(FillController.noneSelectedWithOtherOptions(List.of(1L,2L),options));
    List<Map<String,Object>> alternateLabel=List.of(Map.of("id",4L,"label","None of the above"),Map.of("id",5L,"label","Option A"));
    assertTrue(FillController.noneSelectedWithOtherOptions(List.of(4L,5L),alternateLabel));
  }

  @Test void scaleExportIncludesConfiguredMeaningAlongsideNumber() {
    Map<String,Object> config=Map.of("labels",Map.of("1","Low","2","Moderate","3","High"));

    assertEquals("3 - High",ResponseController.scaleAnswerText(new BigDecimal("3.0"),config));
    assertEquals("4",ResponseController.scaleAnswerText(4,config));
  }
}
