package com.example.ragollama.knowledge.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.UUID;

@Data
public class AddItemToCollectionRequest {
    @NotNull(message = "ID элемента обязателен")
    private UUID itemId;

    @NotNull(message = "Тип элемента обязателен")
    private ItemType itemType;

    /**
     * Дополнительный идентификатор источника (для INTEGRATION_SOURCE)
     * Например: "CONFLUENCE:SPACE:PAGE-ID"
     */
    private String sourceIdentifier;

    /**
     * URL к внешнему ресурсу (для INTEGRATION_SOURCE)
     */
    private String externalUrl;

    public enum ItemType {
        PAGE,           // Страница базы знаний
        FILE,           // Файл
        INTEGRATION_SOURCE  // Источник из внешней интеграции
    }
}
