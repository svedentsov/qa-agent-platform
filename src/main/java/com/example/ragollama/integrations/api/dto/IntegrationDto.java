package com.example.ragollama.integrations.api.dto;

import java.time.LocalDate;
import java.util.UUID;

public record IntegrationDto(
        UUID id,
        String name,
        String type,
        String baseUrl,
        String description,
        String authMethod,
        String username,
        String token, // При чтении возвращаем маскированный (****), при записи - сырой
        String syncFrequency,
        Integer maxArtifacts,
        LocalDate syncStartDate,
        String customParams, // JSON string
        String accessRoles,
        boolean isActive,
        UUID targetCollectionId // Целевая коллекция для данных интеграции
) {
}
