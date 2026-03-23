package com.example.ragollama.tms.agent.application.service;

import com.example.ragollama.agent.AgentContext;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.With;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Утилитный класс для создания AgentContext.
 * Унифицирует создание контекста для различных сценариев запуска агентов.
 */
@Component
@RequiredArgsConstructor
public class AgentContextBuilder {

    // ==================== TestCase Contexts ====================

    /**
     * Создаёт контекст для работы с тест-кейсом в рамках проекта.
     */
    public AgentContext forTestCaseInProject(UUID testCaseId, UUID projectId) {
        return AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("projectId", projectId)
                .build();
    }

    /**
     * Создаёт контекст для работы с проектом.
     */
    public AgentContext forProject(UUID projectId) {
        return AgentContext.builder()
                .input("projectId", projectId)
                .build();
    }

    /**
     * Создаёт контекст для анализа зависимостей.
     */
    public AgentContext forDependencyAnalysis(UUID testCaseId, List<UUID> relatedTestCaseIds) {
        return AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("relatedTestCaseIds", relatedTestCaseIds)
                .build();
    }

    // ==================== Chat Contexts ====================

    /**
     * Создаёт контекст для AI-чата.
     */
    public AgentContext forChat(ChatParams params) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("message", params.message())
                .input("projectId", params.projectId())
                .input("userName", params.userName())
                .input("language", params.language() != null ? params.language() : "ru");

        if (params.conversationId() != null) {
            builder.input("conversationId", params.conversationId());
        }
        if (params.history() != null) {
            builder.input("history", params.history());
        }

        return builder.build();
    }

    /**
     * Параметры для чата.
     */
    @Builder
    public record ChatParams(
            String message,
            UUID projectId,
            @With String conversationId,
            @With List<Map<String, String>> history,
            @With String userName,
            @With String language
    ) {
    }

    // ==================== Generation Contexts ====================

    /**
     * Создаёт контекст для генерации тест-кейсов.
     */
    public AgentContext forTestGeneration(GenerationParams params) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", params.projectId());

        if (params.requirementsText() != null) {
            builder.input("requirementsText", params.requirementsText());
        }
        if (params.requirements() != null) {
            builder.input("requirements", params.requirements());
        }
        if (params.count() != null) {
            builder.input("count", params.count());
        }
        if (params.testTypes() != null) {
            builder.input("testTypes", params.testTypes());
        }
        if (params.testType() != null) {
            builder.input("testType", params.testType());
        }
        if (params.feature() != null) {
            builder.input("feature", params.feature());
        }
        if (params.userStory() != null) {
            builder.input("userStory", params.userStory());
        }

        return builder.build();
    }

    /**
     * Параметры для генерации тест-кейсов.
     */
    @Builder
    public record GenerationParams(
            UUID projectId,
            @With String requirementsText,
            @With String requirements,
            @With Integer count,
            @With List<String> testTypes,
            @With String testType,
            @With String feature,
            @With String userStory
    ) {
    }

    // ==================== Analytics Contexts ====================

    /**
     * Создаёт контекст для аналитики проекта.
     */
    public AgentContext forProjectAnalytics(UUID projectId, String analysisMode, String analysisType) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);

        if (analysisMode != null) {
            builder.input("analysisMode", analysisMode);
        }
        if (analysisType != null) {
            builder.input("analysisType", analysisType);
        }

        return builder.build();
    }

    /**
     * Создаёт контекст для аналитики проекта с дополнительными параметрами.
     */
    public AgentContext forProjectAnalytics(UUID projectId, String analysisMode, String analysisType, Map<String, Object> additionalParams) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);

        if (analysisMode != null) {
            builder.input("analysisMode", analysisMode);
        }
        if (analysisType != null) {
            builder.input("analysisType", analysisType);
        }
        if (additionalParams != null) {
            additionalParams.forEach(builder::input);
        }

        return builder.build();
    }

    /**
     * Создаёт контекст для impact-анализа.
     */
    public AgentContext forImpactAnalysis(UUID projectId, List<String> changedFiles) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", "SINGLE")
                .input("analysisType", "IMPACT");

        if (changedFiles != null && !changedFiles.isEmpty()) {
            builder.input("changedFiles", changedFiles);
        }

        return builder.build();
    }

    // ==================== Enrichment Contexts ====================

    /**
     * Создаёт контекст для обогащения тест-кейсов.
     */
    public AgentContext forEnrichment(List<String> testCaseIds, UUID projectId) {
        return AgentContext.builder()
                .input("testCaseIds", testCaseIds)
                .input("projectId", projectId)
                .input("skillName", "test-case-enrichment")
                .build();
    }

    // ==================== Integration Contexts ====================

    /**
     * Создаёт контекст для интеграции.
     */
    public AgentContext forIntegration(UUID projectId, String integrationType) {
        return AgentContext.builder()
                .input("projectId", projectId)
                .input("integrationType", integrationType)
                .build();
    }

    // ==================== Bulk Operations Contexts ====================

    /**
     * Создаёт контекст для массовых операций.
     */
    public AgentContext forBulkOperation(List<UUID> testCaseIds, String operationType) {
        return AgentContext.builder()
                .input("testCaseIds", testCaseIds)
                .input("operationType", operationType)
                .build();
    }

    // ==================== Workflow Contexts ====================

    /**
     * Создаёт контекст для workflow выполнения.
     */
    public AgentContext forWorkflowExecution(UUID testCaseId, UUID projectId, String mode) {
        AgentContext.Builder builder = AgentContext.builder();

        if (testCaseId != null) {
            builder.input("testCaseId", testCaseId);
        }
        if (projectId != null) {
            builder.input("projectId", projectId);
        }
        if (mode != null) {
            builder.input("mode", mode);
        }

        return builder.build();
    }

    /**
     * Создаёт контекст для workflow выполнения с дополнительными параметрами.
     */
    public AgentContext forWorkflowExecution(UUID testCaseId, UUID projectId, String mode, Map<String, Object> additionalParams) {
        AgentContext.Builder builder = AgentContext.builder();

        if (testCaseId != null) {
            builder.input("testCaseId", testCaseId);
        }
        if (projectId != null) {
            builder.input("projectId", projectId);
        }
        if (mode != null) {
            builder.input("mode", mode);
        }
        if (additionalParams != null) {
            additionalParams.forEach(builder::input);
        }

        return builder.build();
    }

    // ==================== Analysis Contexts ====================

    /**
     * Создаёт контекст для анализа тест-кейса.
     */
    public AgentContext forTestCaseAnalysis(UUID testCaseId, String mode, String analysisType) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", testCaseId);

        if (mode != null) {
            builder.input("mode", mode);
        }
        if (analysisType != null) {
            builder.input("analysisType", analysisType);
        }

        return builder.build();
    }

    /**
     * Создаёт контекст для анализа тест-кейса с дополнительными параметрами.
     */
    public AgentContext forTestCaseAnalysis(UUID testCaseId, String mode, String analysisType, Map<String, Object> additionalParams) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", testCaseId);

        if (mode != null) {
            builder.input("mode", mode);
        }
        if (analysisType != null) {
            builder.input("analysisType", analysisType);
        }
        if (additionalParams != null) {
            additionalParams.forEach(builder::input);
        }

        return builder.build();
    }

    // ==================== Quality Gate Contexts ====================

    /**
     * Создаёт контекст для оценки качества (Quality Gate).
     */
    public AgentContext forQualityGate(UUID projectId, String releaseVersion, Map<String, Object> qualityCriteria) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);

        if (releaseVersion != null) {
            builder.input("releaseVersion", releaseVersion);
        }
        if (qualityCriteria != null) {
            builder.input("qualityCriteria", qualityCriteria);
        }

        return builder.build();
    }

    // ==================== Universal Methods ====================

    /**
     * Создаёт контекст с произвольными параметрами.
     */
    public AgentContext create(Params params) {
        AgentContext.Builder builder = AgentContext.builder();
        params.getInputs().forEach(builder::input);
        return builder.build();
    }

    /**
     * Создаёт контекст из карты параметров.
     */
    public AgentContext fromMap(Map<String, Object> params) {
        AgentContext.Builder builder = AgentContext.builder();
        if (params != null) {
            params.forEach(builder::input);
        }
        return builder.build();
    }

    /**
     * Вспомогательный класс для построения параметров.
     */
    @RequiredArgsConstructor
    public static class Params {
        private final Map<String, Object> inputs = new HashMap<>();

        public static Params create() {
            return new Params();
        }

        public Params testCaseId(UUID testCaseId) {
            inputs.put("testCaseId", testCaseId);
            return this;
        }

        public Params projectId(UUID projectId) {
            inputs.put("projectId", projectId);
            return this;
        }

        public Params requirements(String requirements) {
            inputs.put("requirements", requirements);
            return this;
        }

        public Params input(String key, Object value) {
            inputs.put(key, value);
            return this;
        }

        /**
         * Добавляет все параметры из карты.
         */
        public Params inputAll(Map<String, Object> params) {
            if (params != null) {
                inputs.putAll(params);
            }
            return this;
        }

        public Map<String, Object> getInputs() {
            return inputs;
        }
    }
}