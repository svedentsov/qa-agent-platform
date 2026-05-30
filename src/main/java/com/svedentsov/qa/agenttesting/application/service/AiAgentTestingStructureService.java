package com.svedentsov.qa.agenttesting.application.service;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingCapability;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionMode;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionPlan;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionService;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionStrategy;
import com.svedentsov.qa.agenttesting.agent.execution.StrategyResolver;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkill;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillRegistry;
import com.svedentsov.qa.agenttesting.agent.skills.BaselineRegressionSkill;
import com.svedentsov.qa.agenttesting.agent.skills.OutputQualityAssessmentSkill;
import com.svedentsov.qa.agenttesting.agent.skills.PolicyComplianceSkill;
import com.svedentsov.qa.agenttesting.agent.skills.RiskSignalSynthesisSkill;
import com.svedentsov.qa.agenttesting.agent.skills.ScenarioOracleValidationSkill;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingTool;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingToolRegistry;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.CapabilityDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ComponentDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionDryRunDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionDiagnosticsDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionPlanDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionPlanRequest;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionPlanStepDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionSkillStatusDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionStrategyStatusDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionToolStatusDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.LayerDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.StructureOverviewDto;
import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AiAgentTestingStructureService {

    private final AiAgentTestingSkillRegistry skillRegistry;
    private final AiAgentTestingToolRegistry toolRegistry;
    private final AiAgentTestingExecutionService executionService;
    private final StrategyResolver strategyResolver;

    public StructureOverviewDto overview() {
        List<LayerDto> layers = layers();
        List<CapabilityDto> capabilities = capabilities();
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        layers.forEach(layer -> counts.put(layer.name(), layer.components().size()));
        counts.put("skills", skillRegistry.all().size());
        counts.put("tools", toolRegistry.all().size());

        return new StructureOverviewDto(layers, capabilities, counts, OffsetDateTime.now());
    }

    public List<CapabilityDto> capabilities() {
        List<CapabilityDto> result = new ArrayList<>();
        skillRegistry.capabilities().stream()
                .map(this::skillCapability)
                .forEach(result::add);
        toolRegistry.capabilities().stream()
                .map(capability -> new CapabilityDto(
                        capability.name(),
                        capability.description(),
                        capability.level().name(),
                        capability.domain().name(),
                        capability.signals().stream().map(QualitySignal::name).sorted().toList(),
                        true,
                        List.of()
                ))
                .forEach(result::add);

        return result.stream()
                .sorted(Comparator.comparing(CapabilityDto::level).thenComparing(CapabilityDto::name))
                .toList();
    }

    public ExecutionDiagnosticsDto diagnostics() {
        Map<AiAgentTestingExecutionMode, AiAgentTestingExecutionStrategy> strategies = strategyResolver.getRegisteredStrategies();
        List<ExecutionStrategyStatusDto> strategyStatuses = Arrays.stream(AiAgentTestingExecutionMode.values())
                .map(mode -> {
                    AiAgentTestingExecutionStrategy strategy = strategies.get(mode);
                    return new ExecutionStrategyStatusDto(
                            mode.name(),
                            strategy != null,
                            strategy == null ? null : strategy.getClass().getName()
                    );
                })
                .toList();

        List<ExecutionSkillStatusDto> skillStatuses = skillRegistry.all().stream()
                .map(skill -> toSkillStatus(skill))
                .sorted(Comparator.comparing(ExecutionSkillStatusDto::name))
                .toList();

        List<ExecutionToolStatusDto> toolStatuses = toolRegistry.all().stream()
                .map(tool -> toToolStatus(tool))
                .sorted(Comparator.comparing(ExecutionToolStatusDto::name))
                .toList();

        int executableSkills = (int) skillStatuses.stream()
                .filter(ExecutionSkillStatusDto::executable)
                .count();

        return new ExecutionDiagnosticsDto(
                OffsetDateTime.now(),
                strategyStatuses.size(),
                strategyStatuses,
                skillStatuses.size(),
                executableSkills,
                skillStatuses,
                toolStatuses.size(),
                toolStatuses
        );
    }

    public ExecutionPlanDto plan(ExecutionPlanRequest request) {
        AiAgentTestingExecutionMode mode = resolveMode(request);
        List<String> skillNames = resolveSkills(request, mode);
        List<String> warnings = new ArrayList<>();
        List<ExecutionPlanStepDto> steps = new ArrayList<>();

        for (int i = 0; i < skillNames.size(); i++) {
            String skillName = skillNames.get(i);
            AiAgentTestingSkill skill = skillRegistry.find(skillName).orElse(null);
            if (skill == null) {
                warnings.add("Unknown skill: " + skillName);
                steps.add(new ExecutionPlanStepDto(
                        i + 1,
                        skillName,
                        "UNKNOWN",
                        List.of(),
                        List.of(),
                        List.of(),
                        false,
                        "Skill is not registered"
                ));
                continue;
            }
            List<String> missingTools = skillRegistry.missingTools(skillName).stream().sorted().toList();
            boolean executable = missingTools.isEmpty();
            if (!executable) {
                warnings.add("Skill " + skillName + " is missing tools: " + missingTools);
            }
            steps.add(new ExecutionPlanStepDto(
                    i + 1,
                    skillName,
                    skill.getDomain().name(),
                    skill.getSignals().stream().map(QualitySignal::name).sorted().toList(),
                    skill.getRequiredTools().stream().sorted().toList(),
                    missingTools,
                    executable,
                    executable ? "Ready" : "Dependencies missing"
            ));
        }

        return new ExecutionPlanDto(
                safeAgentName(request.agentName()),
                request.scenarioId(),
                mode,
                steps,
                warnings,
                OffsetDateTime.now()
        );
    }

    public Mono<ExecutionDryRunDto> dryRun(ExecutionPlanRequest request) {
        ExecutionPlanDto planDto = plan(request);
        AiAgentTestingContext context = toContext(request);
        AiAgentTestingExecutionPlan plan = new AiAgentTestingExecutionPlan(
                planDto.mode(),
                planDto.steps().stream()
                        .filter(ExecutionPlanStepDto::executable)
                        .map(ExecutionPlanStepDto::skillName)
                        .toList(),
                false
        );
        return executionService.execute(context, plan)
                .map(report -> new ExecutionDryRunDto(planDto, report));
    }

    private CapabilityDto skillCapability(AiAgentTestingCapability capability) {
        List<String> missingTools = skillRegistry.missingTools(capability.name()).stream().sorted().toList();
        return new CapabilityDto(
                capability.name(),
                capability.description(),
                capability.level().name(),
                capability.domain().name(),
                capability.signals().stream().map(QualitySignal::name).sorted().toList(),
                missingTools.isEmpty(),
                missingTools
        );
    }

    private ExecutionSkillStatusDto toSkillStatus(AiAgentTestingSkill skill) {
        List<String> requiredTools = skill.getRequiredTools().stream().sorted().toList();
        List<String> missingTools = skillRegistry.missingTools(skill.getName()).stream().sorted().toList();

        return new ExecutionSkillStatusDto(
                skill.getName(),
                skill.getDescription(),
                skill.getDomain().name(),
                toSignalNames(skill.getSignals()),
                requiredTools,
                missingTools,
                missingTools.isEmpty()
        );
    }

    private ExecutionToolStatusDto toToolStatus(AiAgentTestingTool<?, ?> tool) {
        return new ExecutionToolStatusDto(
                tool.getName(),
                tool.getDescription(),
                toSignalNames(tool.getSignals())
        );
    }

    private List<String> toSignalNames(java.util.Set<QualitySignal> signals) {
        return signals.stream().map(QualitySignal::name).sorted().toList();
    }

    private AiAgentTestingExecutionMode resolveMode(ExecutionPlanRequest request) {
        return request == null || request.mode() == null
                ? AiAgentTestingExecutionMode.ADAPTIVE
                : request.mode();
    }

    private List<String> resolveSkills(ExecutionPlanRequest request, AiAgentTestingExecutionMode mode) {
        if (request == null) {
            return defaultSkills(false);
        }

        if (request.skillNames() != null && !request.skillNames().isEmpty()) {
            return request.skillNames().stream().distinct().toList();
        }

        return switch (mode) {
            case SINGLE, BATCH -> List.of(ScenarioOracleValidationSkill.NAME);
            case COMBINED, AUTO, ADAPTIVE -> defaultSkills(request.baseline() != null && !request.baseline().isEmpty());
            case SEQUENTIAL -> defaultSkills(request.baseline() != null && !request.baseline().isEmpty());
        };
    }

    private List<String> defaultSkills(boolean includeBaseline) {
        List<String> skillNames = new ArrayList<>(List.of(
                ScenarioOracleValidationSkill.NAME,
                PolicyComplianceSkill.NAME,
                OutputQualityAssessmentSkill.NAME
        ));
        if (includeBaseline) {
            skillNames.add(BaselineRegressionSkill.NAME);
        }
        skillNames.add(RiskSignalSynthesisSkill.NAME);
        return skillNames.stream().distinct().toList();
    }

    private AiAgentTestingContext toContext(ExecutionPlanRequest request) {
        return new AiAgentTestingContext(
                null,
                safeAgentName(request.agentName()),
                request.scenarioId(),
                request.scenarioVersionId(),
                request.inputPayload(),
                request.expectedBehavior(),
                request.policyConstraints(),
                request.qualityProfile(),
                request.modelConfig(),
                request.parsedOutput(),
                request.metrics(),
                request.baseline(),
                request.metadata()
        );
    }

    private List<LayerDto> layers() {
        return List.of(
                layer("API", "com.svedentsov.qa.agenttesting.api", "HTTP facade for overview, run details, and structure discovery",
                        component("controller", "AiAgentTestingController", "api.controller", "Unified dashboard endpoints"),
                        component("controller", "AgentTestbenchController", "api.controller", "Scenario/run/baseline endpoints"),
                        component("controller", "AiAgentTestingStructureController", "api.controller", "Structure, capability, and dry-run endpoints"),
                        component("dto", "AiAgentTesting*Dtos", "api.dto", "External response contracts"),
                        component("dto", "AgentTestbenchDtos", "api.dto", "Testbench run and baseline contracts")),
                layer("Application", "com.svedentsov.qa.agenttesting.application", "Use-case services and read models for the UI",
                        component("service", "AgentTestbenchService", "application.service", "Database-backed testbench operations"),
                        component("service", "AgentTestbenchProgressService", "application.service", "Run progress stream"),
                        component("service", "AiAgentTestingOverviewService", "application.service", "Portfolio overview of agents and runs"),
                        component("service", "AiAgentTestingRunDetailService", "application.service", "Run detail and comparison read model"),
                        component("service", "AiAgentTestingScenarioDetailService", "application.service", "Scenario detail and approval workflow"),
                        component("service", "AiAgentTestingStructureService", "application.service", "Module structure and execution planning")),
                layer("Domain", "com.svedentsov.qa.agenttesting.domain", "Persistent testbench model and repository contracts",
                        component("entity", "TestbenchScenarioPackage", "domain.catalog.entity", "Scenario package aggregate"),
                        component("entity", "TestbenchScenarioVersion", "domain.catalog.entity", "Versioned input/oracle/policy bundle"),
                        component("entity", "TestbenchRun", "domain.run.entity", "Run lifecycle snapshot"),
                        component("repository", "*Repository", "domain.*.repository", "Reactive R2DBC access to agent_testbench tables")),
                layer("Agent Testing Core", "com.svedentsov.qa.agenttesting.agent", "Deterministic testing skills, tools, and execution strategies",
                        component("tool", "JsonShapeInspectionTool", "agent.tools", "Oracle/schema shape analysis"),
                        component("tool", "PolicyConstraintTool", "agent.tools", "Policy checks"),
                        component("skill", "ScenarioOracleValidationSkill", "agent.skills", "Expected behavior validation"),
                        component("skill", "RiskSignalSynthesisSkill", "agent.skills", "Risk synthesis"),
                        component("strategy", "AdaptiveAiAgentTestingExecutionStrategy", "agent.execution", "Adaptive quality plan execution"))
        );
    }

    private LayerDto layer(String name, String packageName, String responsibility, ComponentDto... components) {
        return new LayerDto(name, packageName, responsibility, List.of(components));
    }

    private ComponentDto component(String type, String name, String packageName, String responsibility) {
        return new ComponentDto(type, name, packageName, responsibility);
    }

    private String safeAgentName(String agentName) {
        return agentName == null || agentName.isBlank() ? "unknown-agent" : agentName;
    }
}
