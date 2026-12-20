package com.assay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class InsightsRepositoryTest {
  @Test
  void repositoryQueryCountDoesNotGrowWithQuestionCount() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    when(db.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
      String sql = invocation.getArgument(0);
      if (sql.contains("FROM sections sec LEFT JOIN dimensions")) return structure(1);
      return List.of();
    });
    when(db.queryForMap(anyString(), any(Object[].class))).thenReturn(Map.of("submitted", 0, "assigned", 0));
    InsightsRepository repository = new InsightsRepository(db);

    repository.load(1, 2, 1);
    verify(db, times(7)).queryForList(anyString(), any(Object[].class));
    verify(db, times(1)).queryForMap(anyString(), any(Object[].class));

    clearInvocations(db);
    when(db.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
      String sql = invocation.getArgument(0);
      if (sql.contains("FROM sections sec LEFT JOIN dimensions")) return structure(40);
      return List.of();
    });
    InsightsInput many = repository.load(1, 2, 1);

    assertEquals(40, many.questions().size());
    verify(db, times(7)).queryForList(anyString(), any(Object[].class));
    verify(db, times(1)).queryForMap(anyString(), any(Object[].class));
  }

  private static List<Map<String,Object>> structure(int questionCount) {
    List<Map<String,Object>> rows = new ArrayList<>();
    for (int i = 0; i < questionCount; i++) {
      Map<String,Object> row = new LinkedHashMap<>();
      row.put("sectionId", 10L);
      row.put("sectionCode", "A");
      row.put("sectionName", "Section");
      row.put("sectionOrder", 1);
      row.put("dimensionId", 20L);
      row.put("dimensionName", "Dimension");
      row.put("dimensionOrder", 1);
      row.put("questionId", 100L + i);
      row.put("externalId", "Q" + i);
      row.put("questionText", "Question " + i);
      row.put("questionType", "SCALE");
      row.put("config", "{\"min\":1,\"max\":4}");
      row.put("questionOrder", i + 1);
      rows.add(row);
    }
    return rows;
  }
}
