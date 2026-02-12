package com.example.ragollama.testcases.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateProjectRequest(
        @NotBlank(message = "Название проекта обязательно")
        @Size(max = 255, message = "Название не должно превышать 255 символов")
        String name,

        String description,

        String confluenceUrl,

        String jiraProjectKey
) {
}