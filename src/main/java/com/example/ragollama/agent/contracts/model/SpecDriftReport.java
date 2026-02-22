package com.example.ragollama.agent.contracts.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Отчёт о расхождениях между OpenAPI спецификацией и реализацией.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SpecDriftReport {
    
    private List<EndpointInfo> specEndpoints;
    private List<EndpointInfo> implementedEndpoints;
    private List<EndpointInfo> missingEndpoints;
    private List<EndpointInfo> extraEndpoints;
    private List<EndpointDifference> differences;
    private List<BreakingChange> breakingChanges;
    private double complianceScore;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EndpointInfo {
        private String path;
        private String httpMethod;
        private String controller;
        private String methodName;
        private List<String> consumes;
        private List<String> produces;
        private List<ParameterInfo> parameters;
        private String requestBody;
        private String responseBody;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParameterInfo {
        private String name;
        private String type;
        private String location; // path, query, header, cookie
        private boolean required;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EndpointDifference {
        private String path;
        private String method;
        private String type; // missing_param, extra_param, type_mismatch, response_mismatch
        private String description;
        private String specValue;
        private String implValue;
        private boolean isBreaking;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BreakingChange {
        private String path;
        private String method;
        private String description;
        private String severity;
        private String recommendation;
    }
}