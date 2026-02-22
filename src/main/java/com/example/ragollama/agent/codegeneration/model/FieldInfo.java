package com.example.ragollama.agent.codegeneration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Модель информации о поле Java класса.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FieldInfo {
    
    private String name;
    private String type;
    private String accessModifier;
    private boolean isStatic;
    private boolean isFinal;
    private boolean isTransient;
    private boolean isVolatile;
    private List<String> annotations;
    private String defaultValue;
}