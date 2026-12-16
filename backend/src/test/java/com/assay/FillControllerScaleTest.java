package com.assay;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class FillControllerScaleTest {
  private final FillController controller = new FillController(null);
  private final Map<String, Object> config = Map.of(
      "min", 1,
      "max", 4,
      "specialOptions", List.of(Map.of("value", "DONT_KNOW", "label", "Don't know"), Map.of("value", "NOT_APPLICABLE", "label", "N/A")));

  @Test void allowsWholeNumbersWithinConfiguredScale() {
    assertDoesNotThrow(() -> controller.validateAnswer("SCALE", null, config, null, BigDecimal.ONE, null, null, true));
    assertDoesNotThrow(() -> controller.validateAnswer("SCALE", null, config, null, BigDecimal.valueOf(4), null, null, true));
  }

  @Test void rejectsOutOfRangeAndFractionalScaleNumbers() {
    assertThrows(ResponseStatusException.class, () -> controller.validateAnswer("SCALE", null, config, null, BigDecimal.ZERO, null, null, true));
    assertThrows(ResponseStatusException.class, () -> controller.validateAnswer("SCALE", null, config, null, BigDecimal.valueOf(5), null, null, true));
    assertThrows(ResponseStatusException.class, () -> controller.validateAnswer("SCALE", null, config, null, new BigDecimal("2.5"), null, null, true));
  }

  @Test void permitsOnlyConfiguredSpecialScaleResponses() {
    assertDoesNotThrow(() -> controller.validateAnswer("SCALE", null, config, "DONT_KNOW", null, null, null, true));
    assertDoesNotThrow(() -> controller.validateAnswer("SCALE", null, config, "NOT_APPLICABLE", null, null, null, true));
    assertThrows(ResponseStatusException.class, () -> controller.validateAnswer("SCALE", null, config, "OTHER", null, null, null, true));
  }
}
