package com.example.ragollama.agent.testing.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Модель сгенерированного API теста.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeneratedApiTest {
    
    private String className;
    private String methodName;
    private String httpMethod;
    private String endpoint;
    private String code;
    private String framework;
    private String packageName;
    private List<String> imports;
    private List<Assertion> assertions;
    private Map<String, Object> metadata;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Assertion {
        private String type;
        private String expected;
        private String actual;
    }
}