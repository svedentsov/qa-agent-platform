package com.example.ragollama.tms.api.dto.agent.requests;

import java.util.Map;
import java.util.UUID;

/**
 * Агрегатор запросов для конкретных агентов.
 * Содержит все специализированные request DTO.
 */
public final class AgentRequests {

    private AgentRequests() {
    }

    // ==================== Adversarial Tester ====================

    public record AdversarialTesterRequest(
            UUID testCaseId,
            UUID projectId
    ) {
    }

    // ==================== Coverage Analyzer ====================

    public record CoverageAnalyzerRequest(
            UUID projectId,
            UUID testCaseId
    ) {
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

    // ==================== Clustering ====================

    public record ClusteringRequest(
            UUID projectId,
            UUID testCaseId
    ) {
    }

    // ==================== Debt Analyzer ====================

    public record DebtAnalyzerRequest(
            UUID projectId
    ) {
    }

    // ==================== Requirement Tracer ====================

    public record RequirementTracerRequest(
            UUID testCaseId,
            UUID projectId,
            String requirements
    ) {
    }

    // ==================== Quality Gate ====================

    public record QualityGateRequest(
            UUID projectId,
            String releaseVersion,
            Map<String, Object> qualityCriteria
    ) {
    }
}