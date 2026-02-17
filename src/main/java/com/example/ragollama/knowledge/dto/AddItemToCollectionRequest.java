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

    public enum ItemType {
        PAGE, FILE
    }
}
