package com.svedentsov.qa.agenttesting.application.dto;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionMode;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AiAgentTestingStructureDtos {

    private AiAgentTestingStructureDtos() {
    }

    public record StructureOverviewDto(
            List<LayerDto> layers,
            List<CapabilityDto> capabilities,
            Map<String, Integer> componentCounts,
            OffsetDateTime generatedAt
    ) {
    }

    public record LayerDto(
            String name,
            String packageName,
            String responsibility,
            List<ComponentDto> components
    ) {
    }

    public record ComponentDto(
            String type,
            String name,
            String packageName,
            String responsibility
    ) {
    }

    public record CapabilityDto(
            String name,
            String description,
            String level,
            String domain,
            List<String> signals,
            boolean executable,
            List<String> missingTools
    ) {
    }

    public record ExecutionPlanRequest(
            String agentName,
            UUID scenarioId,
            UUID scenarioVersionId,
            AiAgentTestingExecutionMode mode,
            List<String> skillNames,
            Map<String, Object> inputPayload,
            Map<String, Object> expectedBehavior,
            Map<String, Object> policyConstraints,
            Map<String, Object> qualityProfile,
            Map<String, Object> modelConfig,
            Map<String, Object> parsedOutput,
            Map<String, Object> metrics,
            Map<String, Object> baseline,
            Map<String, Object> metadata
    ) {
    }

    public record ExecutionPlanDto(
            String agentName,
            UUID scenarioId,
            AiAgentTestingExecutionMode mode,
            List<ExecutionPlanStepDto> steps,
            List<String> warnings,
            OffsetDateTime plannedAt
    ) {
    }

    public record ExecutionPlanStepDto(
            int order,
            String skillName,
            String domain,
            List<String> signals,
            List<String> requiredTools,
            List<String> missingTools,
            boolean executable,
            String reason
    ) {
    }

    public record ExecutionDryRunDto(
            ExecutionPlanDto plan,
            AiAgentTestingExecutionReport report
    ) {
    }

    public record ExecutionDiagnosticsDto(
            OffsetDateTime generatedAt,
            int registeredStrategies,
            List<ExecutionStrategyStatusDto> strategies,
            int registeredSkills,
            int executableSkills,
            List<ExecutionSkillStatusDto> skills,
            int registeredTools,
            List<ExecutionToolStatusDto> tools
    ) {
    }

    public record ExecutionStrategyStatusDto(
            String mode,
            boolean registered,
            String className
    ) {
    }

    public record ExecutionSkillStatusDto(
            String name,
            String description,
            String domain,
            List<String> signals,
            List<String> requiredTools,
            List<String> missingTools,
            boolean executable
    ) {
    }

    public record ExecutionToolStatusDto(
            String name,
            String description,
            List<String> signals
    ) {
    }
}
