package com.example.ragollama.tms.agent.api.dto.requests;

import java.util.Map;
import java.util.UUID;

/**
 * Агрегатор запросов для конкретных агентов.
 * Содержит все специализированные request DTO.
 */
public final class AgentRequests {

    private AgentRequests() {
    }

    // ==================== Test Case Generator ====================

    public record TestCaseGeneratorRequest(
            UUID projectId,
            UUID sourceId,
            String requirements,
            Integer targetCount,
            String testType,
            String priority
    ) {
    }

    // ==================== Test Designer ====================

    public record TestDesignerRequest(
            String requirements,
            String feature,
            String userStory
    ) {
    }

    // ==================== Quality Gate ====================

    public record QualityGateRequest(
            UUID projectId,
            String releaseVersion,
            Map<String, Object> qualityCriteria
    ) {
    }

    // ==================== Clustering ====================

    public record ClusteringRequest(
            UUID projectId,
            UUID testCaseId
    ) {
    }
}
