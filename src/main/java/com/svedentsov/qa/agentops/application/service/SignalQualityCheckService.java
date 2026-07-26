package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalQualityCheckRequest;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityCheckResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityCheck;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityProfile;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityViolation;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityCheckRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityProfileRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleRepository;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityViolationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SignalQualityCheckService {

    private static final String DEFAULT_PROFILE_CODE = "default";
    private static final String ACTION_BLOCK_METRIC_CALCULATION = "block_metric_calculation";
    private static final String ACTION_REDUCE_CONFIDENCE = "reduce_confidence";
    private static final String STATUS_PASSED = "passed";
    private static final String STATUS_FAILED = "failed";
    private static final String METRIC_STATUS_ALLOWED = "allowed";
    private static final String METRIC_STATUS_BLOCKED = "blocked";
    private static final String METRIC_STATUS_CONFIDENCE_REDUCED = "confidence_reduced";

    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunLineageEventRepository lineageEventRepository;
    private final AgentOpsSignalQualityRuleRepository ruleRepository;
    private final AgentOpsSignalQualityProfileRepository profileRepository;
    private final AgentOpsSignalQualityCheckRepository checkRepository;
    private final AgentOpsSignalQualityViolationRepository violationRepository;
    private final SignalMetricMappingService signalMetricMappingService;
    private final RunSignalValueService runSignalValueService;
    private final SignalQualityRuleEngine ruleEngine;
    private final SignalQualityResponseMapper responseMapper;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;
    private final ScoringRuleResolver scoringRuleResolver;

    @Transactional
    public Mono<SignalQualityCheckResponse> runCheck(UUID runId, SignalQualityCheckRequest request) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("ID запуска обязателен"));
        }
        SignalQualityCheckRequest safeRequest = request == null ? SignalQualityCheckRequest.builder().build() : request;
        OffsetDateTime startedAt = now();

        Mono<ResolvedRules> rulesMono = resolveRules(safeRequest.profileCode(), safeRequest.modelVersionId());
        Mono<Optional<AgentRunReadModel>> runMono = runReadModelRepository.findRunById(runId, safeRequest.projectId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<AgentOpsScorecard>> scorecardMono = scorecardRepository.findLatestByRunId(runId)
                .filter(scorecard -> safeRequest.modelVersionId() == null || safeRequest.modelVersionId().equals(scorecard.getModelVersionId()))
                .filter(scorecard -> safeRequest.projectId() == null || safeRequest.projectId().equals(scorecard.getProjectId()))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());

        return Mono.zip(rulesMono, runMono, scorecardMono)
                .flatMap(tuple -> evaluateAndPersist(
                        runId,
                        safeRequest,
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        startedAt
                ));
    }

    public Mono<SignalQualityCheckResponse> getCheck(UUID checkId) {
        if (checkId == null) {
            return Mono.error(new IllegalArgumentException("ID проверки обязателен"));
        }
        return checkRepository.findById(checkId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Проверка качества сигналов не найдена: " + checkId)))
                .flatMap(this::mapCheckWithViolations);
    }

    public Mono<SignalQualityCheckResponse> getLatestCheck(UUID runId) {
        if (runId == null) {
            return Mono.empty();
        }
        return checkRepository.findLatestByRunId(runId)
                .flatMap(this::mapCheckWithViolations);
    }

    public Mono<SignalQualityCheckResponse> checkBeforeMetricCalculation(UUID modelVersionId, ScorecardCalculationRequest request) {
        if (request == null || request.runId() == null || usesProvidedMetricValuesOnly(request)) {
            return Mono.just(allowedTransient(modelVersionId, request));
        }
        SignalQualityCheckRequest checkRequest = SignalQualityCheckRequest.builder()
                .modelVersionId(modelVersionId)
                .projectId(request.projectId())
                .agentName(request.agentName())
                .agentLevel(request.agentLevel())
                .build();
        return runCheck(request.runId(), checkRequest);
    }

    private boolean usesProvidedMetricValuesOnly(ScorecardCalculationRequest request) {
        return request.metricValues() != null
                && !request.metricValues().isEmpty()
                && Boolean.FALSE.equals(request.collectMissingValues());
    }

    public boolean isBlocked(SignalQualityCheckResponse response) {
        return response != null && METRIC_STATUS_BLOCKED.equalsIgnoreCase(response.metricCalculationStatus());
    }

    private Mono<SignalQualityCheckResponse> evaluateAndPersist(
            UUID runId,
            SignalQualityCheckRequest request,
            ResolvedRules resolvedRules,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsScorecard> scorecard,
            OffsetDateTime startedAt
    ) {
        UUID scorecardId = scorecard.map(AgentOpsScorecard::getId).orElse(null);
        UUID modelVersionId = firstNonNull(request.modelVersionId(), scorecard.map(AgentOpsScorecard::getModelVersionId).orElse(null));
        UUID projectId = firstNonNull(request.projectId(), scorecard.map(AgentOpsScorecard::getProjectId).orElse(null));
        String agentName = firstNonBlank(
                request.agentName(),
                scorecard.map(AgentOpsScorecard::getAgentName).orElse(null),
                run.map(AgentRunReadModel::agentName).orElse(null)
        );
        String agentLevel = firstNonBlank(
                request.agentLevel(),
                scorecard.map(AgentOpsScorecard::getAgentLevel).orElse(null),
                run.map(AgentRunReadModel::agentLevel).orElse(null)
        );

        Mono<List<AgentOpsMetricResult>> metricResultsMono = scorecardId == null
                ? Mono.just(List.of())
                : metricResultRepository.findByScorecardId(scorecardId).collectList();
        Mono<List<AgentOpsRunLineageEvent>> lineageMono = scorecardId == null
                ? lineageEventRepository.findByRunIdOrderByEventTimeAsc(runId).collectList()
                : lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(scorecardId).collectList();
        Mono<SignalMetricMappingResponse> mappingsMono = signalMetricMappingService.getMappings(
                null,
                null,
                null,
                null,
                false,
                modelVersionId,
                runId,
                projectId,
                agentName,
                agentLevel,
                null,
                0,
                10_000,
                "metric"
        );

        return Mono.zip(metricResultsMono, lineageMono, mappingsMono)
                .flatMap(data -> runSignalValueService.getSignalValues(
                                runId,
                                scorecardId,
                                run,
                                data.getT1(),
                                data.getT2(),
                                data.getT3()
                        )
                        .flatMap(signals -> persistEvaluation(
                                runId,
                                request,
                                resolvedRules,
                                run,
                                scorecard,
                                modelVersionId,
                                projectId,
                                agentName,
                                agentLevel,
                                signals,
                                startedAt
                        )));
    }

    private Mono<SignalQualityCheckResponse> persistEvaluation(
            UUID runId,
            SignalQualityCheckRequest request,
            ResolvedRules resolvedRules,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsScorecard> scorecard,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            List<RunInspectorResponse.SignalValueDto> signals,
            OffsetDateTime startedAt
    ) {
        OffsetDateTime completedAt = now();
        Map<String, Object> context = buildContext(
                runId,
                run,
                scorecard,
                modelVersionId,
                projectId,
                agentName,
                agentLevel,
                resolvedRules.rules(),
                signals
        );
        List<SignalQualityRuleEngine.ViolationDraft> drafts = ruleEngine.evaluate(
                resolvedRules.rules(),
                signals,
                context
        );
        Map<String, Object> severityCounts = severityCounts(drafts);
        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> {
                    AgentOpsSignalQualityCheck check = AgentOpsSignalQualityCheck.builder()
                            .id(UUID.randomUUID())
                            .runId(runId)
                            .scorecardId(scorecard.map(AgentOpsScorecard::getId).orElse(null))
                            .newEntity(true)
                            .profileCode(resolvedRules.profileCode())
                            .status(drafts.isEmpty() ? STATUS_PASSED : STATUS_FAILED)
                            .metricCalculationStatus(metricCalculationStatus(drafts))
                            .severityCounts(jsonService.toJson(severityCounts))
                            .context(jsonService.toJson(context))
                            .startedAt(startedAt)
                            .completedAt(completedAt)
                            .createdBy(actor)
                            .build();

                    return checkRepository.save(check)
                            .flatMap(saved -> saveViolations(saved, drafts, completedAt)
                                    .flatMap(violations -> updateTriggeredRules(drafts, completedAt)
                                            .thenReturn(responseMapper.mapCheck(saved, violations))));
                });
    }

    private Mono<List<AgentOpsSignalQualityViolation>> saveViolations(
            AgentOpsSignalQualityCheck check,
            List<SignalQualityRuleEngine.ViolationDraft> drafts,
            OffsetDateTime createdAt
    ) {
        if (drafts.isEmpty()) {
            return Mono.just(List.of());
        }
        List<AgentOpsSignalQualityViolation> violations = drafts.stream()
                .map(draft -> {
                    AgentOpsSignalQualityRule rule = draft.rule();
                    return AgentOpsSignalQualityViolation.builder()
                            .id(UUID.randomUUID())
                            .checkId(check.getId())
                            .ruleId(rule.getId())
                            .newEntity(true)
                            .ruleCode(rule.getCode())
                            .ruleName(rule.getName())
                            .signalCode(rule.getSignalCode())
                            .severity(rule.getSeverity())
                            .action(rule.getAction())
                            .actualValue(jsonService.toJson(draft.actualValue()))
                            .expectedValue(jsonService.toJson(draft.expectedValue()))
                            .message(draft.message())
                            .metricCodes(rule.getMetricCodes())
                            .createdAt(createdAt)
                            .build();
                })
                .toList();
        return violationRepository.saveAll(violations).collectList();
    }

    private Mono<Void> updateTriggeredRules(
            List<SignalQualityRuleEngine.ViolationDraft> drafts,
            OffsetDateTime triggeredAt
    ) {
        if (drafts.isEmpty()) {
            return Mono.empty();
        }
        List<AgentOpsSignalQualityRule> rules = drafts.stream()
                .map(SignalQualityRuleEngine.ViolationDraft::rule)
                .filter(rule -> rule.getId() != null)
                .collect(Collectors.toMap(
                        AgentOpsSignalQualityRule::getId,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ))
                .values()
                .stream()
                .peek(rule -> {
                    rule.setLastTriggeredAt(triggeredAt);
                    rule.setUpdatedAt(triggeredAt);
                })
                .toList();
        return ruleRepository.saveAll(rules).then();
    }

    private Mono<SignalQualityCheckResponse> mapCheckWithViolations(AgentOpsSignalQualityCheck check) {
        return violationRepository.findByCheckIdOrderByCreatedAtAsc(check.getId())
                .collectList()
                .map(violations -> responseMapper.mapCheck(check, violations));
    }

    private Mono<ResolvedRules> resolveRules(String requestedProfileCode) {
        String profileCode = normalizeProfileCode(requestedProfileCode);
        if (profileCode != null) {
            return profileRepository.findByCode(profileCode)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Профиль качества сигналов не найден: " + profileCode)))
                    .flatMap(this::rulesForProfile);
        }
        return profileRepository.findByCode(DEFAULT_PROFILE_CODE)
                .flatMap(this::rulesForProfile)
                .switchIfEmpty(ruleRepository.findByEnabledTrueOrderByCodeAsc()
                        .collectList()
                        .map(rules -> new ResolvedRules(null, rules)));
    }

    private Mono<ResolvedRules> resolveRules(String requestedProfileCode, UUID modelVersionId) {
        return resolveRules(requestedProfileCode)
                .flatMap(resolved -> {
                    if (modelVersionId == null) {
                        return Mono.just(resolved);
                    }
                    return scoringRuleResolver.resolve(modelVersionId)
                            .map(modelRules -> new ResolvedRules(
                                    resolved.profileCode(),
                                    filterRulesForModel(resolved.rules(), modelRules)
                            ));
                });
    }

    List<AgentOpsSignalQualityRule> filterRulesForModel(
            List<AgentOpsSignalQualityRule> qualityRules,
            List<com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule> modelRules
    ) {
        Set<String> modelMetricCodes = modelRules == null
                ? Set.of()
                : modelRules.stream()
                        .map(com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule::metricCode)
                        .filter(code -> code != null && !code.isBlank())
                        .map(this::normalizeMetricCode)
                        .collect(Collectors.toSet());
        if (modelMetricCodes.isEmpty()) {
            return List.of();
        }
        return qualityRules == null
                ? List.of()
                : qualityRules.stream()
                        .filter(rule -> {
                            List<String> metricCodes = jsonService.toStringList(rule.getMetricCodes());
                            return metricCodes.isEmpty() || metricCodes.stream()
                                    .map(this::normalizeMetricCode)
                                    .anyMatch(modelMetricCodes::contains);
                        })
                        .toList();
    }

    private String normalizeMetricCode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private Mono<ResolvedRules> rulesForProfile(AgentOpsSignalQualityProfile profile) {
        if (!profile.isEnabled()) {
            return Mono.error(new IllegalArgumentException("Профиль качества сигналов отключен: " + profile.getCode()));
        }
        List<String> ruleCodes = jsonService.toStringList(profile.getRuleCodes());
        if (ruleCodes.isEmpty()) {
            return ruleRepository.findByEnabledTrueOrderByCodeAsc()
                    .collectList()
                    .map(rules -> new ResolvedRules(profile.getCode(), rules));
        }
        return ruleRepository.findByCodes(ruleCodes.toArray(String[]::new))
                .filter(AgentOpsSignalQualityRule::isEnabled)
                .collectList()
                .map(rules -> new ResolvedRules(profile.getCode(), rules));
    }

    private Map<String, Object> buildContext(
            UUID runId,
            Optional<AgentRunReadModel> run,
            Optional<AgentOpsScorecard> scorecard,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            List<AgentOpsSignalQualityRule> rules,
            List<RunInspectorResponse.SignalValueDto> signals
    ) {
        Map<String, Object> payload = mergedPayload(run);
        Map<String, Object> context = new LinkedHashMap<>();
        put(context, "runId", runId);
        put(context, "scorecardId", scorecard.map(AgentOpsScorecard::getId).orElse(null));
        put(context, "modelVersionId", modelVersionId);
        put(context, "projectId", projectId);
        put(context, "agentName", agentName);
        put(context, "agentLevel", agentLevel);
        put(context, "status", run.map(AgentRunReadModel::status).orElse(null));
        put(context, "modelName", run.map(AgentRunReadModel::modelName).orElse(null));
        put(context, "scenario", firstText(payload, "scenario", "scenarioName", "scenario_name", "scenarioCode", "scenario_code", null));
        put(context, "domain", firstText(payload, "domain", "businessDomain", "business_domain", null, firstRuleDomain(rules)));
        put(context, "environment", firstText(payload, "environment", "env", "stage", "profile", "runtimeEnvironment", null));
        context.putAll(payload);
        for (RunInspectorResponse.SignalValueDto signal : safeSignals(signals)) {
            Object value = signal.value() == null ? signal.numericValue() : signal.value();
            if (signal.code() != null && value != null) {
                context.putIfAbsent(signal.code(), value);
            }
        }
        return context;
    }

    private Map<String, Object> mergedPayload(Optional<AgentRunReadModel> run) {
        if (run.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.putAll(safeMap(run.get().inputPayload()));
        payload.putAll(safeMap(run.get().outputResult()));
        return payload;
    }

    private Map<String, Object> severityCounts(List<SignalQualityRuleEngine.ViolationDraft> drafts) {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("critical", countBySeverity(drafts, "critical"));
        counts.put("medium", countBySeverity(drafts, "medium"));
        counts.put("low", countBySeverity(drafts, "low"));
        return counts;
    }

    private int countBySeverity(List<SignalQualityRuleEngine.ViolationDraft> drafts, String severity) {
        return (int) drafts.stream()
                .filter(draft -> severity.equalsIgnoreCase(draft.rule().getSeverity()))
                .count();
    }

    private String metricCalculationStatus(List<SignalQualityRuleEngine.ViolationDraft> drafts) {
        boolean blocked = drafts.stream()
                .anyMatch(draft -> ACTION_BLOCK_METRIC_CALCULATION.equalsIgnoreCase(draft.rule().getAction()));
        if (blocked) {
            return METRIC_STATUS_BLOCKED;
        }
        boolean confidenceReduced = drafts.stream()
                .anyMatch(draft -> ACTION_REDUCE_CONFIDENCE.equalsIgnoreCase(draft.rule().getAction()));
        return confidenceReduced ? METRIC_STATUS_CONFIDENCE_REDUCED : METRIC_STATUS_ALLOWED;
    }

    private SignalQualityCheckResponse allowedTransient(UUID modelVersionId, ScorecardCalculationRequest request) {
        OffsetDateTime timestamp = now();
        Map<String, Object> context = new LinkedHashMap<>();
        put(context, "modelVersionId", modelVersionId);
        if (request != null) {
            put(context, "projectId", request.projectId());
            put(context, "agentName", request.agentName());
            put(context, "agentLevel", request.agentLevel());
        }
        context.put("reason", "ID запуска не указан; предварительная проверка качества сигнала пропущена");
        return SignalQualityCheckResponse.builder()
                .status("skipped")
                .profileCode(null)
                .startedAt(timestamp)
                .completedAt(timestamp)
                .severityCounts(SignalQualityCheckResponse.SeverityCountsDto.builder()
                        .critical(0)
                        .medium(0)
                        .low(0)
                        .build())
                .metricCalculationStatus(METRIC_STATUS_ALLOWED)
                .context(context)
                .violations(List.of())
                .build();
    }

    private List<RunInspectorResponse.SignalValueDto> safeSignals(List<RunInspectorResponse.SignalValueDto> signals) {
        return signals == null ? List.of() : signals;
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private String normalizeProfileCode(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private String firstRuleDomain(List<AgentOpsSignalQualityRule> rules) {
        return (rules == null ? List.<AgentOpsSignalQualityRule>of() : rules).stream()
                .map(AgentOpsSignalQualityRule::getDomain)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(null);
    }

    private String firstText(
            Map<String, Object> values,
            String key1,
            String key2,
            String key3,
            String key4,
            String key5,
            String fallback
    ) {
        for (String key : new String[]{key1, key2, key3, key4, key5}) {
            if (key != null && values.containsKey(key) && values.get(key) != null && !values.get(key).toString().isBlank()) {
                return values.get(key).toString();
            }
        }
        return fallback;
    }

    private String firstText(Map<String, Object> values, String key1, String key2, String key3, String key4, String fallback) {
        return firstText(values, key1, key2, key3, key4, null, fallback);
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
                return value;
            }
        }
        return null;
    }

    private void put(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private record ResolvedRules(
            String profileCode,
            List<AgentOpsSignalQualityRule> rules
    ) {
    }
}
