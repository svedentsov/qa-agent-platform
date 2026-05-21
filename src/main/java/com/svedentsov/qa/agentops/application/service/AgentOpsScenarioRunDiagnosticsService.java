package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRunDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRuntimeIntegrityAuditResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.model.AgentOpsRunTraceEventType;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderStepStatus;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsEvaluationRunStepRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioRunDiagnosticsService {

    private static final String RUNTIME_AUDIT_SQL = """
            SELECT *
            FROM agentops_evaluation_runs
            WHERE (:projectId IS NULL OR project_id = :projectId)
            ORDER BY started_at DESC
            LIMIT :limit
            """;

    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsRunTraceEventRepository traceEventRepository;
    private final AgentOpsEvaluationRunStepRepository stepRepository;
    private final AgentOpsEvaluationRunScenarioRepository scenarioRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    private final AgentOpsScenarioPipelineService pipelineService;
    private final AgentOpsScenarioPipelineMappingService mappingService;

    public Mono<ScenarioBuilderRunDiagnosticsResponse> diagnoseRun(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }

        Mono<Optional<AgentOpsEvaluationRun>> runMono = runRepository.findById(runId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<List<AgentOpsRunTraceEvent>> eventsMono = traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)
                .collectList();
        Mono<List<ScenarioBuilderPipelineStepResponse>> stepsMono = pipelineService.getRunSteps(runId);
        Mono<List<AgentOpsEvaluationRunScenario>> scenariosMono = scenarioRepository.findByRunId(runId)
                .collectList();
        Mono<Optional<AgentOpsScorecard>> scorecardMono = scorecardRepository.findLatestByRunId(runId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<List<AgentOpsEvidenceLink>> evidenceMono = evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(runId)
                .collectList();

        return Mono.zip(runMono, eventsMono, stepsMono, scenariosMono, scorecardMono, evidenceMono)
                .map(tuple -> buildDiagnostics(
                        runId,
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4(),
                        tuple.getT5(),
                        tuple.getT6()
                ));
    }

    public Mono<ScenarioBuilderRuntimeIntegrityAuditResponse> auditRuntimeIntegrity(UUID projectId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 20 : limit, 100));
        return runRepository.findForCoverage(projectId, null, null, null, safeLimit)
                .map(AgentOpsEvaluationRun::getId)
                .filter(Objects::nonNull)
                .concatMap(this::diagnoseRun)
                .collectList()
                .map(diagnostics -> buildAudit(projectId, safeLimit, diagnostics));
    }

    public Mono<ScenarioBuilderRunDiagnosticsResponse> rebuildPipeline(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }
        Mono<AgentOpsEvaluationRun> runMono = runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Запуск не найден: " + runId)));
        Mono<List<AgentOpsRunTraceEvent>> eventsMono = traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)
                .collectList();
        return Mono.zip(runMono, eventsMono)
                .flatMap(tuple -> {
                    AgentOpsEvaluationRun run = tuple.getT1();
                    List<AgentOpsRunTraceEvent> events = tuple.getT2();
                    boolean compareWithBaseline = compareWithBaseline(List.of(), events);
                    boolean success = !"failed".equalsIgnoreCase(run.getStatus())
                            && events.stream().noneMatch(this::failedEvent);
                    return pipelineService.saveCompletedSteps(runId, compareWithBaseline, success)
                            .then(diagnoseRun(runId));
                });
    }

    private ScenarioBuilderRunDiagnosticsResponse buildDiagnostics(
            UUID runId,
            Optional<AgentOpsEvaluationRun> run,
            List<AgentOpsRunTraceEvent> events,
            List<ScenarioBuilderPipelineStepResponse> actualSteps,
            List<AgentOpsEvaluationRunScenario> scenarios,
            Optional<AgentOpsScorecard> scorecard,
            List<AgentOpsEvidenceLink> evidenceLinks
    ) {
        boolean compareWithBaseline = compareWithBaseline(actualSteps, events);
        List<ScenarioBuilderPipelineStepResponse> expectedSteps = pipelineService.defaultPipeline(
                runId,
                compareWithBaseline,
                ScenarioBuilderStepStatus.PENDING
        );
        Set<String> actualEventTypes = actualEventTypes(events);
        List<String> requiredEventTypes = mappingService.requiredEventCodes(compareWithBaseline);
        List<String> missingRequiredEvents = requiredEventTypes.stream()
                .filter(type -> !actualEventTypes.contains(type))
                .toList();
        int knownEventCount = (int) events.stream()
                .filter(event -> AgentOpsRunTraceEventType.isKnown(event.getEventType()))
                .count();
        int unknownEventCount = Math.max(0, events.size() - knownEventCount);

        List<ScenarioBuilderRunDiagnosticsResponse.DiagnosticIssueDto> issues = new ArrayList<>();
        if (run.isEmpty()) {
            issues.add(issue(
                    runId,
                    "RUN_NOT_FOUND",
                    "HIGH",
                    "Запуск не найден в agentops_evaluation_runs.",
                    "Проверьте сохранение записи запуска перед записью trace events.",
                    runId.toString()
            ));
        }
        if (events.isEmpty()) {
            issues.add(issue(
                    runId,
                    "TRACE_EVENTS_MISSING",
                    "HIGH",
                    "Для запуска нет runtime-событий.",
                    "Проверьте эмиттер RunTraceEventService и включение traceCheckConfig.",
                    "agentops_run_trace_events"
            ));
        }
        for (String missing : missingRequiredEvents) {
            issues.add(issue(
                    runId,
                    "REQUIRED_EVENT_MISSING",
                    "HIGH",
                    "Нет обязательного runtime-события: " + missing + ".",
                    "Добавьте эмиссию события в соответствующий этап исполнения агента.",
                    missing
            ));
        }
        unknownEventIssues(runId, events, issues);
        if (actualSteps.isEmpty()) {
            issues.add(issue(
                    runId,
                    "PIPELINE_STEPS_MISSING",
                    "HIGH",
                    "Для запуска нет сохраненных runtime-шагов pipeline.",
                    "Перезапустите построение шагов из trace events или проверьте agentops_evaluation_run_steps.",
                    "agentops_evaluation_run_steps"
            ));
        }
        if (scenarios.isEmpty()) {
            issues.add(issue(
                    runId,
                    "RUN_SCENARIO_MISSING",
                    "HIGH",
                    "Для запуска нет сохраненного run_scenario.",
                    "Проверьте запись agentops_evaluation_run_scenarios в SupportQualityService.",
                    "agentops_evaluation_run_scenarios"
            ));
        }
        if (scorecard.isEmpty()) {
            issues.add(issue(
                    runId,
                    "SCORECARD_MISSING",
                    "HIGH",
                    "Для запуска нет сохраненного scorecard.",
                    "Проверьте расчет и сохранение agentops_scorecards.",
                    "agentops_scorecards"
            ));
        }
        if (evidenceLinks.isEmpty()) {
            issues.add(issue(
                    runId,
                    "EVIDENCE_LINKS_MISSING",
                    "MEDIUM",
                    "Для запуска нет evidence-связей.",
                    "Проверьте построение AgentOps Evidence Trace после расчета метрик.",
                    "agentops_evidence_links"
            ));
        }

        int totalRequirements = requiredEventTypes.size() + 3;
        int missingStructuralRequirements = (actualSteps.isEmpty() ? 1 : 0)
                + (scenarios.isEmpty() ? 1 : 0)
                + (scorecard.isEmpty() ? 1 : 0);
        int missingRequirements = missingRequiredEvents.size() + missingStructuralRequirements;
        int completedRequirements = Math.max(0, totalRequirements - missingRequirements);
        String gateStatus = gateStatus(missingRequirements, unknownEventCount, evidenceLinks);
        ScenarioBuilderRunDiagnosticsResponse.QualityGateDto qualityGate = ScenarioBuilderRunDiagnosticsResponse.QualityGateDto.builder()
                .status(gateStatus)
                .completedRequirements(completedRequirements)
                .totalRequirements(totalRequirements)
                .missingRequirements(missingRequirements)
                .missingEventTypes(missingRequiredEvents)
                .message(gateMessage(gateStatus, missingRequirements, unknownEventCount, evidenceLinks))
                .build();

        ScenarioBuilderRunDiagnosticsResponse.RuntimeCompletenessDto completeness = ScenarioBuilderRunDiagnosticsResponse.RuntimeCompletenessDto.builder()
                .traceEventCount(events.size())
                .knownEventCount(knownEventCount)
                .unknownEventCount(unknownEventCount)
                .persistedStepCount(actualSteps.size())
                .failedStepCount(countSteps(actualSteps, ScenarioBuilderStepStatus.FAILED))
                .skippedStepCount(countSteps(actualSteps, ScenarioBuilderStepStatus.SKIPPED))
                .runScenarioCount(scenarios.size())
                .evidenceLinkCount(evidenceLinks.size())
                .traceCompletenessPercent(percent(completedRequirements, totalRequirements))
                .evidenceCoveragePercent(evidenceLinks.isEmpty() ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : BigDecimal.valueOf(100).setScale(2, RoundingMode.HALF_UP))
                .build();

        return ScenarioBuilderRunDiagnosticsResponse.builder()
                .runId(runId)
                .qualityGate(qualityGate)
                .completeness(completeness)
                .issues(List.copyOf(issues))
                .expectedSteps(expectedSteps)
                .actualSteps(actualSteps)
                .events(events.stream().map(this::eventDto).toList())
                .build();
    }

    private ScenarioBuilderRuntimeIntegrityAuditResponse buildAudit(
            UUID projectId,
            int safeLimit,
            List<ScenarioBuilderRunDiagnosticsResponse> diagnostics
    ) {
        int passed = countGate(diagnostics, "PASSED");
        int warning = countGate(diagnostics, "WARNING");
        int failed = countGate(diagnostics, "FAILED");
        BigDecimal averageCompleteness = diagnostics.isEmpty()
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : diagnostics.stream()
                .map(ScenarioBuilderRunDiagnosticsResponse::completeness)
                .map(ScenarioBuilderRunDiagnosticsResponse.RuntimeCompletenessDto::traceCompletenessPercent)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(diagnostics.size()), 2, RoundingMode.HALF_UP);
        return ScenarioBuilderRuntimeIntegrityAuditResponse.builder()
                .projectId(projectId)
                .requestedLimit(safeLimit)
                .runCount(diagnostics.size())
                .passedCount(passed)
                .warningCount(warning)
                .failedCount(failed)
                .averageTraceCompletenessPercent(averageCompleteness)
                .diagnosticSql(RUNTIME_AUDIT_SQL.strip())
                .runs(diagnostics)
                .build();
    }

    private boolean compareWithBaseline(
            List<ScenarioBuilderPipelineStepResponse> actualSteps,
            List<AgentOpsRunTraceEvent> events
    ) {
        boolean hasBaselineEvent = events.stream()
                .map(AgentOpsRunTraceEvent::getEventType)
                .map(AgentOpsRunTraceEventType::canonicalCode)
                .anyMatch(AgentOpsRunTraceEventType.BASELINE_COMPARISON.code()::equals);
        if (hasBaselineEvent) {
            return true;
        }
        return actualSteps.stream()
                .filter(step -> "baseline_comparison".equals(step.stepKey()))
                .anyMatch(step -> !ScenarioBuilderStepStatus.SKIPPED.name().equalsIgnoreCase(step.status()));
    }

    private Set<String> actualEventTypes(List<AgentOpsRunTraceEvent> events) {
        Set<String> result = new LinkedHashSet<>();
        for (AgentOpsRunTraceEvent event : events) {
            String code = AgentOpsRunTraceEventType.canonicalCode(event.getEventType());
            if (hasText(code)) {
                result.add(code);
            }
        }
        return result;
    }

    private void unknownEventIssues(
            UUID runId,
            List<AgentOpsRunTraceEvent> events,
            List<ScenarioBuilderRunDiagnosticsResponse.DiagnosticIssueDto> issues
    ) {
        events.stream()
                .filter(event -> !AgentOpsRunTraceEventType.isKnown(event.getEventType()))
                .map(AgentOpsRunTraceEvent::getEventType)
                .filter(this::hasText)
                .distinct()
                .forEach(type -> issues.add(issue(
                        runId,
                        "UNKNOWN_EVENT_TYPE",
                        "MEDIUM",
                        "Найдено событие вне runtime-контракта: " + type + ".",
                        "Добавьте тип в AgentOpsRunTraceEventType или исправьте эмиттер события.",
                        type
                )));
    }

    private String gateStatus(
            int missingRequirements,
            int unknownEventCount,
            List<AgentOpsEvidenceLink> evidenceLinks
    ) {
        if (missingRequirements > 0) {
            return "FAILED";
        }
        if (unknownEventCount > 0 || evidenceLinks.isEmpty()) {
            return "WARNING";
        }
        return "PASSED";
    }

    private String gateMessage(
            String gateStatus,
            int missingRequirements,
            int unknownEventCount,
            List<AgentOpsEvidenceLink> evidenceLinks
    ) {
        if ("FAILED".equals(gateStatus)) {
            return "Запуск неполный: не выполнено требований полноты runtime-данных: " + missingRequirements + ".";
        }
        if (unknownEventCount > 0) {
            return "Запуск выполнен, но есть события вне runtime-контракта: " + unknownEventCount + ".";
        }
        if (evidenceLinks.isEmpty()) {
            return "Запуск выполнен, но evidence-связи еще не построены.";
        }
        return "Запуск содержит обязательные runtime-данные и evidence-связи.";
    }

    private int countSteps(List<ScenarioBuilderPipelineStepResponse> steps, ScenarioBuilderStepStatus status) {
        return (int) steps.stream()
                .filter(step -> status.name().equalsIgnoreCase(step.status()))
                .count();
    }

    private int countGate(List<ScenarioBuilderRunDiagnosticsResponse> diagnostics, String status) {
        return (int) diagnostics.stream()
                .map(ScenarioBuilderRunDiagnosticsResponse::qualityGate)
                .filter(Objects::nonNull)
                .filter(gate -> status.equals(gate.status()))
                .count();
    }

    private BigDecimal percent(int numerator, int denominator) {
        if (denominator <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private ScenarioBuilderRunDiagnosticsResponse.DiagnosticIssueDto issue(
            UUID runId,
            String code,
            String severity,
            String message,
            String action,
            String relatedObject
    ) {
        IssueMetadata metadata = issueMetadata(runId, code, severity);
        return ScenarioBuilderRunDiagnosticsResponse.DiagnosticIssueDto.builder()
                .code(code)
                .severity(severity)
                .priority(metadata.priority())
                .owner(metadata.owner())
                .message(message)
                .action(action)
                .relatedObject(relatedObject)
                .actionCode(metadata.actionCode())
                .actionUrl(metadata.actionUrl())
                .build();
    }

    private IssueMetadata issueMetadata(UUID runId, String code, String severity) {
        String priority = switch (severity == null ? "" : severity.toUpperCase(Locale.ROOT)) {
            case "HIGH" -> "P1";
            case "MEDIUM" -> "P2";
            default -> "P3";
        };
        String run = runId == null ? "" : runId.toString();
        return switch (code) {
            case "RUN_NOT_FOUND" -> new IssueMetadata("platform", priority, "OPEN_SUPPORT_QUALITY", "/agentops/support-quality");
            case "TRACE_EVENTS_MISSING" -> new IssueMetadata("runtime", priority, "OPEN_INSPECTOR", "/agentops/run-inspector?runId=" + run);
            case "REQUIRED_EVENT_MISSING" -> new IssueMetadata("runtime", priority, "OPEN_INSPECTOR", "/agentops/run-inspector?runId=" + run);
            case "PIPELINE_STEPS_MISSING" -> new IssueMetadata(
                    "scenario-builder",
                    priority,
                    "REBUILD_PIPELINE",
                    "/api/v1/agentops/scenario-builder/runs/" + run + "/steps/rebuild"
            );
            case "RUN_SCENARIO_MISSING" -> new IssueMetadata("support-quality", priority, "OPEN_SUPPORT_QUALITY", "/agentops/support-quality");
            case "SCORECARD_MISSING" -> new IssueMetadata("scoring", priority, "OPEN_INSPECTOR", "/agentops/run-inspector?runId=" + run);
            case "EVIDENCE_LINKS_MISSING" -> new IssueMetadata("evidence", priority, "OPEN_EVIDENCE_TRACE", "/agentops/evidence-trace?runId=" + run);
            case "UNKNOWN_EVENT_TYPE" -> new IssueMetadata("runtime-contract", priority, "OPEN_INSPECTOR", "/agentops/run-inspector?runId=" + run);
            default -> new IssueMetadata("agentops", priority, null, null);
        };
    }

    private ScenarioBuilderRunDiagnosticsResponse.RuntimeEventDto eventDto(AgentOpsRunTraceEvent event) {
        return ScenarioBuilderRunDiagnosticsResponse.RuntimeEventDto.builder()
                .eventType(event.getEventType())
                .canonicalEventType(AgentOpsRunTraceEventType.canonicalCode(event.getEventType()))
                .name(event.getName())
                .status(event.getStatus())
                .startedAt(event.getStartedAt())
                .offsetMs(event.getOffsetMs())
                .durationMs(event.getDurationMs())
                .build();
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private boolean failedEvent(AgentOpsRunTraceEvent event) {
        if (event == null) {
            return false;
        }
        String type = normalize(event.getEventType());
        String status = normalize(event.getStatus());
        return AgentOpsRunTraceEventType.ERROR.code().equals(type)
                || "failed".equals(status)
                || "fail".equals(status)
                || "error".equals(status)
                || "timeout".equals(status)
                || "cancelled".equals(status)
                || "canceled".equals(status);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private record IssueMetadata(
            String owner,
            String priority,
            String actionCode,
            String actionUrl
    ) {
    }
}
