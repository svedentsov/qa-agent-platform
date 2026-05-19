package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsEvaluationRunStep;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderStepStatus;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsEvaluationRunStepRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioPipelineService {

    private final AgentOpsEvaluationRunStepRepository stepRepository;
    private final AgentOpsJsonService jsonService;

    public List<ScenarioBuilderPipelineStepResponse> defaultPipeline(
            UUID runId,
            boolean compareWithBaseline,
            ScenarioBuilderStepStatus status
    ) {
        return defaultPipeline(runId, compareWithBaseline, status, null);
    }

    public List<ScenarioBuilderPipelineStepResponse> defaultPipeline(
            UUID runId,
            boolean compareWithBaseline,
            ScenarioBuilderStepStatus status,
            PipelineStepContext context
    ) {
        ScenarioBuilderStepStatus normalizedStatus = status == null ? ScenarioBuilderStepStatus.PENDING : status;
        PipelineStepContext safeContext = context == null ? PipelineStepContext.empty() : context;
        return List.of(
                step(runId, 1, "data_preparation", "Подготовка данных", "Загрузка датасета, предобработка и валидация входных данных", normalizedStatus.name(), "blue", safeContext.examplesBadge()),
                step(runId, 2, "agent_execution", "Запуск агента", "Отправка запросов агенту и получение ответов", normalizedStatus.name(), "green", safeContext.parallelismBadge()),
                step(runId, 3, "response_validation", "Валидация ответа", "Проверка JSON, обязательных полей и схемы", normalizedStatus.name(), "purple", safeContext.schemaBadge()),
                step(runId, 4, "confidence_scoring", "Оценка уверенности", "Расчет уровня уверенности и дополнительных метрик качества", normalizedStatus.name(), "orange", safeContext.scoringProfileBadge()),
                step(runId, 5, "baseline_comparison", "Сравнение с эталоном", "Сравнение метрик с базовой версией сценария", compareWithBaseline ? normalizedStatus.name() : ScenarioBuilderStepStatus.SKIPPED.name(), "cyan", compareWithBaseline ? "Эталон активен" : "Эталон не выбран"),
                step(runId, 6, "final_verdict", "Финальный вердикт", "Агрегация результатов и принятие финального решения", normalizedStatus.name(), "blue", safeContext.qualityThresholdBadge())
        );
    }

    public Mono<List<ScenarioBuilderPipelineStepResponse>> saveCompletedSteps(
            UUID runId,
            boolean compareWithBaseline,
            boolean success
    ) {
        return saveCompletedSteps(runId, compareWithBaseline, success, null);
    }

    public Mono<List<ScenarioBuilderPipelineStepResponse>> saveCompletedSteps(
            UUID runId,
            boolean compareWithBaseline,
            boolean success,
            PipelineStepContext context
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<AgentOpsEvaluationRunStep> steps = defaultPipeline(runId, compareWithBaseline, ScenarioBuilderStepStatus.DONE, context).stream()
                .map(step -> toEntity(step, now, success))
                .toList();
        return stepRepository.deleteByRunId(runId)
                .thenMany(Flux.fromIterable(steps).concatMap(stepRepository::save))
                .thenMany(stepRepository.findByRunIdOrderByStepOrderAsc(runId))
                .map(this::toStepResponse)
                .collectList();
    }

    public Mono<List<ScenarioBuilderPipelineStepResponse>> getRunSteps(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }
        return stepRepository.findByRunIdOrderByStepOrderAsc(runId)
                .map(this::toStepResponse)
                .collectList()
                .map(steps -> steps.isEmpty()
                        ? defaultPipeline(runId, false, ScenarioBuilderStepStatus.PENDING)
                        : steps);
    }

    private AgentOpsEvaluationRunStep toEntity(
            ScenarioBuilderPipelineStepResponse step,
            OffsetDateTime now,
            boolean success
    ) {
        String status = step.status();
        String errorMessage = null;
        if (!success && "final_verdict".equals(step.stepKey())) {
            status = ScenarioBuilderStepStatus.FAILED.name();
            errorMessage = "Проверочный запуск завершился с ошибочным статусом.";
        }
        return AgentOpsEvaluationRunStep.builder()
                .runId(step.runId())
                .stepKey(step.stepKey())
                .stepOrder(step.order())
                .title(step.title())
                .description(step.description())
                .status(status)
                .badge(step.badge())
                .colorToken(step.colorToken())
                .startedAt(now)
                .finishedAt(now)
                .durationMs(null)
                .metrics(jsonService.toJson(step.metrics() == null ? Map.of() : step.metrics()))
                .errorMessage(errorMessage)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private ScenarioBuilderPipelineStepResponse step(
            UUID runId,
            int order,
            String key,
            String title,
            String description,
            String status,
            String color,
            String badge
    ) {
        return ScenarioBuilderPipelineStepResponse.builder()
                .runId(runId)
                .stepKey(key)
                .order(order)
                .title(title)
                .description(description)
                .status(status)
                .colorToken(color)
                .badge(badge)
                .metrics(Map.of("order", order))
                .build();
    }

    private ScenarioBuilderPipelineStepResponse toStepResponse(AgentOpsEvaluationRunStep step) {
        return ScenarioBuilderPipelineStepResponse.builder()
                .id(step.getId())
                .runId(step.getRunId())
                .stepKey(step.getStepKey())
                .order(step.getStepOrder())
                .title(step.getTitle())
                .description(step.getDescription())
                .status(step.getStatus())
                .colorToken(step.getColorToken())
                .badge(step.getBadge())
                .startedAt(step.getStartedAt())
                .finishedAt(step.getFinishedAt())
                .durationMs(step.getDurationMs())
                .metrics(jsonService.toMap(step.getMetrics()))
                .errorMessage(step.getErrorMessage())
                .build();
    }

    public record PipelineStepContext(
            int exampleCount,
            int parallelism,
            String schemaName,
            String scoringProfile,
            String qualityThresholdLabel
    ) {
        public static PipelineStepContext empty() {
            return new PipelineStepContext(0, 0, null, null, null);
        }

        private String examplesBadge() {
            return exampleCount > 0 ? exampleCount + " примеров" : "Датасет не выбран";
        }

        private String parallelismBadge() {
            return parallelism > 1 ? "Параллельно: " + parallelism : "Последовательно";
        }

        private String schemaBadge() {
            return hasText(schemaName) ? "Схема: " + schemaName.trim() : "JSON-схема не выбрана";
        }

        private String scoringProfileBadge() {
            return hasText(scoringProfile) ? "Профиль: " + scoringProfile.trim() : "Профиль оценки по умолчанию";
        }

        private String qualityThresholdBadge() {
            return hasText(qualityThresholdLabel) ? "Порог качества: >= " + qualityThresholdLabel.trim() : "Порог качества не задан";
        }

        private boolean hasText(String value) {
            return value != null && !value.trim().isEmpty();
        }
    }
}
