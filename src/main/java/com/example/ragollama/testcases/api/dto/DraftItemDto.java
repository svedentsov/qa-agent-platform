package com.example.ragollama.testcases.api.dto;

import java.util.List;

public record DraftItemDto(
        String id,
        String title,
        String description,
        String priority,
        List<String> tags
) {
}