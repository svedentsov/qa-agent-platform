package com.example.ragollama.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CreateCollectionRequest {
    @NotBlank(message = "Название коллекции обязательно")
    private String name;
    private String description;
}
