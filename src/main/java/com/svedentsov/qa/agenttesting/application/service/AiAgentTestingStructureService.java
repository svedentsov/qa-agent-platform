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
                warnings.add("Неизвестный навык: " + skillName);
                steps.add(new ExecutionPlanStepDto(
                        i + 1,
                        skillName,
                        "UNKNOWN",
                        List.of(),
                        List.of(),
                        List.of(),
                        false,
                        "Навык не зарегистрирован"
                ));
                continue;
            }
            List<String> missingTools = skillRegistry.missingTools(skillName).stream().sorted().toList();
            boolean executable = missingTools.isEmpty();
            if (!executable) {
                warnings.add("У навыка " + skillName + " отсутствуют инструменты: " + missingTools);
            }
            steps.add(new ExecutionPlanStepDto(
                    i + 1,
                    skillName,
                    skill.getDomain().name(),
                    skill.getSignals().stream().map(QualitySignal::name).sorted().toList(),
                    skill.getRequiredTools().stream().sorted().toList(),
                    missingTools,
                    executable,
                    executable ? "Готов" : "Отсутствуют зависимости"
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
                layer("API", "com.svedentsov.qa.agenttesting.api", "HTTP-фасад для обзора, деталей запусков и просмотра структуры",
                        component("controller", "AiAgentTestingController", "api.controller", "Единые эндпоинты панели"),
                        component("controller", "AgentTestbenchController", "api.controller", "Эндпоинты сценариев, запусков и базовых уровней"),
                        component("controller", "AiAgentTestingStructureController", "api.controller", "Эндпоинты структуры, возможностей и пробного запуска"),
                        component("dto", "AiAgentTesting*Dtos", "api.dto", "Внешние контракты ответов"),
                        component("dto", "AgentTestbenchDtos", "api.dto", "Контракты запусков и базовых уровней стенда")),
                layer("Приложение", "com.svedentsov.qa.agenttesting.application", "Сервисы сценариев использования и read-модели для UI",
                        component("service", "AgentTestbenchService", "application.service", "Операции стенда с хранением в базе данных"),
                        component("service", "AgentTestbenchProgressService", "application.service", "Поток прогресса запуска"),
                        component("service", "AiAgentTestingOverviewService", "application.service", "Портфельный обзор агентов и запусков"),
                        component("service", "AiAgentTestingRunDetailService", "application.service", "Read-модель деталей запуска и сравнения"),
                        component("service", "AiAgentTestingScenarioDetailService", "application.service", "Детали сценария и workflow подтверждения"),
                        component("service", "AiAgentTestingStructureService", "application.service", "Структура модуля и планирование выполнения")),
                layer("Домен", "com.svedentsov.qa.agenttesting.domain", "Сохраняемая модель стенда и контракты репозиториев",
                        component("entity", "TestbenchScenarioPackage", "domain.catalog.entity", "Агрегат пакета сценариев"),
                        component("entity", "TestbenchScenarioVersion", "domain.catalog.entity", "Версионированный набор входа, оракула и политики"),
                        component("entity", "TestbenchRun", "domain.run.entity", "Снимок жизненного цикла запуска"),
                        component("repository", "*Repository", "domain.*.repository", "Реактивный R2DBC-доступ к таблицам agent_testbench")),
                layer("Ядро тестирования агентов", "com.svedentsov.qa.agenttesting.agent", "Детерминированные навыки, инструменты и стратегии выполнения тестирования",
                        component("tool", "JsonShapeInspectionTool", "agent.tools", "Анализ структуры оракула и схемы"),
                        component("tool", "PolicyConstraintTool", "agent.tools", "Проверки политик"),
                        component("skill", "ScenarioOracleValidationSkill", "agent.skills", "Проверка ожидаемого поведения"),
                        component("skill", "RiskSignalSynthesisSkill", "agent.skills", "Сведение рисков"),
                        component("strategy", "AdaptiveAiAgentTestingExecutionStrategy", "agent.execution", "Адаптивное выполнение плана качества"))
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
