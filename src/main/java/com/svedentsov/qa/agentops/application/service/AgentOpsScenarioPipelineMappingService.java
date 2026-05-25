package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRuntimeContractResponse;
import com.svedentsov.qa.agentops.application.config.AgentOpsScenarioRuntimeContractProperties;
import com.svedentsov.qa.agentops.domain.runinspector.model.AgentOpsRunTraceEventType;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderStepStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AgentOpsScenarioPipelineMappingService {

    private final AgentOpsScenarioRuntimeContractProperties properties;

    public AgentOpsScenarioPipelineMappingService() {
        this(new AgentOpsScenarioRuntimeContractProperties());
    }

    @Autowired
    public AgentOpsScenarioPipelineMappingService(AgentOpsScenarioRuntimeContractProperties properties) {
        this.properties = properties == null ? new AgentOpsScenarioRuntimeContractProperties() : properties;
    }

    public List<StepDefinition> definitions(boolean compareWithBaseline) {
        Map<String, AgentOpsScenarioRuntimeContractProperties.PipelineStep> overrides = properties.getPipelineMapping().stream()
                .filter(step -> hasText(step.getStepKey()))
                .collect(Collectors.toMap(
                        step -> step.getStepKey().trim(),
                        Function.identity(),
                        (left, right) -> right
                ));
        return List.of(
                new StepDefinition(
                        "data_preparation",
                        1,
                        "Подготовка данных",
                        "Загрузка датасета, предобработка и валидация входных данных",
                        "blue",
                        List.of(AgentOpsRunTraceEventType.USER_INPUT),
                        List.of(),
                        true,
                        ScenarioBuilderStepStatus.FAILED,
                        "Нет runtime-события входных данных."
                ),
                new StepDefinition(
                        "agent_execution",
                        2,
                        "Запуск агента",
                        "Отправка запросов агенту и получение ответов",
                        "green",
                        List.of(AgentOpsRunTraceEventType.AGENT_START),
                        List.of(AgentOpsRunTraceEventType.TOOL_CALL, AgentOpsRunTraceEventType.AGENT_OUTPUT, AgentOpsRunTraceEventType.ERROR),
                        true,
                        ScenarioBuilderStepStatus.FAILED,
                        "Нет runtime-события запуска агента."
                ),
                new StepDefinition(
                        "response_validation",
                        3,
                        "Валидация ответа",
                        "Проверка JSON, обязательных полей и схемы",
                        "purple",
                        List.of(AgentOpsRunTraceEventType.RESPONSE_VALIDATION),
                        List.of(AgentOpsRunTraceEventType.AGENT_OUTPUT),
                        true,
                        ScenarioBuilderStepStatus.FAILED,
                        "Нет runtime-события проверки ответа."
                ),
                new StepDefinition(
                        "confidence_scoring",
                        4,
                        "Оценка уверенности",
                        "Расчет уровня уверенности и дополнительных метрик качества",
                        "orange",
                        List.of(AgentOpsRunTraceEventType.SCORECARD_CALCULATED),
                        List.of(),
                        true,
                        ScenarioBuilderStepStatus.FAILED,
                        "Нет runtime-события расчета scorecard."
                ),
                new StepDefinition(
                        "baseline_comparison",
                        5,
                        "Сравнение с эталоном",
                        "Сравнение метрик с базовой версией сценария",
                        "cyan",
                        compareWithBaseline ? List.of(AgentOpsRunTraceEventType.BASELINE_COMPARISON) : List.of(),
                        List.of(),
                        compareWithBaseline,
                        compareWithBaseline ? ScenarioBuilderStepStatus.FAILED : ScenarioBuilderStepStatus.SKIPPED,
                        compareWithBaseline
                                ? "Нет фактического runtime-события сравнения с эталоном."
                                : "Эталон не выбран."
                ),
                new StepDefinition(
                        "final_verdict",
                        6,
                        "Финальный вердикт",
                        "Агрегация результатов и принятие финального решения",
                        "blue",
                        List.of(AgentOpsRunTraceEventType.SCORECARD_CALCULATED),
                        List.of(AgentOpsRunTraceEventType.ERROR),
                        true,
                        ScenarioBuilderStepStatus.FAILED,
                        "Нет runtime-события финального вердикта."
                )
        ).stream()
                .map(definition -> applyOverride(definition, overrides.get(definition.stepKey()), compareWithBaseline))
                .toList();
    }

    public ScenarioBuilderRuntimeContractResponse contract(boolean compareWithBaseline) {
        return new ScenarioBuilderRuntimeContractResponse(
                properties.getVersion(),
                eventTypes(),
                definitions(compareWithBaseline).stream()
                        .map(this::toMappingDto)
                        .toList()
        );
    }

    public List<String> requiredEventCodes(boolean compareWithBaseline) {
        return definitions(compareWithBaseline).stream()
                .filter(StepDefinition::required)
                .flatMap(definition -> definition.expectedEventTypes().stream())
                .map(AgentOpsRunTraceEventType::code)
                .distinct()
                .toList();
    }

    public List<String> knownEventCodes() {
        return AgentOpsRunTraceEventType.knownCodes();
    }

    private List<ScenarioBuilderRuntimeContractResponse.EventTypeDto> eventTypes() {
        return Arrays.stream(AgentOpsRunTraceEventType.values())
                .map(type -> new ScenarioBuilderRuntimeContractResponse.EventTypeDto(
                        type.code(),
                        type.label(),
                        type.description(),
                        type.terminal(),
                        type.failure()
                ))
                .toList();
    }

    private ScenarioBuilderRuntimeContractResponse.PipelineStepMappingDto toMappingDto(StepDefinition definition) {
        return new ScenarioBuilderRuntimeContractResponse.PipelineStepMappingDto(
                definition.stepKey(),
                definition.order(),
                definition.title(),
                definition.expectedEventCodes(),
                definition.optionalEventCodes(),
                definition.required(),
                definition.missingStatus().name(),
                definition.missingReason()
        );
    }

    private StepDefinition applyOverride(
            StepDefinition definition,
            AgentOpsScenarioRuntimeContractProperties.PipelineStep override,
            boolean compareWithBaseline
    ) {
        if (override == null) {
            return definition;
        }
        return new StepDefinition(
                definition.stepKey(),
                definition.order(),
                firstNonBlank(override.getTitle(), definition.title()),
                firstNonBlank(override.getDescription(), definition.description()),
                firstNonBlank(override.getColorToken(), definition.colorToken()),
                eventTypes(override.getExpectedEventTypes(), definition.expectedEventTypes()),
                eventTypes(override.getOptionalEventTypes(), definition.optionalEventTypes()),
                override.getRequired() == null ? definition.required() : override.getRequired(),
                missingStatus(override.getMissingStatus(), definition.missingStatus(), compareWithBaseline, definition.stepKey()),
                firstNonBlank(override.getMissingReason(), definition.missingReason())
        );
    }

    private List<AgentOpsRunTraceEventType> eventTypes(
            List<String> configured,
            List<AgentOpsRunTraceEventType> fallback
    ) {
        if (configured == null || configured.isEmpty()) {
            return fallback;
        }
        List<AgentOpsRunTraceEventType> types = configured.stream()
                .map(AgentOpsRunTraceEventType::from)
                .flatMap(java.util.Optional::stream)
                .toList();
        return types.isEmpty() ? fallback : types;
    }

    private ScenarioBuilderStepStatus missingStatus(
            String configured,
            ScenarioBuilderStepStatus fallback,
            boolean compareWithBaseline,
            String stepKey
    ) {
        if ("baseline_comparison".equals(stepKey) && !compareWithBaseline) {
            return ScenarioBuilderStepStatus.SKIPPED;
        }
        if (!hasText(configured)) {
            return fallback;
        }
        try {
            return ScenarioBuilderStepStatus.valueOf(configured.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private String firstNonBlank(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    public record StepDefinition(
            String stepKey,
            int order,
            String title,
            String description,
            String colorToken,
            List<AgentOpsRunTraceEventType> expectedEventTypes,
            List<AgentOpsRunTraceEventType> optionalEventTypes,
            boolean required,
            ScenarioBuilderStepStatus missingStatus,
            String missingReason
    ) {
        public List<String> expectedEventCodes() {
            return expectedEventTypes.stream()
                    .map(AgentOpsRunTraceEventType::code)
                    .toList();
        }

        public List<String> optionalEventCodes() {
            return optionalEventTypes.stream()
                    .map(AgentOpsRunTraceEventType::code)
                    .toList();
        }

        public List<String> allEventCodes() {
            return List.of(expectedEventCodes(), optionalEventCodes()).stream()
                    .flatMap(List::stream)
                    .distinct()
                    .toList();
        }
    }
}
