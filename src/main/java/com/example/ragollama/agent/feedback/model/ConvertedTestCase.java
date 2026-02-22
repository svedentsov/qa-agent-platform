package com.example.ragollama.agent.feedback.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Модель конвертированного тест-кейса из фидбэка.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConvertedTestCase {
    
    private String id;
    private String name;
    private String description;
    private String sourceFeedbackId;
    private String testType;
    private String target;
    private String input;
    private String expectedOutput;
    private List<String> tags;
    private Map<String, Object> metadata;
    private String code;
    private String language;
    private double confidence;
}