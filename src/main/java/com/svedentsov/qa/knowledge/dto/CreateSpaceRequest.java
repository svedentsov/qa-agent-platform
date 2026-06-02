package com.svedentsov.qa.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CreateSpaceRequest {
    @NotBlank(message = "Название пространства обязательно")
    private String name;
    private String description;
}
