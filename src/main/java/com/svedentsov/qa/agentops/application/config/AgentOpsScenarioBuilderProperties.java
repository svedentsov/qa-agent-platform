package com.svedentsov.qa.agentops.application.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
@Component
@ConfigurationProperties(prefix = "agentops.scenario-builder")
public class AgentOpsScenarioBuilderProperties {

    private List<Option> agentLevels = new ArrayList<>();
    private List<Option> checkTypes = new ArrayList<>();
    private List<CriterionTemplate> criterionTemplates = new ArrayList<>();
    private QualityThresholdDefaults qualityThresholdDefaults = new QualityThresholdDefaults();
    private Limits limits = new Limits();

    @Data
    public static class Option {
        private String value;
        private String label;
        private String description;
        private boolean enabled = true;
    }

    @Data
    public static class CriterionTemplate {
        private String checkType;
        private String code;
        private String name;
        private String description;
        private String metricCode;
        private BigDecimal weight;
        private BigDecimal threshold;
        private Boolean required;
        private String statusRule;
        private boolean enabled = true;
    }

    @Data
    public static class QualityThresholdDefaults {
        private BigDecimal functional;
        private BigDecimal regression;
        private BigDecimal security;
        private BigDecimal performance;
        private BigDecimal rag;
        private BigDecimal contract;

        public BigDecimal forCheckType(String checkType) {
            if (checkType == null || checkType.isBlank()) {
                return functional;
            }
            return switch (checkType.trim().toLowerCase()) {
                case "regression" -> regression;
                case "security" -> security;
                case "performance" -> performance;
                case "rag" -> rag;
                case "contract" -> contract;
                default -> functional;
            };
        }
    }

    @Data
    public static class Limits {
        private int maxNameLength;
        private int maxGoalLength;
        private int maxSuccessCriteriaLength;
        private int maxExamples;
        private int maxParallelism;
    }
}
