package com.example.ragollama.tms.domain.testplan.model;

import com.example.ragollama.tms.domain.testcase.model.ChecklistItem;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "Иерархический план тестирования с контекстом")
@JsonIgnoreProperties(ignoreUnknown = true)
public record HierarchicalTestPlan(
        String title,
        String summary,
        Map<String, List<ChecklistItem>> sections
) {
}
