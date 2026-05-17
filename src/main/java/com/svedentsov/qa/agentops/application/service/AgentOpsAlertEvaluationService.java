package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertDryRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAlertDryRunResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertRuleMetadata;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationChain;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertRuleMetadataRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationChainRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentOpsAlertEvaluationService {

    private static final String SOURCE_METRIC_RULE = "metric_rule";
    private static final String SOURCE_GROUP_RULE = "group_rule";
    private static final String ENGINE_ACTOR = "agentops-alert-engine";
    private static final List<String> CANONICAL_CONTEXT_KEYS = List.of("environment", "scenarioPackageCode", "domainCode");
    private static final Set<String> CONTEXT_DIAGNOSTIC_KEYS = Set.of("contextSources", "missingContextKeys", "contextComplete");
    private static final Map<String, List<String>> CONTEXT_ALIASES = Map.of(
            "environment", List.of("environment", "env", "stage", "profile", "runtimeEnvironment", "runtime_environment"),
            "scenarioPackageCode", List.of("scenarioPackageCode", "scenario_package_code", "scenarioPackage", "scenario_package",
                    "packageCode", "package_code", "scenarioProfile", "scenario_profile", "evaluationProfile", "evaluation_profile"),
            "domainCode", List.of("domainCode", "domain_code", "domain", "businessDomain", "business_domain",
                    "metricDomain", "metric_domain", "evaluationDomain", "evaluation_domain")
    );

    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };
    private static final TypeReference<List<ScoringSimulationResponse.HardGateResultDto>> HARD_GATE_LIST =
            new TypeReference<>() {
            };
    private static final TypeReference<Map<String, BigDecimal>> GROUP_SCORE_MAP =
            new TypeReference<>() {
            };

    private final EvaluationModelQueryService evaluationModelQueryService;
    private final AgentOpsAlertRuleMetadataRepository metadataRepository;
    private final AgentOpsEscalationChainRepository chainRepository;
    private final AgentAlertRepository alertRepository;
    private final AgentOpsAlertEventActionRepository actionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsAlertNotificationService notificationService;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAuditService auditService;

    public Mono<Integer> evaluateAndPersist(ScorecardResponse scorecard) {
        if (scorecard == null || scorecard.id() == null || scorecard.modelVersionId() == null) {
            return Mono.just(0);
        }
        return enrichScorecard(scorecard)
                .flatMap(enriched -> buildCandidates(enriched)
                        .flatMap(candidates -> Flux.fromIterable(candidates)
                                .concatMap(this::upsertAlert)
                                .collectList()
                                .flatMap(saved -> autoCloseRecovered(enriched, candidates).thenReturn(saved.size()))));
    }

    public Mono<AgentOpsAlertDryRunResponse> dryRun(AgentOpsAlertDryRunRequest request) {
        if (request == null || request.scorecardId() == null) {
            return Mono.error(new IllegalArgumentException("scorecardId обязателен для dry-run алертов"));
        }
        return scorecardRepository.findById(request.scorecardId())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scorecard не найден: " + request.scorecardId())))
                .map(this::mapScorecard)
                .flatMap(this::enrichScorecard)
                .flatMap(scorecard -> buildCandidates(scorecard)
                        .map(candidates -> AgentOpsAlertDryRunResponse.builder()
                                .projectId(scorecard.projectId())
                                .modelVersionId(scorecard.modelVersionId())
                                .scorecardId(scorecard.id())
                                .runId(scorecard.runId())
                                .agentName(scorecard.agentName())
                                .candidateCount(candidates.size())
                                .candidates(candidates.stream().map(AlertCandidate::toDto).toList())
                                .build()));
    }

    private Mono<List<AlertCandidate>> buildCandidates(ScorecardResponse scorecard) {
        Mono<List<EvaluationModelRuleResponse>> metricRulesMono = evaluationModelQueryService
                .getRules(scorecard.modelVersionId())
                .collectList();
        Mono<List<EvaluationModelGroupRuleResponse>> groupRulesMono = evaluationModelQueryService
                .getGroupRules(scorecard.modelVersionId())
                .collectList();
        Mono<List<AgentOpsAlertRuleMetadata>> metadataMono = metadataRepository.findForWorkspace(scorecard.projectId()).collectList();
        Mono<List<AgentOpsEscalationChain>> chainsMono = chainRepository
                .findActiveForScope(scorecard.projectId(), scorecard.modelVersionId())
                .collectList();

        return Mono.zip(metricRulesMono, groupRulesMono, metadataMono, chainsMono)
                .map(tuple -> buildCandidates(
                        scorecard,
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4()
                ));
    }

    private List<AlertCandidate> buildCandidates(
            ScorecardResponse scorecard,
            List<EvaluationModelRuleResponse> metricRules,
            List<EvaluationModelGroupRuleResponse> groupRules,
            List<AgentOpsAlertRuleMetadata> metadata,
            List<AgentOpsEscalationChain> chains
    ) {
        Map<UUID, EvaluationModelRuleResponse> metricRulesByMetricId = metricRules.stream()
                .filter(rule -> rule.metricId() != null)
                .collect(Collectors.toMap(EvaluationModelRuleResponse::metricId, Function.identity(), (left, right) -> left));
        Map<String, EvaluationModelRuleResponse> metricRulesByCode = metricRules.stream()
                .filter(rule -> rule.metricCode() != null)
                .collect(Collectors.toMap(rule -> normalize(rule.metricCode()), Function.identity(), (left, right) -> left));
        Map<String, EvaluationModelGroupRuleResponse> groupRulesByCode = groupRules.stream()
                .filter(rule -> rule.groupCode() != null)
                .collect(Collectors.toMap(rule -> normalize(rule.groupCode()), Function.identity(), (left, right) -> left));
        Map<String, AgentOpsAlertRuleMetadata> metadataBySource = metadataBySource(metadata);
        UUID defaultChainId = defaultChainId(chains);
        List<AlertCandidate> candidates = new ArrayList<>();
        Set<String> emittedKeys = new LinkedHashSet<>();

        for (ScoringSimulationResponse.MetricScoreDto score : scorecard.metricScores() == null
                ? List.<ScoringSimulationResponse.MetricScoreDto>of()
                : scorecard.metricScores()) {
            if (!isMetricTriggered(score)) {
                continue;
            }
            EvaluationModelRuleResponse rule = firstNonNull(
                    score.metricId() == null ? null : metricRulesByMetricId.get(score.metricId()),
                    metricRulesByCode.get(normalize(score.metricCode()))
            );
            AgentOpsAlertRuleMetadata meta = metadataFor(metadataBySource, SOURCE_METRIC_RULE,
                    rule == null ? null : rule.id(),
                    score.metricCode());
            if (isDisabled(meta, rule == null || rule.included())) {
                continue;
            }
            AlertCandidate candidate = metricCandidate(scorecard, score, rule, meta, defaultChainId);
            if (emittedKeys.add(candidate.dedupeKey())) {
                candidates.add(candidate);
            }
        }

        for (ScoringSimulationResponse.HardGateResultDto gate : scorecard.hardGateResults() == null
                ? List.<ScoringSimulationResponse.HardGateResultDto>of()
                : scorecard.hardGateResults()) {
            if (gate.passed()) {
                continue;
            }
            if (gate.metricCode() != null && emittedKeys.stream().anyMatch(key -> key.contains(":" + normalize(gate.metricCode()) + ":"))) {
                continue;
            }
            AlertCandidate candidate = hardGateCandidate(
                    scorecard,
                    gate,
                    groupRulesByCode.get(normalize(gate.groupCode())),
                    metadataBySource,
                    defaultChainId
            );
            if (candidate != null && emittedKeys.add(candidate.dedupeKey())) {
                candidates.add(candidate);
            }
        }

        return candidates.stream()
                .sorted(Comparator.comparing(AlertCandidate::severityRank).thenComparing(AlertCandidate::title))
                .toList();
    }

    private AlertCandidate metricCandidate(
            ScorecardResponse scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            EvaluationModelRuleResponse rule,
            AgentOpsAlertRuleMetadata meta,
            UUID defaultChainId
    ) {
        boolean failed = isFailure(score.status());
        String severity = normalizeSeverity(firstNonBlank(meta == null ? null : meta.getSeverity(),
                failed ? "critical" : rule == null ? "warning" : rule.severity()), failed ? "critical" : "warning");
        BigDecimal threshold = failed
                ? firstNonNull(rule == null ? null : rule.failThreshold(), rule == null ? null : rule.warnThreshold())
                : firstNonNull(rule == null ? null : rule.warnThreshold(), rule == null ? null : rule.failThreshold());
        UUID sourceRuleId = rule == null ? null : rule.id();
        String sourceCode = firstNonBlank(meta == null ? null : meta.getSourceCode(), score.metricCode());
        String title = firstNonBlank(meta == null ? null : meta.getDisplayName(), score.metricName(), score.metricCode(), "Сработало правило метрики");
        String condition = firstNonBlank(meta == null ? null : meta.getConditionLabel(), statusCondition(score, threshold));
        Map<String, Object> details = baseDetails(scorecard);
        details.put("condition", condition);
        details.put("metricStatus", score.status());
        details.put("metricReason", score.reason());
        details.put("normalizedScore", score.normalizedScore());
        details.put("contribution", score.contribution());

        return AlertCandidate.builder()
                .dedupeKey(dedupeKey(scorecard, SOURCE_METRIC_RULE, sourceRuleId, sourceCode))
                .alertType("evaluation_metric_rule")
                .severity(severity)
                .projectId(scorecard.projectId())
                .modelVersionId(scorecard.modelVersionId())
                .scorecardId(scorecard.id())
                .runId(scorecard.runId())
                .sourceType(SOURCE_METRIC_RULE)
                .sourceRuleId(sourceRuleId)
                .sourceCode(sourceCode)
                .agentName(scorecard.agentName())
                .title(title)
                .message(title + ": " + condition)
                .metricName(score.metricCode())
                .metricValue(toDouble(score.rawValue()))
                .thresholdValue(toDouble(threshold))
                .routingTarget(firstNonBlank(meta == null ? null : meta.getRoutingTarget(), rule == null ? null : rule.escalationTarget()))
                .ownerTeam(firstNonBlank(meta == null ? null : meta.getOwnerTeam(), rule == null ? null : rule.escalationTarget()))
                .confirmationRequired(meta != null && meta.isConfirmationRequired())
                .escalationDelayMinutes(delayMinutes(meta, rule == null ? null : rule.escalationSlaMinutes()))
                .escalationChainId(firstNonNull(meta == null ? null : meta.getEscalationChainId(), defaultChainId))
                .notificationChannels(channels(meta, rule == null ? null : rule.escalationTarget()))
                .actionCodes(actions(meta, rule == null ? null : rule.hardGateAction()))
                .details(details)
                .build();
    }

    private AlertCandidate hardGateCandidate(
            ScorecardResponse scorecard,
            ScoringSimulationResponse.HardGateResultDto gate,
            EvaluationModelGroupRuleResponse groupRule,
            Map<String, AgentOpsAlertRuleMetadata> metadataBySource,
            UUID defaultChainId
    ) {
        String sourceType = gate.metricCode() == null ? SOURCE_GROUP_RULE : SOURCE_METRIC_RULE;
        UUID sourceRuleId = null;
        String route = null;
        Integer delay = null;
        String hardGateAction = gate.hardGateAction();
        AgentOpsAlertRuleMetadata meta;
        if (SOURCE_GROUP_RULE.equals(sourceType)) {
            sourceRuleId = groupRule == null ? null : groupRule.id();
            route = groupRule == null ? null : groupRule.escalationTarget();
            delay = groupRule == null ? null : groupRule.escalationSlaMinutes();
            meta = metadataFor(metadataBySource, sourceType, sourceRuleId, gate.groupCode());
            if (isDisabled(meta, groupRule == null || groupRule.included())) {
                return null;
            }
        } else {
            meta = metadataFor(metadataBySource, sourceType, null, gate.metricCode());
            if (isDisabled(meta, true)) {
                return null;
            }
        }
        String sourceCode = firstNonBlank(meta == null ? null : meta.getSourceCode(), gate.metricCode(), gate.groupCode(), "hard_gate");
        String title = firstNonBlank(meta == null ? null : meta.getDisplayName(), gate.metricName(), gate.groupName(), "Жесткая проверка не пройдена");
        String condition = firstNonBlank(meta == null ? null : meta.getConditionLabel(), gate.reason(), "Порог жесткой проверки не пройден");
        Map<String, Object> details = baseDetails(scorecard);
        details.put("gateMode", gate.gateMode());
        details.put("gateStatus", gate.status());
        details.put("hardGateAction", gate.hardGateAction());
        details.put("thresholdLabel", gate.thresholdLabel());

        return AlertCandidate.builder()
                .dedupeKey(dedupeKey(scorecard, sourceType, sourceRuleId, sourceCode))
                .alertType("evaluation_hard_gate")
                .severity(normalizeSeverity(meta == null ? null : meta.getSeverity(), "critical"))
                .projectId(scorecard.projectId())
                .modelVersionId(scorecard.modelVersionId())
                .scorecardId(scorecard.id())
                .runId(scorecard.runId())
                .sourceType(sourceType)
                .sourceRuleId(sourceRuleId)
                .sourceCode(sourceCode)
                .agentName(scorecard.agentName())
                .title(title)
                .message(title + ": " + condition)
                .metricName(firstNonBlank(gate.metricCode(), gate.groupCode()))
                .metricValue(toDouble(firstNonNull(gate.actualValue(), gate.rawValue())))
                .thresholdValue(toDouble(gate.failThreshold()))
                .routingTarget(firstNonBlank(meta == null ? null : meta.getRoutingTarget(), route))
                .ownerTeam(firstNonBlank(meta == null ? null : meta.getOwnerTeam(), route))
                .confirmationRequired(true)
                .escalationDelayMinutes(delayMinutes(meta, delay))
                .escalationChainId(firstNonNull(meta == null ? null : meta.getEscalationChainId(), defaultChainId))
                .notificationChannels(channels(meta, route))
                .actionCodes(actions(meta, hardGateAction))
                .details(details)
                .build();
    }

    private Mono<AgentAlert> upsertAlert(AlertCandidate candidate) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return alertRepository.findOpenByDedupeKey(candidate.dedupeKey())
                .flatMap(existing -> updateExistingAlert(existing, candidate, now))
                .switchIfEmpty(Mono.defer(() -> createAlert(candidate, now)));
    }

    private Mono<AgentAlert> createAlert(AlertCandidate candidate, OffsetDateTime now) {
        AgentAlert alert = AgentAlert.builder()
                .alertType(candidate.alertType())
                .severity(candidate.severity())
                .projectId(candidate.projectId())
                .modelVersionId(candidate.modelVersionId())
                .scorecardId(candidate.scorecardId())
                .runId(candidate.runId())
                .sourceType(candidate.sourceType())
                .sourceRuleId(candidate.sourceRuleId())
                .sourceCode(candidate.sourceCode())
                .agentId(candidate.agentName())
                .agentName(candidate.agentName())
                .title(candidate.title())
                .message(candidate.message())
                .details(jsonService.toJson(initialObservationDetails(candidate, now)))
                .metricName(candidate.metricName())
                .metricValue(candidate.metricValue())
                .thresholdValue(candidate.thresholdValue())
                .routingTarget(candidate.routingTarget())
                .ownerTeam(candidate.ownerTeam())
                .escalationChainId(candidate.escalationChainId())
                .escalationStepNumber(0)
                .nextEscalationAt(nextEscalationAt(candidate, now))
                .escalationCompleted(candidate.escalationChainId() == null)
                .dedupeKey(candidate.dedupeKey())
                .notificationChannels(jsonService.toJson(candidate.notificationTargets()))
                .actionCodes(jsonService.toJson(candidate.actionCodes()))
                .status("ACTIVE")
                .triggeredAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return alertRepository.save(alert)
                .flatMap(saved -> recordAction(saved, "created", "completed", ENGINE_ACTOR, "Создано rule engine", candidate.details())
                        .then(notificationService.notifyInitial(saved))
                        .then(auditService.record(saved.getProjectId(), "agent_alert", saved.getId(), "created", ENGINE_ACTOR,
                                Map.of("dedupeKey", saved.getDedupeKey(), "sourceCode", String.valueOf(saved.getSourceCode()))))
                        .thenReturn(saved));
    }

    private Mono<AgentAlert> updateExistingAlert(AgentAlert alert, AlertCandidate candidate, OffsetDateTime now) {
        alert.setSeverity(candidate.severity());
        alert.setScorecardId(candidate.scorecardId());
        alert.setRunId(candidate.runId());
        alert.setTitle(candidate.title());
        alert.setMessage(candidate.message());
        alert.setDetails(jsonService.toJson(mergeObservationDetails(alert, candidate, now)));
        alert.setMetricName(candidate.metricName());
        alert.setMetricValue(candidate.metricValue());
        alert.setThresholdValue(candidate.thresholdValue());
        alert.setRoutingTarget(candidate.routingTarget());
        alert.setOwnerTeam(candidate.ownerTeam());
        alert.setNotificationChannels(jsonService.toJson(candidate.notificationTargets()));
        alert.setActionCodes(jsonService.toJson(candidate.actionCodes()));
        alert.setUpdatedAt(now);
        if ("ACTIVE".equalsIgnoreCase(alert.getStatus()) && alert.getNextEscalationAt() == null && candidate.escalationChainId() != null) {
            alert.setNextEscalationAt(nextEscalationAt(candidate, now));
            alert.setEscalationCompleted(false);
        }
        return alertRepository.save(alert)
                .flatMap(saved -> recordAction(saved, "observed_again", "completed", ENGINE_ACTOR, "Условие алерта повторно наблюдается", candidate.details())
                        .thenReturn(saved));
    }

    private Mono<AgentOpsAlertEventAction> recordAction(
            AgentAlert alert,
            String actionType,
            String status,
            String actor,
            String comment,
            Map<String, Object> details
    ) {
        return actionRepository.save(AgentOpsAlertEventAction.builder()
                .alertId(alert.getId())
                .actionType(actionType)
                .actionStatus(status)
                .actor(actor)
                .comment(comment)
                .details(jsonService.toJson(details == null ? Map.of() : details))
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build());
    }

    private Mono<Integer> autoCloseRecovered(ScorecardResponse scorecard, List<AlertCandidate> currentCandidates) {
        Set<String> activeDedupeKeys = currentCandidates.stream()
                .map(AlertCandidate::dedupeKey)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return alertRepository.findOpenEvaluationAlerts(scorecard.projectId(), scorecard.modelVersionId(), scorecard.agentName(), 200)
                .filter(alert -> alert.getDedupeKey() != null)
                .filter(alert -> !activeDedupeKeys.contains(alert.getDedupeKey()))
                .concatMap(alert -> resolveRecoveredAlert(alert, scorecard, now))
                .reduce(0, Integer::sum);
    }

    private Mono<Integer> resolveRecoveredAlert(AgentAlert alert, ScorecardResponse scorecard, OffsetDateTime now) {
        alert.setStatus("RESOLVED");
        alert.setResolvedAt(now);
        alert.setResolvedBy(ENGINE_ACTOR);
        alert.setEscalationCompleted(true);
        alert.setNextEscalationAt(null);
        alert.setSnoozedUntil(null);
        alert.setUpdatedAt(now);

        Map<String, Object> details = baseDetails(scorecard);
        details.put("autoCloseRule", "not_reproduced_in_latest_scorecard");
        details.put("dedupeKey", alert.getDedupeKey());
        details.put("previousAlertId", alert.getId());
        return alertRepository.save(alert)
                .flatMap(saved -> recordAction(
                        saved,
                        "auto_closed",
                        "completed",
                        ENGINE_ACTOR,
                        "Оповещение не воспроизвелось в свежей оценке",
                        details
                ))
                .thenReturn(1);
    }

    private ScorecardResponse mapScorecard(AgentOpsScorecard scorecard) {
        return ScorecardResponse.builder()
                .id(scorecard.getId())
                .modelVersionId(scorecard.getModelVersionId())
                .projectId(scorecard.getProjectId())
                .agentName(scorecard.getAgentName())
                .agentLevel(scorecard.getAgentLevel())
                .runId(scorecard.getRunId())
                .periodStart(scorecard.getPeriodStart())
                .periodEnd(scorecard.getPeriodEnd())
                .totalScore(scorecard.getTotalScore())
                .verdict(scorecard.getVerdict())
                .groupScores(jsonService.read(scorecard.getGroupScores(), GROUP_SCORE_MAP, Map.of()))
                .metricScores(jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()))
                .hardGateResults(jsonService.read(scorecard.getHardGateResults(), HARD_GATE_LIST, List.of()))
                .context(Map.of())
                .calculatedAt(scorecard.getCalculatedAt())
                .build();
    }

    private Mono<ScorecardResponse> enrichScorecard(ScorecardResponse scorecard) {
        ScorecardResponse fallback = copyScorecardWithContext(
                scorecard,
                withContextDiagnostics(scorecard.context(), Map.of(), scorecard.context())
        );
        if (scorecard.runId() == null) {
            return Mono.just(fallback);
        }
        return runReadModelRepository.findRunById(scorecard.runId(), scorecard.projectId())
                .map(run -> copyScorecardWithContext(scorecard, mergeContexts(runContext(run), scorecard.context())))
                .defaultIfEmpty(fallback);
    }

    private ScorecardResponse copyScorecardWithContext(ScorecardResponse scorecard, Map<String, Object> context) {
        return ScorecardResponse.builder()
                .id(scorecard.id())
                .modelVersionId(scorecard.modelVersionId())
                .projectId(scorecard.projectId())
                .agentName(scorecard.agentName())
                .agentLevel(scorecard.agentLevel())
                .runId(scorecard.runId())
                .periodStart(scorecard.periodStart())
                .periodEnd(scorecard.periodEnd())
                .totalScore(scorecard.totalScore())
                .verdict(scorecard.verdict())
                .groupScores(scorecard.groupScores())
                .metricScores(scorecard.metricScores())
                .hardGateResults(scorecard.hardGateResults())
                .context(context == null ? Map.of() : context)
                .calculatedAt(scorecard.calculatedAt())
                .build();
    }

    private Map<String, Object> runContext(AgentRunReadModel run) {
        if (run == null) {
            return Map.of();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.putAll(safeMap(run.inputPayload()));
        payload.putAll(safeMap(run.outputResult()));

        Map<String, Object> context = new LinkedHashMap<>(payload);
        putContextValue(context, "environment", contextText(payload, "environment"));
        putContextValue(context, "scenarioPackageCode", contextText(payload, "scenarioPackageCode"));
        putContextValue(context, "domainCode", contextText(payload, "domainCode"));
        putContextValue(context, "runStatus", run.status());
        putContextValue(context, "runStartedAt", run.startedAt());
        putContextValue(context, "modelName", run.modelName());
        putContextValue(context, "verdict", run.verdict());
        return ensureCanonicalContext(context);
    }

    private Map<String, Object> mergeContexts(Map<String, Object> runtimeContext, Map<String, Object> scorecardContext) {
        Map<String, Object> merged = new LinkedHashMap<>();
        Map<String, Object> runtimeCanonical = withoutContextDiagnostics(runtimeContext);
        Map<String, Object> scorecardCanonical = withoutContextDiagnostics(scorecardContext);
        if (runtimeCanonical != null) {
            merged.putAll(runtimeCanonical);
        }
        if (scorecardCanonical != null) {
            merged.putAll(scorecardCanonical);
        }
        return withContextDiagnostics(merged, runtimeCanonical, scorecardCanonical);
    }

    private Map<String, Object> ensureCanonicalContext(Map<String, Object> context) {
        Map<String, Object> result = new LinkedHashMap<>(context == null ? Map.of() : context);
        putContextValue(result, "environment", contextText(result, "environment"));
        putContextValue(result, "scenarioPackageCode", contextText(result, "scenarioPackageCode"));
        putContextValue(result, "domainCode", contextText(result, "domainCode"));
        return result;
    }

    private Map<String, Object> safeMap(Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private Map<String, AgentOpsAlertRuleMetadata> metadataBySource(List<AgentOpsAlertRuleMetadata> metadata) {
        Map<String, AgentOpsAlertRuleMetadata> result = new LinkedHashMap<>();
        for (AgentOpsAlertRuleMetadata item : metadata == null ? List.<AgentOpsAlertRuleMetadata>of() : metadata) {
            putMetadata(result, item.getSourceType(), item.getSourceRuleId(), item.getSourceCode(), item);
        }
        return result;
    }

    private void putMetadata(
            Map<String, AgentOpsAlertRuleMetadata> result,
            String sourceType,
            UUID sourceRuleId,
            String sourceCode,
            AgentOpsAlertRuleMetadata item
    ) {
        if (sourceRuleId != null) {
            result.put(sourceKey(sourceType, sourceRuleId, null), item);
        }
        if (sourceCode != null && !sourceCode.isBlank()) {
            result.put(sourceKey(sourceType, null, sourceCode), item);
        }
    }

    private AgentOpsAlertRuleMetadata metadataFor(
            Map<String, AgentOpsAlertRuleMetadata> metadata,
            String sourceType,
            UUID sourceRuleId,
            String sourceCode
    ) {
        AgentOpsAlertRuleMetadata byId = sourceRuleId == null ? null : metadata.get(sourceKey(sourceType, sourceRuleId, null));
        return byId == null ? metadata.get(sourceKey(sourceType, null, sourceCode)) : byId;
    }

    private String sourceKey(String sourceType, UUID sourceRuleId, String sourceCode) {
        if (sourceRuleId != null) {
            return normalize(sourceType) + ":" + sourceRuleId;
        }
        return normalize(sourceType) + ":" + normalize(sourceCode);
    }

    private boolean isMetricTriggered(ScoringSimulationResponse.MetricScoreDto score) {
        if (score == null) {
            return false;
        }
        String status = normalize(score.status());
        return status.contains("warn") || status.contains("fail") || status.contains("critical") || status.contains("block");
    }

    private boolean isFailure(String status) {
        String normalized = normalize(status);
        return normalized.contains("fail") || normalized.contains("critical") || normalized.contains("block");
    }

    private boolean isDisabled(AgentOpsAlertRuleMetadata meta, boolean includedByDefault) {
        return meta == null ? !includedByDefault : !meta.isActive();
    }

    private OffsetDateTime nextEscalationAt(AlertCandidate candidate, OffsetDateTime now) {
        if (candidate.escalationChainId() == null) {
            return null;
        }
        return now.plusMinutes(Math.max(candidate.escalationDelayMinutes(), 0));
    }

    private UUID defaultChainId(List<AgentOpsEscalationChain> chains) {
        return chains == null || chains.isEmpty()
                ? null
                : chains.stream()
                .filter(AgentOpsEscalationChain::isPrimary)
                .findFirst()
                .orElse(chains.getFirst())
                .getId();
    }

    private String dedupeKey(ScorecardResponse scorecard, String sourceType, UUID sourceRuleId, String sourceCode) {
        return String.join(":",
                String.valueOf(scorecard.projectId()),
                String.valueOf(scorecard.modelVersionId()),
                normalize(scorecard.agentName()),
                normalize(contextValue(scorecard, "environment")),
                normalize(contextValue(scorecard, "scenarioPackageCode")),
                normalize(sourceType),
                sourceRuleId == null ? normalize(sourceCode) : sourceRuleId.toString());
    }

    private Map<String, Object> baseDetails(ScorecardResponse scorecard) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("scorecardId", scorecard.id());
        details.put("runId", scorecard.runId());
        details.put("modelVersionId", scorecard.modelVersionId());
        details.put("projectId", scorecard.projectId());
        details.put("agentName", scorecard.agentName());
        details.put("agentLevel", scorecard.agentLevel());
        details.put("verdict", scorecard.verdict());
        details.put("totalScore", scorecard.totalScore());
        details.put("calculatedAt", scorecard.calculatedAt());
        putIfPresent(details, "environment", contextValue(scorecard, "environment"));
        putIfPresent(details, "scenarioPackageCode", contextValue(scorecard, "scenarioPackageCode"));
        putIfPresent(details, "domainCode", contextValue(scorecard, "domainCode"));
        details.put("contextSources", contextSources(scorecard.context()));
        details.put("missingContextKeys", missingContextKeys(scorecard.context()));
        details.put("contextComplete", contextComplete(scorecard.context()));
        return details;
    }

    private Map<String, Object> initialObservationDetails(AlertCandidate candidate, OffsetDateTime now) {
        Map<String, Object> details = new LinkedHashMap<>(candidate.details());
        details.put("observedCount", 1);
        details.put("firstObservedAt", now);
        details.put("lastObservedAt", now);
        details.put("dedupeKey", candidate.dedupeKey());
        details.put("sourceType", candidate.sourceType());
        details.put("sourceCode", candidate.sourceCode());
        return details;
    }

    private Map<String, Object> mergeObservationDetails(AgentAlert alert, AlertCandidate candidate, OffsetDateTime now) {
        Map<String, Object> details = new LinkedHashMap<>(jsonService.toMap(alert.getDetails()));
        details.putAll(candidate.details());
        details.put("observedCount", intDetail(details.get("observedCount")) + 1);
        details.putIfAbsent("firstObservedAt", alert.getTriggeredAt());
        details.put("lastObservedAt", now);
        details.put("dedupeKey", candidate.dedupeKey());
        details.put("sourceType", candidate.sourceType());
        details.put("sourceCode", candidate.sourceCode());
        return details;
    }

    private int intDetail(Object value) {
        if (value instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        if (value instanceof String text) {
            try {
                return Math.max(0, Integer.parseInt(text));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private void putContextValue(Map<String, Object> target, String key, Object value) {
        String text = scalarText(value);
        if (text == null) {
            return;
        }
        if (scalarText(target.get(key)) == null) {
            target.put(key, text);
        }
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        String text = scalarText(value);
        if (text != null) {
            target.put(key, text);
        }
    }

    private String contextValue(ScorecardResponse scorecard, String key) {
        return scorecard == null ? null : contextText(scorecard.context(), key);
    }

    private Map<String, Object> withContextDiagnostics(
            Map<String, Object> context,
            Map<String, Object> runtimeContext,
            Map<String, Object> scorecardContext
    ) {
        Map<String, Object> result = ensureCanonicalContext(withoutContextDiagnostics(context));
        Map<String, Object> sources = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        for (String key : CANONICAL_CONTEXT_KEYS) {
            String value = contextText(result, key);
            if (value == null) {
                sources.put(key, "missing");
                missing.add(key);
                continue;
            }
            String scorecardValue = contextText(scorecardContext, key);
            String runtimeValue = contextText(runtimeContext, key);
            if (equalsNormalized(value, scorecardValue)) {
                sources.put(key, "scorecard_context");
            } else if (equalsNormalized(value, runtimeValue)) {
                sources.put(key, "agent_execution_history");
            } else {
                sources.put(key, "derived_context");
            }
        }
        result.put("contextSources", sources);
        result.put("missingContextKeys", missing);
        result.put("contextComplete", missing.isEmpty());
        return result;
    }

    private Map<String, Object> withoutContextDiagnostics(Map<String, Object> context) {
        Map<String, Object> result = new LinkedHashMap<>(context == null ? Map.of() : context);
        CONTEXT_DIAGNOSTIC_KEYS.forEach(result::remove);
        return result;
    }

    private Map<String, Object> contextSources(Map<String, Object> context) {
        Object value = context == null ? null : context.get("contextSources");
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : CANONICAL_CONTEXT_KEYS) {
            Object source = map.get(key);
            if (source != null) {
                result.put(key, source.toString());
            }
        }
        return result;
    }

    private List<String> missingContextKeys(Map<String, Object> context) {
        Object value = context == null ? null : context.get("missingContextKeys");
        if (value instanceof Iterable<?> iterable) {
            List<String> result = new ArrayList<>();
            for (Object item : iterable) {
                if (item != null && CANONICAL_CONTEXT_KEYS.contains(item.toString())) {
                    result.add(item.toString());
                }
            }
            return result;
        }
        return CANONICAL_CONTEXT_KEYS.stream()
                .filter(key -> contextText(context, key) == null)
                .toList();
    }

    private boolean contextComplete(Map<String, Object> context) {
        Object value = context == null ? null : context.get("contextComplete");
        if (value instanceof Boolean bool) {
            return bool;
        }
        return missingContextKeys(context).isEmpty();
    }

    private String contextText(Map<String, Object> context, String key) {
        if (context == null || context.isEmpty()) {
            return null;
        }
        Set<String> aliases = normalizedAliases(key);
        Object value = deepContextValue(context, aliases, 4);
        return scalarText(value);
    }

    private Object deepContextValue(Object source, Set<String> aliases, int depth) {
        if (source instanceof Map<?, ?> map) {
            Object direct = directContextValue(map, aliases);
            if (direct != null) {
                return direct;
            }
            if (depth <= 0) {
                return null;
            }
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (isContextDiagnosticKey(entry.getKey())) {
                    continue;
                }
                Object nested = deepContextValue(entry.getValue(), aliases, depth - 1);
                if (nested != null) {
                    return nested;
                }
            }
        }
        if (source instanceof Iterable<?> values && depth > 0) {
            for (Object value : values) {
                Object nested = deepContextValue(value, aliases, depth - 1);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private boolean isContextDiagnosticKey(Object key) {
        return key != null && CONTEXT_DIAGNOSTIC_KEYS.contains(key.toString());
    }

    private boolean equalsNormalized(String left, String right) {
        return left != null && right != null && left.trim().equalsIgnoreCase(right.trim());
    }

    private Object directContextValue(Map<?, ?> values, Set<String> aliases) {
        for (Map.Entry<?, ?> entry : values.entrySet()) {
            if (entry.getKey() != null
                    && aliases.contains(normalizeContextKey(entry.getKey().toString()))
                    && scalarText(entry.getValue()) != null) {
                return entry.getValue();
            }
        }
        return null;
    }

    private Set<String> normalizedAliases(String key) {
        List<String> aliases = CONTEXT_ALIASES.getOrDefault(key, List.of(key));
        Set<String> result = new LinkedHashSet<>();
        result.add(normalizeContextKey(key));
        aliases.stream()
                .filter(Objects::nonNull)
                .map(this::normalizeContextKey)
                .forEach(result::add);
        return result;
    }

    private String normalizeContextKey(String key) {
        return key == null ? "" : key.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private String scalarText(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> || value instanceof Iterable<?>) {
            return null;
        }
        String text = value.toString();
        return text.isBlank() ? null : text.trim();
    }

    private String statusCondition(ScoringSimulationResponse.MetricScoreDto score, BigDecimal threshold) {
        StringBuilder builder = new StringBuilder();
        builder.append(firstNonBlank(score.metricCode(), score.metricName(), "метрика"));
        builder.append(" имеет статус ");
        builder.append(firstNonBlank(score.status(), "не указан"));
        if (score.rawValue() != null) {
            builder.append(", значение ").append(score.rawValue());
        }
        if (threshold != null) {
            builder.append(", порог ").append(threshold);
        }
        return builder.toString();
    }

    private int delayMinutes(AgentOpsAlertRuleMetadata meta, Integer fallback) {
        if (meta != null) {
            return Math.max(meta.getEscalationDelayMinutes(), 0);
        }
        return fallback == null ? 30 : Math.max(fallback, 0);
    }

    private List<String> channels(AgentOpsAlertRuleMetadata meta, String route) {
        if (meta != null) {
            List<String> channels = jsonService.toStringList(meta.getNotificationChannels());
            if (!channels.isEmpty()) {
                return channels;
            }
        }
        String normalizedRoute = blankToNull(route);
        return normalizedRoute == null ? List.of() : List.of(normalizedRoute);
    }

    private List<String> actions(AgentOpsAlertRuleMetadata meta, String fallback) {
        if (meta != null) {
            List<String> actions = jsonService.toStringList(meta.getActionCodes());
            if (!actions.isEmpty()) {
                return actions;
            }
        }
        String normalized = blankToNull(fallback);
        return normalized == null ? List.of() : List.of(normalized);
    }

    private String normalizeSeverity(String value, String fallback) {
        String normalized = normalize(blankToNull(value));
        if (normalized.isBlank()) {
            normalized = normalize(fallback);
        }
        return switch (normalized) {
            case "critical", "fatal", "error", "high" -> "critical";
            case "warning", "warn", "medium" -> "warning";
            case "info", "low" -> "info";
            default -> normalized.isBlank() ? "warning" : normalized;
        };
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        if (values == null) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private Double toDouble(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    @lombok.Builder
    private record AlertCandidate(
            String dedupeKey,
            String alertType,
            String severity,
            UUID projectId,
            UUID modelVersionId,
            UUID scorecardId,
            UUID runId,
            String sourceType,
            UUID sourceRuleId,
            String sourceCode,
            String agentName,
            String title,
            String message,
            String metricName,
            Double metricValue,
            Double thresholdValue,
            String routingTarget,
            String ownerTeam,
            boolean confirmationRequired,
            int escalationDelayMinutes,
            UUID escalationChainId,
            List<String> notificationChannels,
            List<String> actionCodes,
            Map<String, Object> details
    ) {
        int severityRank() {
            return switch (severity) {
                case "critical" -> 0;
                case "warning" -> 1;
                default -> 2;
            };
        }

        List<String> notificationTargets() {
            if (notificationChannels != null && !notificationChannels.isEmpty()) {
                return notificationChannels;
            }
            return routingTarget == null || routingTarget.isBlank() ? List.of() : List.of(routingTarget);
        }

        AgentOpsAlertDryRunResponse.CandidateAlertDto toDto() {
            return AgentOpsAlertDryRunResponse.CandidateAlertDto.builder()
                    .dedupeKey(dedupeKey)
                    .alertType(alertType)
                    .severity(severity)
                    .sourceType(sourceType)
                    .sourceRuleId(sourceRuleId)
                    .sourceCode(sourceCode)
                    .title(title)
                    .message(message)
                    .metricName(metricName)
                    .metricValue(metricValue)
                    .thresholdValue(thresholdValue)
                    .routingTarget(routingTarget)
                    .ownerTeam(ownerTeam)
                    .escalationChainId(escalationChainId)
                    .notificationChannels(notificationTargets())
                    .actionCodes(actionCodes == null ? List.of() : actionCodes)
                    .details(details == null ? Map.of() : details)
                    .build();
        }
    }
}
