package com.example.ragollama.tms.application.service;

import com.example.ragollama.agent.AgentContext;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Утилитный класс для создания AgentContext.
 * Унифицирует создание контекста для различных сценариев запуска агентов.
 */
@Component
public class AgentContextBuilder {

    /**
     * Создаёт контекст для работы с отдельным тест-кейсом.
     */
    public AgentContext forTestCase(UUID testCaseId) {
        return AgentContext.builder()
                .input("testCaseId", testCaseId)
                .build();
    }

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
     * Создаёт контекст для генерации тест-кейсов.
     */
    public AgentContext forGeneration(UUID projectId, String requirements) {
        return AgentContext.builder()
                .input("projectId", projectId)
                .input("requirements", requirements)
                .build();
    }

    /**
     * Создаёт контекст для генерации тест-кейсов с дополнительными параметрами.
     */
    public AgentContext forGeneration(
            UUID projectId, 
            UUID sourceId,
            String requirements, 
            Integer targetCount,
            String testType,
            String priority) {
        
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId)
                .input("requirements", requirements);
        
        if (sourceId != null) {
            builder.input("sourceId", sourceId);
        }
        if (targetCount != null) {
            builder.input("targetCount", targetCount);
        }
        if (testType != null) {
            builder.input("testType", testType);
        }
        if (priority != null) {
            builder.input("priority", priority);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для анализа качества (quality gate).
     */
    public AgentContext forQualityGate(UUID projectId, String releaseVersion) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);
        
        if (releaseVersion != null) {
            builder.input("releaseVersion", releaseVersion);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для анализа качества с критериями.
     */
    public AgentContext forQualityGate(
            UUID projectId, 
            String releaseVersion, 
            Map<String, Object> qualityCriteria) {
        
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);
        
        if (releaseVersion != null) {
            builder.input("releaseVersion", releaseVersion);
        }
        if (qualityCriteria != null && !qualityCriteria.isEmpty()) {
            builder.input("qualityCriteria", qualityCriteria);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для поиска похожих тест-кейсов.
     */
    public AgentContext forSimilaritySearch(UUID testCaseId, double minSimilarity, int maxResults) {
        return AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("minSimilarity", minSimilarity)
                .input("maxResults", maxResults)
                .build();
    }

    /**
     * Создаёт контекст для поиска дубликатов.
     */
    public AgentContext forDeduplication(UUID projectId, double threshold) {
        return AgentContext.builder()
                .input("projectId", projectId)
                .input("threshold", threshold)
                .build();
    }

    /**
     * Создаёт контекст для анализа зависимостей.
     */
    public AgentContext forDependencyAnalysis(UUID testCaseId, java.util.List<UUID> relatedTestCaseIds) {
        return AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("relatedTestCaseIds", relatedTestCaseIds)
                .build();
    }

    /**
     * Создаёт контекст для трассировки требований.
     */
    public AgentContext forRequirementTracing(UUID testCaseId, UUID projectId, String requirements) {
        AgentContext.Builder builder = AgentContext.builder();
        
        if (testCaseId != null) {
            builder.input("testCaseId", testCaseId);
        }
        if (projectId != null) {
            builder.input("projectId", projectId);
        }
        if (requirements != null) {
            builder.input("requirements", requirements);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для проектирования теста.
     */
    public AgentContext forTestDesign(String requirements, String feature, String userStory) {
        AgentContext.Builder builder = AgentContext.builder();
        
        if (requirements != null) {
            builder.input("requirements", requirements);
        }
        if (feature != null) {
            builder.input("feature", feature);
        }
        if (userStory != null) {
            builder.input("userStory", userStory);
        }
        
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
     * Создаёт контекст с произвольными параметрами.
     */
    public AgentContext create(Params params) {
        AgentContext.Builder builder = AgentContext.builder();
        params.getInputs().forEach(builder::input);
        return builder.build();
    }

    // ==================== Agent-Specific Contexts ====================

    /**
     * Создаёт контекст для анализа покрытия тестами.
     */
    public AgentContext forCoverageAnalysis(UUID projectId, UUID testCaseId) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);
        
        if (testCaseId != null) {
            builder.input("testCaseId", testCaseId);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для кластеризации тест-кейсов.
     */
    public AgentContext forClustering(UUID projectId) {
        return AgentContext.builder()
                .input("projectId", projectId)
                .build();
    }

    /**
     * Создаёт контекст для анализа влияния изменений.
     */
    public AgentContext forImpactAnalysis(UUID projectId, java.util.List<String> changedFiles) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);
        
        if (changedFiles != null && !changedFiles.isEmpty()) {
            builder.input("changedFiles", changedFiles);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для анализа влияния с детальными изменениями.
     */
    public AgentContext forImpactAnalysis(
            UUID projectId, 
            java.util.List<String> changedFiles,
            Map<String, Object> codeChanges,
            String analysisType) {
        
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId);
        
        if (changedFiles != null && !changedFiles.isEmpty()) {
            builder.input("changedFiles", changedFiles);
        }
        if (codeChanges != null && !codeChanges.isEmpty()) {
            builder.input("codeChanges", codeChanges);
        }
        if (analysisType != null) {
            builder.input("analysisType", analysisType);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для анализа приоритета.
     */
    public AgentContext forPriorityAnalysis(UUID testCaseId, UUID projectId) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", testCaseId);
        
        if (projectId != null) {
            builder.input("projectId", projectId);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для ревью тест-кейса.
     */
    public AgentContext forReview(UUID testCaseId, String requirements) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", testCaseId);
        
        if (requirements != null) {
            builder.input("requirements", requirements);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для анализа техдолга.
     */
    public AgentContext forDebtAnalysis(UUID projectId) {
        return AgentContext.builder()
                .input("projectId", projectId)
                .build();
    }

    /**
     * Создаёт контекст для генерации тест-кейсов с полными параметрами.
     */
    public AgentContext forTestCaseGeneration(
            UUID projectId,
            UUID sourceId,
            String requirements,
            Integer targetCount,
            String testType,
            String priority,
            String additionalContext) {
        
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId)
                .input("requirements", requirements);
        
        if (sourceId != null) {
            builder.input("sourceId", sourceId);
        }
        if (targetCount != null) {
            builder.input("targetCount", targetCount);
        }
        if (testType != null) {
            builder.input("testType", testType);
        }
        if (priority != null) {
            builder.input("priority", priority);
        }
        if (additionalContext != null) {
            builder.input("additionalContext", additionalContext);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для запуска агента по имени.
     */
    public AgentContext forAgent(String agentName, Map<String, Object> params) {
        AgentContext.Builder builder = AgentContext.builder();
        
        if (params != null) {
            params.forEach(builder::input);
        }
        
        return builder.build();
    }

    /**
     * Создаёт контекст для workflow.
     */
    public AgentContext forWorkflow(
            String workflowType,
            UUID testCaseId,
            UUID projectId,
            String mode) {
        
        AgentContext.Builder builder = AgentContext.builder()
                .input("workflowType", workflowType)
                .input("mode", mode != null ? mode : "AUTO");
        
        if (testCaseId != null) {
            builder.input("testCaseId", testCaseId);
        }
        if (projectId != null) {
            builder.input("projectId", projectId);
        }
        
        return builder.build();
    }

    /**
     * Вспомогательный класс для построения параметров.
     */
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

        /**
         * Добавляет ID источника.
         */
        public Params sourceId(UUID sourceId) {
            inputs.put("sourceId", sourceId);
            return this;
        }

        /**
         * Добавляет целевое количество.
         */
        public Params targetCount(Integer count) {
            inputs.put("targetCount", count);
            return this;
        }

        /**
         * Добавляет тип теста.
         */
        public Params testType(String testType) {
            inputs.put("testType", testType);
            return this;
        }

        /**
         * Добавляет приоритет.
         */
        public Params priority(String priority) {
            inputs.put("priority", priority);
            return this;
        }

        /**
         * Добавляет список изменённых файлов.
         */
        public Params changedFiles(java.util.List<String> files) {
            inputs.put("changedFiles", files);
            return this;
        }

        /**
         * Добавляет версию релиза.
         */
        public Params releaseVersion(String version) {
            inputs.put("releaseVersion", version);
            return this;
        }

        /**
         * Добавляет критерии качества.
         */
        public Params qualityCriteria(Map<String, Object> criteria) {
            inputs.put("qualityCriteria", criteria);
            return this;
        }

        public Map<String, Object> getInputs() {
            return inputs;
        }
    }
}
