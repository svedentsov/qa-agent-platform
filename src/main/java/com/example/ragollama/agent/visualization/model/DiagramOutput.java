package com.example.ragollama.agent.visualization.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Модель выходных данных диаграммы.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiagramOutput {
    
    private String title;
    private String code;
    private String diagramType;
    private String renderUrl;
    private String format;
}