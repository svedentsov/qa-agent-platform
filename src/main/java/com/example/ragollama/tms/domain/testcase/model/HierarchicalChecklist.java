package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "Структурированный, многосекционный чек-лист")
@JsonIgnoreProperties(ignoreUnknown = true)
public record HierarchicalChecklist(
        String title,
        String summary,
        Map<String, List<String>> sections
) {
}
