package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository.RelatedFailureRow;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository.ScenarioDetailsRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FailureDiagnosticsService {

    private static final int MAX_LOG_LINES = 200;

    private final RunInspectorService runInspectorService;
    private final RunReviewDetailsService runReviewDetailsService;
    private final AgentEvaluationPanelService evaluationPanelService;
    private final FailureDiagnosticsReadRepository readRepository;
    private final FailureDiagnosticsDiffService diffService;
    private final FailureDiagnosticsRootCauseService rootCauseService;
    private final AgentOpsJsonService jsonService;

    public Mono<FailureDiagnosticsResponse> getFailureDiagnostics(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            String selectedStepCode,
            boolean includeTracePayload
    ) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        Mono<Optional<ScenarioDetailsRow>> scenarioMono = readRepository.findScenarioForRun(runId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<RunInspectorResponse> inspectorMono = runInspectorService.getRunInspector(
                runId,
                modelVersionId,
                projectId,
                null,
                null,
                true
        );
        Mono<RunReviewDetailsResponse> reviewMono = runReviewDetailsService.getRunReviewDetails(
                        runId,
                        modelVersionId,
                        projectId,
                        null,
                        null,
                        true
                )
                .onErrorResume(error -> Mono.just(emptyReview(runId, modelVersionId, projectId)));
        Mono<Optional<AgentEvaluationPanelResponse>> panelMono = evaluationPanelService.getPanel(
                        runId,
                        modelVersionId,
                        projectId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        true
                )
                .map(Optional::of)
                .onErrorReturn(Optional.empty());

        return Mono.zip(scenarioMono, inspectorMono, reviewMono, panelMono)
                .flatMap(tuple -> {
                    Optional<ScenarioDetailsRow> scenario = tuple.getT1();
                    RunInspectorResponse inspector = tuple.getT2();
                    RunReviewDetailsResponse review = tuple.getT3();
                    Optional<AgentEvaluationPanelResponse> panel = tuple.getT4();
                    FailureDiagnosticsResponse.FailureReasonDto failureReason = buildFailureReason(
                            scenario.orElse(null),
                            inspector,
                            review,
                            panel.orElse(null)
                    );
                    return readRepository.findRelatedFailures(
                                    runId,
                                    scenario.map(ScenarioDetailsRow::scenarioId).orElse(null),
                                    failureReason.metricCode(),
                                    failureReason.assertionCode(),
                                    5
                            )
                            .collectList()
                            .map(related -> buildResponse(
                                    runId,
                                    modelVersionId,
                                    projectId,
                                    selectedStepCode,
                                    includeTracePayload,
                                    scenario.orElse(null),
                                    inspector,
                                    review,
                                    panel.orElse(null),
                                    failureReason,
                                    related
                            ));
                });
    }

    private FailureDiagnosticsResponse buildResponse(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            String selectedStepCode,
            boolean includeTracePayload,
            ScenarioDetailsRow scenario,
            RunInspectorResponse inspector,
            RunReviewDetailsResponse review,
            AgentEvaluationPanelResponse panel,
            FailureDiagnosticsResponse.FailureReasonDto failureReason,
            List<RelatedFailureRow> relatedRows
    ) {
        Map<String, Object> inputPayload = scenario == null ? Map.of() : safeMap(scenario.inputPayload());
        Map<String, Object> expectedOutcome = scenario == null ? Map.of() : safeMap(scenario.expectedOutcome());
        Map<String, Object> scenarioMetadata = scenario == null ? Map.of() : safeMap(scenario.scenarioMetadata());
        String userInput = userInput(inputPayload);
        FailureDiagnosticsResponse.AssertionDto assertion = assertion(failureReason, panel, inspector);
        String expectedText = firstNonBlank(
                assertion == null ? null : assertion.expected(),
                expectedText(expectedOutcome),
                expectedText(nestedMap(scenarioMetadata, "expectedOutcome"))
        );
        String actualText = firstNonBlank(
                assertion == null ? null : assertion.actual(),
                actualText(scenarioMetadata),
                actualText(outputPayload(review)),
                actualFromTrace(inspector)
        );
        FailureDiagnosticsResponse.FailedStepDto failedStep = failedStep(
                selectedStepCode,
                failureReason,
                inspector,
                assertion,
                userInput,
                expectedText,
                actualText,
                expectedOutcome,
                scenarioMetadata
        );
        FailureDiagnosticsResponse.StackTraceDto stackTrace = stackTrace(inspector, scenarioMetadata);
        FailureDiagnosticsResponse.LogsTraceDto logs = logsTrace(inspector);
        FailureDiagnosticsResponse.RootCauseDto rootCause = rootCauseService.buildRootCause(failureReason, inspector);
        List<FailureDiagnosticsResponse.RelatedFailureDto> relatedFailures = relatedRows.stream()
                .map(this::relatedFailure)
                .toList();

        return FailureDiagnosticsResponse.builder()
                .header(header(runId, modelVersionId, projectId, scenario, inspector, review))
                .navigation(navigation(runId, modelVersionId, projectId))
                .testCase(testCase(scenario, inputPayload, expectedOutcome, userInput))
                .resultSummary(resultSummary(inspector, review, panel, scenario))
                .failureReason(failureReason)
                .status(status(failureReason, inspector, panel))
                .failedStep(failedStep)
                .rootCause(rootCause)
                .logsTrace(logs)
                .stackTrace(stackTrace)
                .relatedFailures(relatedFailures)
                .retryOptions(retryOptions(scenario))
                .pageMeta(FailureDiagnosticsResponse.PageMetaDto.builder()
                        .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .includeTracePayload(includeTracePayload)
                        .relatedFailureCount(relatedFailures.size())
                        .logLineCount(logs.total())
                        .stackTraceAvailable(stackTrace.available())
                        .warnings(warnings(scenario, inspector, panel))
                        .build())
                .build();
    }

    private FailureDiagnosticsResponse.HeaderDto header(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            ScenarioDetailsRow scenario,
            RunInspectorResponse inspector,
            RunReviewDetailsResponse review
    ) {
        RunInspectorResponse.RunHeaderDto inspectorHeader = inspector == null ? null : inspector.runHeader();
        RunReviewDetailsResponse.HeaderDto reviewHeader = review == null ? null : review.header();
        Map<String, Object> source = new LinkedHashMap<>();
        if (scenario != null) {
            source.putAll(safeMap(scenario.inputPayload()));
            source.putAll(safeMap(scenario.scenarioMetadata()));
        }
        return FailureDiagnosticsResponse.HeaderDto.builder()
                .runId(runId)
                .displayRunId(displayRunId(runId))
                .projectId(firstNonNull(
                        projectId,
                        scenario == null ? null : scenario.projectId(),
                        inspectorHeader == null ? null : inspectorHeader.projectId(),
                        reviewHeader == null ? null : reviewHeader.projectId()
                ))
                .scorecardId(firstNonNull(
                        inspectorHeader == null ? null : inspectorHeader.scorecardId(),
                        reviewHeader == null ? null : reviewHeader.scorecardId()
                ))
                .modelVersionId(firstNonNull(
                        modelVersionId,
                        scenario == null ? null : scenario.modelVersionId(),
                        inspectorHeader == null ? null : inspectorHeader.modelVersionId(),
                        reviewHeader == null ? null : reviewHeader.modelVersionId()
                ))
                .status(firstNonBlank(
                        scenario == null ? null : scenario.runStatus(),
                        inspectorHeader == null ? null : inspectorHeader.status(),
                        reviewHeader == null ? null : reviewHeader.status()
                ))
                .verdict(firstNonBlank(
                        scenario == null ? null : scenario.runVerdict(),
                        inspectorHeader == null ? null : inspectorHeader.verdict(),
                        reviewHeader == null ? null : reviewHeader.verdict()
                ))
                .agentName(firstNonBlank(
                        scenario == null ? null : scenario.agentName(),
                        inspectorHeader == null ? null : inspectorHeader.agentName(),
                        reviewHeader == null ? null : reviewHeader.agentName()
                ))
                .agentLevel(firstNonBlank(
                        scenario == null ? null : scenario.agentLevel(),
                        inspectorHeader == null ? null : inspectorHeader.agentLevel(),
                        reviewHeader == null ? null : reviewHeader.agentLevel()
                ))
                .scenario(firstNonBlank(
                        scenario == null ? null : scenario.scenarioName(),
                        inspectorHeader == null ? null : inspectorHeader.scenario(),
                        reviewHeader == null ? null : reviewHeader.scenario()
                ))
                .modelName(firstNonBlank(
                        scenario == null ? null : scenario.modelName(),
                        inspectorHeader == null ? null : inspectorHeader.modelName(),
                        reviewHeader == null ? null : reviewHeader.modelName()
                ))
                .environment(firstNonBlank(
                        scenario == null ? null : scenario.environment(),
                        inspectorHeader == null ? null : inspectorHeader.environment(),
                        reviewHeader == null ? null : reviewHeader.environment()
                ))
                .startedAt(firstNonNull(
                        scenario == null ? null : scenario.startedAt(),
                        inspectorHeader == null ? null : inspectorHeader.startedAt(),
                        reviewHeader == null ? null : reviewHeader.startedAt()
                ))
                .durationMs(firstNonNull(
                        inspectorHeader == null ? null : inspectorHeader.durationMs(),
                        reviewHeader == null ? null : reviewHeader.durationMs()
                ))
                .triggeredBy(firstNonBlank(
                        textFrom(source, "triggeredBy", "triggered_by", "createdBy", "created_by", "source"),
                        scenario == null ? null : scenario.createdBy(),
                        "API"
                ))
                .commitSha(textFrom(source, "commit", "commitSha", "commit_sha", "gitCommit", "revision"))
                .commitUrl(textFrom(source, "commitUrl", "commit_url", "gitUrl", "revisionUrl", "revision_url"))
                .build();
    }

    private FailureDiagnosticsResponse.NavigationDto navigation(UUID runId, UUID modelVersionId, UUID projectId) {
        String query = query(modelVersionId, projectId);
        return FailureDiagnosticsResponse.NavigationDto.builder()
                .inspectorPath("/agentops/run-inspector?runId=" + runId + query)
                .reviewDetailsPath("/agentops/run-review-details?runId=" + runId + query)
                .evaluationPanelPath("/agentops/evaluation-panel?runId=" + runId + query)
                .lineagePath("/agentops/run-lineage?runId=" + runId + query)
                .supportQualityPath("/agentops/support-quality")
                .build();
    }

    private FailureDiagnosticsResponse.TestCaseDto testCase(
            ScenarioDetailsRow scenario,
            Map<String, Object> inputPayload,
            Map<String, Object> expectedOutcome,
            String userInput
    ) {
        return FailureDiagnosticsResponse.TestCaseDto.builder()
                .scenarioId(scenario == null ? null : scenario.scenarioId())
                .testCaseId(scenario == null ? null : scenario.scenarioCode())
                .title(firstNonBlank(scenario == null ? null : scenario.scenarioName(), scenario == null ? null : scenario.scenarioCode()))
                .description(scenario == null ? null : scenario.scenarioDescription())
                .packageCode(scenario == null ? null : scenario.packageCode())
                .packageName(scenario == null ? null : scenario.packageName())
                .userInput(userInput)
                .inputPayload(inputPayload)
                .expectedOutcome(expectedOutcome)
                .riskTags(scenario == null ? List.of() : jsonService.toStringList(scenario.riskTags()))
                .build();
    }

    private FailureDiagnosticsResponse.ResultSummaryDto resultSummary(
            RunInspectorResponse inspector,
            RunReviewDetailsResponse review,
            AgentEvaluationPanelResponse panel,
            ScenarioDetailsRow scenario
    ) {
        int traceCount = inspector == null || inspector.traceEvents() == null ? 0 : inspector.traceEvents().size();
        int failedAssertions = failedAssertionCount(inspector, review, panel);
        int hardGateTotal = review == null || review.scorePanel() == null ? 0 : review.scorePanel().hardGatesTotal();
        int hardGateViolations = review == null || review.scorePanel() == null ? 0 : review.scorePanel().hardGateViolations();
        int assertionsTotal = Math.max(failedAssertions, hardGateTotal + triggeredCheckCount(inspector));
        int assertionsPassed = Math.max(0, assertionsTotal - Math.max(failedAssertions, hardGateViolations));
        BigDecimal score = scorePercent(firstNonNull(
                scenario == null ? null : scenario.runScore(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().adjustedScore(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().totalScore(),
                review == null || review.header() == null ? null : review.header().score()
        ));
        String severity = severity(score, failedAssertions, hardGateViolations, failureMetricCodes(panel, inspector));
        return FailureDiagnosticsResponse.ResultSummaryDto.builder()
                .stepsExecuted(traceCount)
                .stepsTotal(traceCount)
                .assertionsPassed(assertionsPassed)
                .assertionsFailed(failedAssertions)
                .assertionsTotal(assertionsTotal)
                .scorePercent(score)
                .severity(severity)
                .severityLabel(label(severity))
                .verdict(firstNonBlank(
                        scenario == null ? null : scenario.runVerdict(),
                        inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().verdict(),
                        review == null || review.header() == null ? null : review.header().verdict()
                ))
                .build();
    }

    private FailureDiagnosticsResponse.FailureReasonDto buildFailureReason(
            ScenarioDetailsRow scenario,
            RunInspectorResponse inspector,
            RunReviewDetailsResponse review,
            AgentEvaluationPanelResponse panel
    ) {
        AgentEvaluationPanelResponse.FailedAssertionDto assertion = firstFailedAssertion(panel);
        if (assertion != null) {
            String category = category(assertion.metricCode(), assertion.signalCode(), assertion.source(), assertion.title(), scenario);
            return FailureDiagnosticsResponse.FailureReasonDto.builder()
                    .title(firstNonBlank(assertion.title(), assertion.code(), "Проверка провалена"))
                    .summary(failureSummary(assertion))
                    .category(category)
                    .source(firstNonBlank(assertion.source(), "assertion"))
                    .metricCode(assertion.metricCode())
                    .signalCode(assertion.signalCode())
                    .assertionCode(assertion.code())
                    .build();
        }
        RunInspectorResponse.TriggeredCheckDto triggeredCheck = firstFailedTriggeredCheck(inspector);
        if (triggeredCheck != null) {
            return FailureDiagnosticsResponse.FailureReasonDto.builder()
                    .title(firstNonBlank(triggeredCheck.name(), triggeredCheck.code(), "Триггерная проверка провалена"))
                    .summary(firstNonBlank(triggeredCheck.description(), "Настроенная проверка качества провалена."))
                    .category(category(triggeredCheck.metricCode(), triggeredCheck.signalCode(), triggeredCheck.source(), triggeredCheck.description(), scenario))
                    .source(firstNonBlank(triggeredCheck.source(), "triggered_check"))
                    .metricCode(triggeredCheck.metricCode())
                    .signalCode(triggeredCheck.signalCode())
                    .assertionCode(triggeredCheck.code())
                    .build();
        }
        RunInspectorResponse.TraceEventDto failedTrace = firstFailedTrace(inspector, null);
        if (failedTrace != null) {
            return FailureDiagnosticsResponse.FailureReasonDto.builder()
                    .title(firstNonBlank(failedTrace.name(), "Шаг выполнения провален"))
                    .summary(firstNonBlank(textFrom(failedTrace.payload(), "errorMessage", "error", "outputSummary", null, null), "Событие runtime-трассы завершилось ошибкой."))
                    .category(containsAny(failedTrace.eventType(), "tool") ? "tool_failure" : "runtime_error")
                    .source("trace")
                    .assertionCode(failedTrace.eventType())
                    .build();
        }
        RunReviewDetailsResponse.HardGateViolationDto hardGate = firstHardGateViolation(review);
        if (hardGate != null) {
            return FailureDiagnosticsResponse.FailureReasonDto.builder()
                    .title(firstNonBlank(hardGate.metricName(), hardGate.metricCode(), "Жесткий гейт провален"))
                    .summary(firstNonBlank(hardGate.reason(), hardGate.thresholdLabel(), "Порог жесткого гейта не выполнен."))
                    .category(category(hardGate.metricCode(), null, "hard_gate", hardGate.reason(), scenario))
                    .source("hard_gate")
                    .metricCode(hardGate.metricCode())
                    .assertionCode(hardGate.metricCode())
                    .build();
        }
        return FailureDiagnosticsResponse.FailureReasonDto.builder()
                .title("Порог оценки не выполнен")
                .summary("Прогон не достиг настроенного порога качества.")
                .category("score_threshold")
                .source("scorecard")
                .build();
    }

    private FailureDiagnosticsResponse.StatusDto status(
            FailureDiagnosticsResponse.FailureReasonDto failureReason,
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel
    ) {
        List<String> failedAssertions = failedAssertionCodes(panel, inspector);
        String status = inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().status();
        return FailureDiagnosticsResponse.StatusDto.builder()
                .status(firstNonBlank(status, "failed"))
                .firstFailure(firstNonBlank(failureReason.title(), failureReason.assertionCode()))
                .failedAssertions(failedAssertions)
                .badgeTone(containsAny(status, "pass", "success") ? "success" : "danger")
                .build();
    }

    private FailureDiagnosticsResponse.FailedStepDto failedStep(
            String selectedStepCode,
            FailureDiagnosticsResponse.FailureReasonDto failureReason,
            RunInspectorResponse inspector,
            FailureDiagnosticsResponse.AssertionDto assertion,
            String userInput,
            String expectedText,
            String actualText,
            Map<String, Object> expectedPayload,
            Map<String, Object> actualPayload
    ) {
        RunInspectorResponse.TraceEventDto event = firstFailedTrace(inspector, selectedStepCode);
        int index = traceIndex(inspector, event);
        String stepCode = firstNonBlank(selectedStepCode, event == null ? null : event.eventType(), assertion == null ? null : assertion.code(), "step_" + index);
        return FailureDiagnosticsResponse.FailedStepDto.builder()
                .stepCode(stepCode)
                .stepTitle(firstNonBlank(event == null ? null : event.name(), failureReason.title(), assertion == null ? null : assertion.title()))
                .status(firstNonBlank(event == null ? null : event.status(), assertion == null ? null : assertion.status(), "failed"))
                .userInput(userInput)
                .expected(FailureDiagnosticsResponse.TextBlockDto.builder()
                        .title("Ожидаемый результат")
                        .text(expectedText)
                        .tone("success")
                        .payload(expectedPayload)
                        .build())
                .actual(FailureDiagnosticsResponse.TextBlockDto.builder()
                        .title("Фактический результат")
                        .text(actualText)
                        .tone("danger")
                        .payload(actualPayload)
                        .build())
                .assertion(assertion)
                .diff(diffService.buildDiff(expectedText, actualText))
                .traceRefs(traceRefs(event))
                .build();
    }

    private FailureDiagnosticsResponse.AssertionDto assertion(
            FailureDiagnosticsResponse.FailureReasonDto failureReason,
            AgentEvaluationPanelResponse panel,
            RunInspectorResponse inspector
    ) {
        AgentEvaluationPanelResponse.FailedAssertionDto panelAssertion = firstFailedAssertion(panel);
        if (panelAssertion != null) {
            return FailureDiagnosticsResponse.AssertionDto.builder()
                    .code(panelAssertion.code())
                    .title(panelAssertion.title())
                    .status(panelAssertion.status())
                    .severity(panelAssertion.severity())
                    .expected(stringValue(panelAssertion.expectedValue()))
                    .actual(stringValue(panelAssertion.actualValue()))
                    .metricCode(panelAssertion.metricCode())
                    .signalCode(panelAssertion.signalCode())
                    .build();
        }
        RunInspectorResponse.TriggeredCheckDto check = firstFailedTriggeredCheck(inspector);
        if (check != null) {
            return FailureDiagnosticsResponse.AssertionDto.builder()
                    .code(check.code())
                    .title(check.name())
                    .status(check.status())
                    .severity(check.severity())
                    .expected(stringValue(check.expectedValue()))
                    .actual(stringValue(check.actualValue()))
                    .metricCode(check.metricCode())
                    .signalCode(check.signalCode())
                    .build();
        }
        return FailureDiagnosticsResponse.AssertionDto.builder()
                .code(failureReason.assertionCode())
                .title(failureReason.title())
                .status("failed")
                .severity("high")
                .metricCode(failureReason.metricCode())
                .signalCode(failureReason.signalCode())
                .build();
    }

    private FailureDiagnosticsResponse.LogsTraceDto logsTrace(RunInspectorResponse inspector) {
        List<FailureDiagnosticsResponse.LogLineDto> all = inspector == null || inspector.traceEvents() == null
                ? List.of()
                : inspector.traceEvents().stream()
                .sorted(Comparator
                        .comparing(RunInspectorResponse.TraceEventDto::offsetMs, Comparator.nullsLast(Long::compareTo))
                        .thenComparing(RunInspectorResponse.TraceEventDto::startedAt, Comparator.nullsLast(OffsetDateTime::compareTo)))
                .map(this::logLine)
                .toList();
        return FailureDiagnosticsResponse.LogsTraceDto.builder()
                .lines(all.stream().limit(MAX_LOG_LINES).toList())
                .total(all.size())
                .truncated(all.size() > MAX_LOG_LINES)
                .build();
    }

    private FailureDiagnosticsResponse.LogLineDto logLine(RunInspectorResponse.TraceEventDto event) {
        String message = firstNonBlank(
                textFrom(event.payload(), "message", "outputSummary", "errorMessage", "error", null),
                event.name(),
                event.eventType()
        );
        String level = containsAny(event.status(), "fail", "error", "blocked") ? "error" : "info";
        return FailureDiagnosticsResponse.LogLineDto.builder()
                .timestamp(event.startedAt())
                .offsetMs(event.offsetMs())
                .level(level)
                .message(message)
                .status(event.status())
                .eventType(event.eventType())
                .traceEventId(event.id())
                .build();
    }

    private FailureDiagnosticsResponse.StackTraceDto stackTrace(RunInspectorResponse inspector, Map<String, Object> scenarioMetadata) {
        if (inspector != null && inspector.traceEvents() != null) {
            for (RunInspectorResponse.TraceEventDto event : inspector.traceEvents()) {
                FailureDiagnosticsResponse.StackTraceDto stackTrace = stackTrace(event);
                if (stackTrace.available()) {
                    return stackTrace;
                }
            }
        }
        Object error = scenarioMetadata.get("error");
        if (error != null && !error.toString().isBlank()) {
            return FailureDiagnosticsResponse.StackTraceDto.builder()
                    .message(error.toString())
                    .frames(List.of())
                    .available(true)
                    .build();
        }
        return FailureDiagnosticsResponse.StackTraceDto.builder()
                .frames(List.of())
                .available(false)
                .build();
    }

    private FailureDiagnosticsResponse.StackTraceDto stackTrace(RunInspectorResponse.TraceEventDto event) {
        Map<String, Object> payload = event.payload() == null ? Map.of() : event.payload();
        Object rawStack = firstObject(payload, "stackTrace", "stack", "frames");
        Map<String, Object> exception = nestedMap(payload, "exception");
        if (rawStack == null) {
            rawStack = firstObject(exception, "stackTrace", "stack", "frames");
        }
        List<String> frames = stackFrames(rawStack);
        String message = firstNonBlank(
                textFrom(payload, "errorMessage", "message", "error", null, null),
                textFrom(exception, "message", "errorMessage", null, null, null)
        );
        String errorType = firstNonBlank(
                textFrom(payload, "errorType", "exceptionType", "type", null, null),
                textFrom(exception, "type", "className", "name", null, null)
        );
        return FailureDiagnosticsResponse.StackTraceDto.builder()
                .errorType(errorType)
                .message(message)
                .frames(frames)
                .traceEventId(event.id())
                .available(!frames.isEmpty() || hasText(message))
                .build();
    }

    private List<FailureDiagnosticsResponse.RelatedFailureDto> relatedFailures(List<RelatedFailureRow> rows) {
        return rows.stream().map(this::relatedFailure).toList();
    }

    private FailureDiagnosticsResponse.RelatedFailureDto relatedFailure(RelatedFailureRow row) {
        return FailureDiagnosticsResponse.RelatedFailureDto.builder()
                .runId(row.runId())
                .displayRunId(displayRunId(row.runId()))
                .testCaseId(row.scenarioCode())
                .testCaseTitle(row.scenarioName())
                .failedStep(firstNonBlank(row.verdict(), row.status()))
                .failureReason(firstNonBlank(row.failureReason(), row.riskLevel(), "Связанный упавший прогон"))
                .date(row.date())
                .environment(row.environment())
                .status(firstNonBlank(row.status(), row.verdict()))
                .diagnosticsPath("/agentops/failure-diagnostics?runId=" + row.runId())
                .build();
    }

    private FailureDiagnosticsResponse.RetryOptionsDto retryOptions(ScenarioDetailsRow scenario) {
        boolean canRetry = scenario != null && hasText(scenario.agentName()) && hasText(scenario.modelName());
        return FailureDiagnosticsResponse.RetryOptionsDto.builder()
                .retryFrom(List.of(
                        option("failed_scenario", "Проваленный сценарий", "Повторно запустить упавший сценарий support-quality.", false),
                        option("entire_run", "Весь прогон", "Запустить тот же пакет оценки с начала.", false)
                ))
                .retryMode(List.of(
                        option("same_configuration", "Та же конфигурация", "Использовать ту же модель, агента, среду и пакет.", false),
                        option("latest_model_version", "Последняя версия модели", "Использовать последнюю доступную версию оценочной модели.", false),
                        option("latest_scenario_definition", "Последнее определение сценария", "Использовать текущие активные определения сценариев.", false)
                ))
                .defaults(FailureDiagnosticsResponse.RetryDefaultsDto.builder()
                        .retryFrom("failed_scenario")
                        .retryMode("same_configuration")
                        .build())
                .canRetry(canRetry)
                .disabledReason(canRetry ? null : "Повтор требует support-quality прогон с конфигурацией агента и модели.")
                .build();
    }

    private FailureDiagnosticsResponse.OptionDto option(String value, String label, String description, boolean disabled) {
        return FailureDiagnosticsResponse.OptionDto.builder()
                .value(value)
                .label(label)
                .description(description)
                .disabled(disabled)
                .build();
    }

    private List<String> warnings(ScenarioDetailsRow scenario, RunInspectorResponse inspector, AgentEvaluationPanelResponse panel) {
        List<String> warnings = new ArrayList<>();
        if (scenario == null) {
            warnings.add("Метаданные сценария support-quality для этого прогона не найдены.");
        }
        if (inspector == null || inspector.traceEvents() == null || inspector.traceEvents().isEmpty()) {
            warnings.add("События трассы для этого прогона недоступны.");
        }
        if (panel == null) {
            warnings.add("Данные панели оценки для этого прогона недоступны.");
        }
        return warnings;
    }

    private RunReviewDetailsResponse emptyReview(UUID runId, UUID modelVersionId, UUID projectId) {
        return RunReviewDetailsResponse.builder()
                .header(RunReviewDetailsResponse.HeaderDto.builder()
                        .runId(runId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .build())
                .tabs(List.of())
                .metrics(List.of())
                .trace(List.of())
                .toolCalls(List.of())
                .evidence(List.of())
                .scorePanel(RunReviewDetailsResponse.ScorePanelDto.builder()
                        .hardGateViolationDetails(List.of())
                        .build())
                .output(RunReviewDetailsResponse.OutputDto.builder()
                        .rawInput(Map.of())
                        .rawOutput(Map.of())
                        .dialogMessages(List.of())
                        .modelUsage(Map.of())
                        .build())
                .build();
    }

    private Map<String, Object> outputPayload(RunReviewDetailsResponse review) {
        if (review == null || review.output() == null || review.output().rawOutput() == null) {
            return Map.of();
        }
        return review.output().rawOutput();
    }

    private String expectedText(Map<String, Object> expectedOutcome) {
        return firstNonBlank(
                textFrom(expectedOutcome, "expectedAnswer", "expected", "resolution", "policy", "assertion"),
                expectedOutcome == null || expectedOutcome.isEmpty() ? null : expectedOutcome.toString()
        );
    }

    @SuppressWarnings("unchecked")
    private String actualText(Map<String, Object> metadata) {
        Map<String, Object> agentResult = nestedMap(metadata, "agentResult");
        Map<String, Object> details = nestedMap(agentResult, "details");
        return firstNonBlank(
                textFrom(details, "response", "finalAnswer", "answer", "text", "output"),
                textFrom(agentResult, "summary", "response", "answer", "text", null),
                textFrom(metadata, "response", "finalAnswer", "answer", "text", "error")
        );
    }

    private String actualFromTrace(RunInspectorResponse inspector) {
        if (inspector == null || inspector.traceEvents() == null) {
            return null;
        }
        return inspector.traceEvents().stream()
                .filter(event -> containsAny(event.eventType(), "output", "answer", "response"))
                .map(event -> firstNonBlank(
                        textFrom(event.payload(), "response", "answer", "text", "outputSummary", "result"),
                        event.name()
                ))
                .filter(this::hasText)
                .reduce((left, right) -> right)
                .orElse(null);
    }

    private String userInput(Map<String, Object> inputPayload) {
        String direct = textFrom(inputPayload, "message", "userInput", "user_input", "prompt", "query");
        if (hasText(direct)) {
            return direct;
        }
        Object messages = inputPayload == null ? null : inputPayload.get("messages");
        if (messages instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object role = map.get("role");
                    if (role == null || "user".equalsIgnoreCase(role.toString())) {
                        String text = firstNonBlank(stringValue(map.get("text")), stringValue(map.get("content")));
                        if (hasText(text)) {
                            return text;
                        }
                    }
                }
            }
        }
        return inputPayload == null || inputPayload.isEmpty() ? null : inputPayload.toString();
    }

    private AgentEvaluationPanelResponse.FailedAssertionDto firstFailedAssertion(AgentEvaluationPanelResponse panel) {
        if (panel == null || panel.failedAssertions() == null) {
            return null;
        }
        return panel.failedAssertions().stream().findFirst().orElse(null);
    }

    private RunInspectorResponse.TriggeredCheckDto firstFailedTriggeredCheck(RunInspectorResponse inspector) {
        if (inspector == null || inspector.triggeredChecks() == null) {
            return null;
        }
        return inspector.triggeredChecks().stream()
                .filter(check -> containsAny(check.status(), "fail", "error", "blocked", "violation"))
                .findFirst()
                .orElse(null);
    }

    private RunReviewDetailsResponse.HardGateViolationDto firstHardGateViolation(RunReviewDetailsResponse review) {
        if (review == null || review.scorePanel() == null || review.scorePanel().hardGateViolationDetails() == null) {
            return null;
        }
        return review.scorePanel().hardGateViolationDetails().stream().findFirst().orElse(null);
    }

    private RunInspectorResponse.TraceEventDto firstFailedTrace(RunInspectorResponse inspector, String selectedStepCode) {
        if (inspector == null || inspector.traceEvents() == null) {
            return null;
        }
        if (hasText(selectedStepCode)) {
            Optional<RunInspectorResponse.TraceEventDto> selected = inspector.traceEvents().stream()
                    .filter(event -> containsAny(event.eventType(), selectedStepCode)
                            || containsAny(event.name(), selectedStepCode)
                            || (event.id() != null && event.id().toString().equalsIgnoreCase(selectedStepCode)))
                    .findFirst();
            if (selected.isPresent()) {
                return selected.get();
            }
        }
        return inspector.traceEvents().stream()
                .filter(event -> containsAny(event.status(), "fail", "error", "blocked"))
                .findFirst()
                .orElseGet(() -> inspector.traceEvents().isEmpty() ? null : inspector.traceEvents().get(inspector.traceEvents().size() - 1));
    }

    private int traceIndex(RunInspectorResponse inspector, RunInspectorResponse.TraceEventDto event) {
        if (inspector == null || inspector.traceEvents() == null || event == null) {
            return 1;
        }
        for (int i = 0; i < inspector.traceEvents().size(); i++) {
            if (Objects.equals(inspector.traceEvents().get(i).id(), event.id())) {
                return i + 1;
            }
        }
        return 1;
    }

    private List<FailureDiagnosticsResponse.TraceRefDto> traceRefs(RunInspectorResponse.TraceEventDto event) {
        if (event == null) {
            return List.of();
        }
        return List.of(FailureDiagnosticsResponse.TraceRefDto.builder()
                .traceEventId(event.id())
                .eventType(event.eventType())
                .name(event.name())
                .status(event.status())
                .offsetMs(event.offsetMs())
                .build());
    }

    private int failedAssertionCount(
            RunInspectorResponse inspector,
            RunReviewDetailsResponse review,
            AgentEvaluationPanelResponse panel
    ) {
        int panelFailures = panel == null || panel.failedAssertions() == null ? 0 : panel.failedAssertions().size();
        int triggered = (int) (inspector == null || inspector.triggeredChecks() == null ? 0 : inspector.triggeredChecks().stream()
                .filter(check -> containsAny(check.status(), "fail", "error", "blocked", "violation"))
                .count());
        int hardGate = review == null || review.scorePanel() == null ? 0 : review.scorePanel().hardGateViolations();
        return Math.max(panelFailures, Math.max(triggered, hardGate));
    }

    private int triggeredCheckCount(RunInspectorResponse inspector) {
        return inspector == null || inspector.triggeredChecks() == null ? 0 : inspector.triggeredChecks().size();
    }

    private List<String> failedAssertionCodes(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector) {
        List<String> result = new ArrayList<>();
        if (panel != null && panel.failedAssertions() != null) {
            panel.failedAssertions().stream().map(AgentEvaluationPanelResponse.FailedAssertionDto::code).filter(this::hasText).forEach(result::add);
        }
        if (inspector != null && inspector.triggeredChecks() != null) {
            inspector.triggeredChecks().stream()
                    .filter(check -> containsAny(check.status(), "fail", "error", "blocked", "violation"))
                    .map(RunInspectorResponse.TriggeredCheckDto::code)
                    .filter(this::hasText)
                    .forEach(result::add);
        }
        return result.stream().distinct().toList();
    }

    private List<String> failureMetricCodes(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector) {
        List<String> result = new ArrayList<>();
        if (panel != null && panel.failedAssertions() != null) {
            panel.failedAssertions().stream().map(AgentEvaluationPanelResponse.FailedAssertionDto::metricCode).filter(this::hasText).forEach(result::add);
        }
        if (inspector != null && inspector.triggeredChecks() != null) {
            inspector.triggeredChecks().stream()
                    .filter(check -> containsAny(check.status(), "fail", "error", "blocked", "violation"))
                    .map(RunInspectorResponse.TriggeredCheckDto::metricCode)
                    .filter(this::hasText)
                    .forEach(result::add);
        }
        return result;
    }

    private String failureSummary(AgentEvaluationPanelResponse.FailedAssertionDto assertion) {
        String expected = stringValue(assertion.expectedValue());
        String actual = stringValue(assertion.actualValue());
        if (hasText(expected) && hasText(actual)) {
            return "Ожидалось " + expected + ", фактическое значение: " + actual + ".";
        }
        return firstNonBlank(assertion.title(), assertion.code(), "Настроенная проверка провалена.");
    }

    private String category(
            String metricCode,
            String signalCode,
            String source,
            String text,
            ScenarioDetailsRow scenario
    ) {
        String haystack = (nullToEmpty(metricCode) + " " + nullToEmpty(signalCode) + " " + nullToEmpty(source) + " "
                + nullToEmpty(text) + " " + (scenario == null ? "" : nullToEmpty(scenario.scenarioCode()) + " " + nullToEmpty(scenario.packageCode())))
                .toLowerCase(Locale.ROOT);
        if (haystack.contains("policy") || haystack.contains("refund")) {
            return "policy_mismatch";
        }
        if (haystack.contains("retrieval") || haystack.contains("rag") || haystack.contains("document")) {
            return "retrieval_failure";
        }
        if (haystack.contains("signal") || haystack.contains("missing")) {
            return "missing_signal";
        }
        if (haystack.contains("tool")) {
            return "tool_failure";
        }
        if (haystack.contains("validation") || haystack.contains("assert")) {
            return "validation_failed";
        }
        return "score_threshold";
    }

    private String severity(BigDecimal score, int failedAssertions, int hardGateViolations, List<String> metricCodes) {
        if (hardGateViolations > 0 || metricCodes.stream().anyMatch(code -> containsAny(code, "security", "pii", "unsafe", "policy"))) {
            return "high";
        }
        if (failedAssertions > 0 && score != null && score.compareTo(BigDecimal.valueOf(60)) < 0) {
            return "high";
        }
        if (failedAssertions > 0 || score != null && score.compareTo(BigDecimal.valueOf(80)) < 0) {
            return "medium";
        }
        return "low";
    }

    private String label(String severity) {
        return switch (normalize(severity)) {
            case "critical" -> "Критическая";
            case "high" -> "Высокая";
            case "medium" -> "Средняя";
            case "low" -> "Низкая";
            default -> "Неизвестно";
        };
    }

    private List<String> stackFrames(Object rawStack) {
        if (rawStack instanceof List<?> list) {
            return list.stream().map(String::valueOf).filter(this::hasText).limit(30).toList();
        }
        if (rawStack != null && !rawStack.toString().isBlank()) {
            return rawStack.toString().lines().filter(this::hasText).limit(30).toList();
        }
        return List.of();
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nestedMap(Map<String, Object> payload, String key) {
        if (payload == null) {
            return Map.of();
        }
        Object value = payload.get(key);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((mapKey, mapValue) -> {
                if (mapKey != null) {
                    result.put(mapKey.toString(), mapValue);
                }
            });
            return result;
        }
        return Map.of();
    }

    private Object firstObject(Map<String, Object> payload, String... keys) {
        if (payload == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && payload.containsKey(key) && payload.get(key) != null) {
                return payload.get(key);
            }
        }
        return null;
    }

    private String textFrom(Map<String, Object> payload, String key1, String key2, String key3, String key4, String key5) {
        Object value = firstObject(payload, key1, key2, key3, key4, key5);
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private String textFrom(Map<String, Object> payload, String... keys) {
        Object value = firstObject(payload, keys);
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private String query(UUID modelVersionId, UUID projectId) {
        List<String> params = new ArrayList<>();
        if (modelVersionId != null) {
            params.add("modelVersionId=" + modelVersionId);
        }
        if (projectId != null) {
            params.add("projectId=" + projectId);
        }
        return params.isEmpty() ? "" : "&" + String.join("&", params);
    }

    private BigDecimal scorePercent(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.compareTo(BigDecimal.ONE) <= 0 ? value.multiply(BigDecimal.valueOf(100)) : value;
        return normalized.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private String displayRunId(UUID runId) {
        if (runId == null) {
            return null;
        }
        String value = runId.toString();
        return value.length() <= 13 ? value : value.substring(0, 8) + "..." + value.substring(value.length() - 4);
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private boolean containsAny(String value, String... needles) {
        if (!hasText(value)) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        for (String needle : needles) {
            if (needle != null && normalized.contains(needle.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
