package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.SignalMetricMappingExplainRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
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
public class SignalMetricMappingService {

    private static final int MAX_PAGE_SIZE = 10_000;
    private static final int RUN_LOOKBACK_DAYS = 30;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> MAP_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private final AgentOpsRawSignalRepository signalRepository;
    private final AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final MetricFormulaEvaluator formulaEvaluator;
    private final MetricNormalizationService normalizationService;
    private final MetricThresholdEvaluator thresholdEvaluator;
    private final AgentOpsJsonService jsonService;

    public Mono<SignalMetricMappingResponse> getMappings(
            String query,
            String metricGroup,
            String domain,
            String status,
            Boolean includeInactive,
            UUID modelVersionId,
            UUID runId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String selectedMappingId,
            int offset,
            int limit,
            String sort
    ) {
        int safeOffset = Math.max(offset, 0);
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        return loadDrafts(modelVersionId)
                .flatMap(drafts -> resolveRunValues(runId, projectId, agentName, agentLevel, Map.of(), Map.of())
                        .map(values -> responseFromDrafts(
                                drafts,
                                values,
                                query,
                                metricGroup,
                                domain,
                                status,
                                Boolean.TRUE.equals(includeInactive),
                                selectedMappingId,
                                safeOffset,
                                safeLimit,
                                sort,
                                runId
                        )));
    }

    public Mono<SignalMetricMappingResponse.SignalMetricMappingFiltersDto> getFilters(UUID modelVersionId) {
        return loadDrafts(modelVersionId)
                .map(this::buildFilters);
    }

    public Mono<SignalMetricMappingResponse.SelectedSignalMetricChainDto> getMappingDetail(
            String mappingId,
            UUID modelVersionId,
            UUID runId,
            UUID projectId,
            String agentName,
            String agentLevel
    ) {
        return loadDrafts(modelVersionId)
                .flatMap(drafts -> resolveRunValues(runId, projectId, agentName, agentLevel, Map.of(), Map.of())
                        .map(values -> findDraft(drafts, mappingId)
                                .map(draft -> mapSelectedChain(draft, values, runId))
                                .orElseThrow(() -> new SignalMetricMappingNotFoundException(mappingId))));
    }

    public Mono<SignalMetricMappingResponse.SelectedSignalMetricChainDto> explain(
            String mappingId,
            SignalMetricMappingExplainRequest request
    ) {
        SignalMetricMappingExplainRequest safeRequest = request == null
                ? new SignalMetricMappingExplainRequest(null, null, null, null, null, Map.of(), Map.of())
                : request;
        return loadDrafts(safeRequest.modelVersionId())
                .flatMap(drafts -> resolveRunValues(
                                safeRequest.runId(),
                                safeRequest.projectId(),
                                safeRequest.agentName(),
                                safeRequest.agentLevel(),
                                safeRequest.signalValues(),
                                safeRequest.metricValues()
                        )
                        .map(values -> findDraft(drafts, mappingId)
                                .map(draft -> mapSelectedChain(draft, values, safeRequest.runId()))
                                .orElseThrow(() -> new SignalMetricMappingNotFoundException(mappingId))));
    }

    private Mono<List<MappingDraft>> loadDrafts(UUID modelVersionId) {
        Mono<List<AgentOpsRawSignal>> signalsMono = signalRepository.findAllByOrderByCodeAsc().collectList();
        Mono<List<AgentOpsRawSignalMetricLink>> linksMono = signalMetricLinkRepository.findAll().collectList();
        Mono<List<AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findAllByOrderByCodeAsc().collectList();
        Mono<List<AgentOpsMetricGroup>> groupsMono = metricGroupRepository.findAllByOrderBySortOrderAsc().collectList();
        Mono<List<ScoringMetricRule>> rulesMono = modelVersionId == null
                ? Mono.just(List.of())
                : scoringRuleResolver.resolve(modelVersionId).onErrorReturn(List.of());

        return Mono.zip(signalsMono, linksMono, metricsMono, groupsMono, rulesMono)
                .map(tuple -> buildDrafts(tuple.getT1(), tuple.getT2(), tuple.getT3(), tuple.getT4(), tuple.getT5()));
    }

    private List<MappingDraft> buildDrafts(
            List<AgentOpsRawSignal> signals,
            List<AgentOpsRawSignalMetricLink> links,
            List<AgentOpsMetricDefinition> metrics,
            List<AgentOpsMetricGroup> groups,
            List<ScoringMetricRule> rules
    ) {
        Map<UUID, AgentOpsRawSignal> signalsById = signals.stream()
                .collect(Collectors.toMap(AgentOpsRawSignal::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, AgentOpsRawSignal> signalsByCode = signals.stream()
                .collect(Collectors.toMap(signal -> normalize(signal.getCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, AgentOpsMetricDefinition> metricsById = metrics.stream()
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, AgentOpsMetricGroup> groupsById = groups.stream()
                .collect(Collectors.toMap(AgentOpsMetricGroup::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, ScoringMetricRule> rulesByMetricCode = rules.stream()
                .filter(rule -> rule.metricCode() != null)
                .collect(Collectors.toMap(rule -> normalize(rule.metricCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Set<String> rawLinksCoveredByDerivedChains = links.stream()
                .map(link -> {
                    AgentOpsRawSignal signal = signalsById.get(link.getSignalId());
                    AgentOpsMetricDefinition metric = metricsById.get(link.getMetricId());
                    if (signal == null || metric == null || !isDerived(signal)) {
                        return List.<String>of();
                    }
                    return sourceSignals(signal, signalsByCode).stream()
                            .map(source -> coverageKey(metric.getId(), source.getCode()))
                            .toList();
                })
                .flatMap(List::stream)
                .collect(Collectors.toSet());

        LinkedHashMap<String, MappingDraft> drafts = new LinkedHashMap<>();
        links.stream()
                .sorted(Comparator.comparing(link -> link.getRole() == null ? "" : link.getRole()))
                .forEach(link -> {
                    AgentOpsRawSignal signal = signalsById.get(link.getSignalId());
                    AgentOpsMetricDefinition metric = metricsById.get(link.getMetricId());
                    if (signal == null || metric == null) {
                        return;
                    }
                    if (!isDerived(signal) && rawLinksCoveredByDerivedChains.contains(coverageKey(metric.getId(), signal.getCode()))) {
                        return;
                    }
                    AgentOpsMetricGroup group = metric.getGroupId() == null ? null : groupsById.get(metric.getGroupId());
                    ScoringMetricRule rule = rulesByMetricCode.get(normalize(metric.getCode()));
                    AgentOpsRawSignal derivedSignal = isDerived(signal) ? signal : null;
                    List<AgentOpsRawSignal> rawSignals = isDerived(signal)
                            ? sourceSignals(signal, signalsByCode)
                            : List.of(signal);
                    String mappingId = mappingId(signal.getCode(), metric.getCode());
                    drafts.putIfAbsent(mappingId, new MappingDraft(
                            mappingId,
                            rawSignals,
                            derivedSignal,
                            metric,
                            group,
                            rule,
                            link
                    ));
                });
        return List.copyOf(drafts.values());
    }

    private SignalMetricMappingResponse responseFromDrafts(
            List<MappingDraft> drafts,
            ResolvedValues values,
            String query,
            String metricGroup,
            String domain,
            String status,
            boolean includeInactive,
            String selectedMappingId,
            int offset,
            int limit,
            String sort,
            UUID runId
    ) {
        List<MappingDraft> filtered = drafts.stream()
                .filter(draft -> includeInactive || "active".equals(draftStatus(draft)))
                .filter(draft -> matchesQuery(draft, query))
                .filter(draft -> matchesGroup(draft, metricGroup))
                .filter(draft -> containsDomain(draftDomains(draft), domain))
                .filter(draft -> matchesValue(draftStatus(draft), status))
                .sorted(draftComparator(sort))
                .toList();

        List<MappingDraft> pageDrafts = filtered.stream()
                .skip(offset)
                .limit(limit)
                .toList();
        MappingDraft selected = findDraft(filtered, selectedMappingId)
                .orElse(pageDrafts.isEmpty() ? null : pageDrafts.get(0));

        return SignalMetricMappingResponse.builder()
                .items(pageDrafts.stream().map(this::mapRow).toList())
                .filters(buildFilters(drafts))
                .selectedChain(selected == null ? null : mapSelectedChain(selected, values, runId))
                .pageMeta(SignalMetricMappingResponse.PageMetaDto.builder()
                        .offset(offset)
                        .limit(limit)
                        .returned(pageDrafts.size())
                        .total(filtered.size())
                        .hasMore(offset + pageDrafts.size() < filtered.size())
                        .build())
                .summary(buildSummary(drafts))
                .build();
    }

    private SignalMetricMappingResponse.SignalMetricMappingRowDto mapRow(MappingDraft draft) {
        return SignalMetricMappingResponse.SignalMetricMappingRowDto.builder()
                .mappingId(draft.mappingId())
                .rawSignals(draft.rawSignals().stream().map(this::mapSignal).toList())
                .transformation(mapTransformation(draft))
                .derivedSignal(draft.derivedSignal() == null ? null : mapSignal(draft.derivedSignal()))
                .formula(formula(draft))
                .finalMetric(mapMetric(draft.metric()))
                .metricGroup(mapGroup(draft.group()))
                .weight(weightRatio(weightPercent(draft)))
                .domains(draftDomains(draft))
                .hardGateImpact(mapHardGateImpact(draft, null, null))
                .status(draftStatus(draft))
                .build();
    }

    private SignalMetricMappingResponse.SelectedSignalMetricChainDto mapSelectedChain(
            MappingDraft draft,
            ResolvedValues resolvedValues,
            UUID runId
    ) {
        Map<String, BigDecimal> variables = new LinkedHashMap<>(resolvedValues.values());
        MetricFormulaEvaluator.FormulaEvaluationResult result = evaluateDraft(draft, variables);
        if (!result.hasValue()) {
            BigDecimal fallback = variables.get(metricOrDerivedCode(draft));
            if (fallback != null) {
                result = MetricFormulaEvaluator.FormulaEvaluationResult.calculated(fallback);
            }
        }

        BigDecimal value = result.value();
        List<SignalMetricMappingResponse.ThresholdBandDto> thresholdBands = thresholdBands(draft, value);
        SignalMetricMappingResponse.ScoreImpactDto scoreImpact = scoreImpact(draft, value);
        return SignalMetricMappingResponse.SelectedSignalMetricChainDto.builder()
                .mappingId(draft.mappingId())
                .chain(chainSteps(draft))
                .equation(formula(draft))
                .runExample(SignalMetricMappingResponse.RunExampleDto.builder()
                        .runId(runId == null ? resolvedValues.runId() : runId)
                        .parameters(parameters(draft, variables))
                        .value(value)
                        .unit(draft.metric().getUnit())
                        .missingReason(result.hasValue() ? null : result.missingReason())
                        .calculatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .build())
                .thresholdBands(thresholdBands)
                .scoreImpact(scoreImpact)
                .meaning(meaning(draft, value, scoreImpact))
                .recommendations(recommendations(draft, value, scoreImpact))
                .build();
    }

    private MetricFormulaEvaluator.FormulaEvaluationResult evaluateDraft(MappingDraft draft, Map<String, BigDecimal> variables) {
        AgentOpsRawSignal formulaSignal = draft.derivedSignal() == null ? draft.rawSignals().stream().findFirst().orElse(null) : draft.derivedSignal();
        Map<String, Object> config = formulaSignal == null ? Map.of() : jsonService.toMap(formulaSignal.getFormulaConfig());
        if (config.isEmpty()) {
            config = jsonService.toMap(draft.metric().getFormulaConfig());
        }
        return formulaEvaluator.evaluateConfigured(formula(draft), config, variables);
    }

    private Mono<ResolvedValues> resolveRunValues(
            UUID runId,
            UUID projectId,
            String agentName,
            String agentLevel,
            Map<String, BigDecimal> signalValues,
            Map<String, BigDecimal> metricValues
    ) {
        Map<String, BigDecimal> explicit = new LinkedHashMap<>();
        if (signalValues != null) {
            signalValues.forEach((key, value) -> putValue(explicit, key, value));
        }
        if (metricValues != null) {
            metricValues.forEach((key, value) -> putValue(explicit, key, value));
        }
        if (runId == null) {
            return Mono.just(new ResolvedValues(null, explicit));
        }
        Instant end = Instant.now();
        Instant start = end.minusSeconds(RUN_LOOKBACK_DAYS * 24L * 60L * 60L);
        return runReadModelRepository.findRuns(start, end, projectId, 500)
                .filter(run -> runId.equals(run.id()))
                .filter(run -> agentName == null || agentName.isBlank() || agentName.equalsIgnoreCase(run.agentName()))
                .filter(run -> agentLevel == null || agentLevel.isBlank() || agentLevel.equalsIgnoreCase(run.agentLevel()))
                .next()
                .map(this::valuesFromRun)
                .defaultIfEmpty(new ResolvedValues(runId, Map.of()))
                .map(runValues -> {
                    Map<String, BigDecimal> merged = new LinkedHashMap<>(runValues.values());
                    explicit.forEach((key, value) -> putValue(merged, key, value));
                    return new ResolvedValues(runId, merged);
                });
    }

    private ResolvedValues valuesFromRun(AgentRunReadModel run) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        if (run.durationMs() != null) {
            putValue(values, "latency_ms", BigDecimal.valueOf(run.durationMs()));
            putValue(values, "latency_sec", BigDecimal.valueOf(run.durationMs()).divide(new BigDecimal("1000"), 6, RoundingMode.HALF_UP));
            putValue(values, "p95_latency_ms", BigDecimal.valueOf(run.durationMs()));
        }
        putValue(values, "prompt_tokens", run.inputTokens() == null ? null : BigDecimal.valueOf(run.inputTokens()));
        putValue(values, "completion_tokens", run.outputTokens() == null ? null : BigDecimal.valueOf(run.outputTokens()));
        putValue(values, "total_tokens", run.totalTokens() == null ? null : BigDecimal.valueOf(run.totalTokens()));
        putValue(values, "retry_count", run.retryCount() == null ? null : BigDecimal.valueOf(run.retryCount()));
        if (run.costUsd() != null) {
            putValue(values, "total_cost_usd", BigDecimal.valueOf(run.costUsd()));
            putValue(values, "cost_per_run_usd", BigDecimal.valueOf(run.costUsd()));
            putValue(values, "cost_per_run", BigDecimal.valueOf(run.costUsd()));
        }
        flattenJson(values, run.inputPayload());
        flattenJson(values, run.outputResult());
        return new ResolvedValues(run.id(), values);
    }

    private void flattenJson(Map<String, BigDecimal> values, Json json) {
        Map<String, Object> root = jsonService.read(json, MAP_TYPE, Map.of());
        flattenMap(values, root);
    }

    private void flattenMap(Map<String, BigDecimal> values, Map<?, ?> map) {
        if (map == null) {
            return;
        }
        map.forEach((key, value) -> {
            if (key == null) {
                return;
            }
            String code = key.toString();
            BigDecimal parsed = bigDecimalValue(value);
            if (parsed != null) {
                putValue(values, code, parsed);
                putValue(values, camelToSnake(code), parsed);
            } else if (value instanceof Map<?, ?> nested) {
                flattenMap(values, nested);
            } else if (value instanceof Boolean bool) {
                BigDecimal boolValue = bool ? BigDecimal.ONE : BigDecimal.ZERO;
                putValue(values, code, boolValue);
                putValue(values, camelToSnake(code), boolValue);
            }
        });
    }

    private SignalMetricMappingResponse.SignalMetricMappingFiltersDto buildFilters(List<MappingDraft> drafts) {
        return SignalMetricMappingResponse.SignalMetricMappingFiltersDto.builder()
                .metricGroups(facets(drafts.stream()
                        .map(draft -> draft.group() == null ? null : draft.group().getCode())
                        .filter(Objects::nonNull)
                        .toList()))
                .domains(facets(drafts.stream().flatMap(draft -> draftDomains(draft).stream()).toList()))
                .statuses(facets(drafts.stream().map(this::draftStatus).toList()))
                .build();
    }

    private SignalMetricMappingResponse.SummaryDto buildSummary(List<MappingDraft> drafts) {
        BigDecimal totalWeight = drafts.stream()
                .map(draft -> weightRatio(weightPercent(draft)))
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return SignalMetricMappingResponse.SummaryDto.builder()
                .totalMappings(drafts.size())
                .activeMappings(drafts.stream().filter(draft -> "active".equals(draftStatus(draft))).count())
                .hardGateMappings(drafts.stream().filter(this::isHardGate).count())
                .totalWeight(totalWeight.setScale(4, RoundingMode.HALF_UP))
                .build();
    }

    private List<SignalMetricMappingResponse.FacetCountDto> facets(List<String> values) {
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .entrySet()
                .stream()
                .map(entry -> SignalMetricMappingResponse.FacetCountDto.builder()
                        .value(entry.getKey())
                        .label(entry.getKey())
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private List<SignalMetricMappingResponse.ChainStepDto> chainSteps(MappingDraft draft) {
        List<SignalMetricMappingResponse.ChainStepDto> steps = new ArrayList<>();
        draft.rawSignals().forEach(signal -> steps.add(SignalMetricMappingResponse.ChainStepDto.builder()
                .type("raw_signal")
                .code(signal.getCode())
                .label(signal.getDisplayName())
                .build()));
        if (draft.derivedSignal() != null) {
            steps.add(SignalMetricMappingResponse.ChainStepDto.builder()
                    .type("derived_signal")
                    .code(draft.derivedSignal().getCode())
                    .label(draft.derivedSignal().getDisplayName())
                    .build());
        }
        steps.add(SignalMetricMappingResponse.ChainStepDto.builder()
                .type("final_metric")
                .code(draft.metric().getCode())
                .label(draft.metric().getName())
                .build());
        return List.copyOf(steps);
    }

    private Map<String, BigDecimal> parameters(MappingDraft draft, Map<String, BigDecimal> variables) {
        LinkedHashMap<String, BigDecimal> parameters = new LinkedHashMap<>();
        draft.rawSignals().forEach(signal -> parameters.put(signal.getCode(), variables.get(signal.getCode())));
        return parameters;
    }

    private SignalMetricMappingResponse.ScoreImpactDto scoreImpact(MappingDraft draft, BigDecimal value) {
        BigDecimal weight = weightRatio(weightPercent(draft));
        MetricScoreStatus status = metricStatus(draft, value);
        BigDecimal normalized = normalize(draft, value);
        BigDecimal contribution = normalized == null || weight == null
                ? null
                : normalized.multiply(weight).setScale(4, RoundingMode.HALF_UP);
        BigDecimal maxContribution = weight == null ? null : weight.setScale(4, RoundingMode.HALF_UP);
        BigDecimal loss = contribution == null || maxContribution == null
                ? null
                : maxContribution.subtract(contribution).max(BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);
        BigDecimal impactDelta = contribution == null || maxContribution == null
                ? null
                : contribution.subtract(maxContribution).setScale(4, RoundingMode.HALF_UP);
        return SignalMetricMappingResponse.ScoreImpactDto.builder()
                .weight(weight)
                .normalizedScore(normalized)
                .contribution(contribution)
                .maxContribution(maxContribution)
                .contributionLoss(loss)
                .impactDelta(impactDelta)
                .status(status.name())
                .build();
    }

    private BigDecimal normalize(MappingDraft draft, BigDecimal value) {
        if (value == null) {
            return null;
        }
        try {
            return normalizationService.normalize(
                    value,
                    minValue(draft),
                    passThreshold(draft),
                    failThreshold(draft),
                    direction(draft),
                    draft.metric().getNormalization()
            );
        } catch (RuntimeException ignored) {
            if (value.compareTo(BigDecimal.ZERO) < 0) {
                return BigDecimal.ZERO;
            }
            if (value.compareTo(BigDecimal.ONE) > 0) {
                return BigDecimal.ONE;
            }
            return value.setScale(4, RoundingMode.HALF_UP);
        }
    }

    private List<SignalMetricMappingResponse.ThresholdBandDto> thresholdBands(MappingDraft draft, BigDecimal value) {
        List<SignalMetricMappingResponse.ThresholdBandDto> configured = configuredThresholdBands(draft, value);
        if (!configured.isEmpty()) {
            return configured;
        }
        BigDecimal pass = passThreshold(draft);
        BigDecimal warn = warnThreshold(draft);
        BigDecimal fail = failThreshold(draft);
        if (pass == null && warn == null && fail == null) {
            return List.of();
        }
        boolean lower = direction(draft) == MetricDirection.LOWER_IS_BETTER;
        return lower
                ? List.of(
                band("excellent", "Отлично", null, pass, "positive", BigDecimal.valueOf(100), false, value, lower),
                band("good", "Хорошо", pass, warn, "positive", BigDecimal.valueOf(50), false, value, lower),
                band("warning", "Требует внимания", warn, fail, "warning", BigDecimal.ZERO, false, value, lower),
                band("bad", "Плохо", fail, null, "negative", BigDecimal.valueOf(-100), isHardGate(draft), value, lower)
        )
                : List.of(
                band("bad", "Плохо", null, fail, "negative", BigDecimal.valueOf(-100), isHardGate(draft), value, lower),
                band("warning", "Требует внимания", fail, warn, "warning", BigDecimal.ZERO, false, value, lower),
                band("good", "Хорошо", warn, pass, "positive", BigDecimal.valueOf(50), false, value, lower),
                band("excellent", "Отлично", pass, null, "positive", BigDecimal.valueOf(100), false, value, lower)
        );
    }

    private List<SignalMetricMappingResponse.ThresholdBandDto> configuredThresholdBands(MappingDraft draft, BigDecimal value) {
        Map<String, Object> config = jsonService.toMap(draft.metric().getFormulaConfig());
        Object rawBands = config.get("thresholdBands");
        if (!(rawBands instanceof List<?>)) {
            return List.of();
        }
        return jsonService.read(jsonService.toJson(rawBands), MAP_LIST_TYPE, List.of())
                .stream()
                .map(raw -> {
                    BigDecimal min = bigDecimalValue(raw.get("minInclusive"));
                    BigDecimal max = bigDecimalValue(raw.get("maxInclusive"));
                    boolean lower = direction(draft) == MetricDirection.LOWER_IS_BETTER;
                    return band(
                            stringValue(raw.get("code"), "band"),
                            stringValue(raw.get("label"), stringValue(raw.get("code"), "Диапазон")),
                            min,
                            max,
                            stringValue(raw.get("level"), "neutral"),
                            bigDecimalValue(raw.get("scoreImpactPercent")),
                            Boolean.TRUE.equals(raw.get("hardGate")),
                            value,
                            lower
                    );
                })
                .toList();
    }

    private SignalMetricMappingResponse.ThresholdBandDto band(
            String code,
            String label,
            BigDecimal min,
            BigDecimal max,
            String level,
            BigDecimal scoreImpactPercent,
            boolean hardGate,
            BigDecimal value,
            boolean lowerIsBetter
    ) {
        boolean matched = value != null && matchesBand(value, min, max, lowerIsBetter);
        return SignalMetricMappingResponse.ThresholdBandDto.builder()
                .code(code)
                .label(label)
                .minInclusive(min)
                .maxInclusive(max)
                .level(level)
                .scoreImpactPercent(scoreImpactPercent)
                .hardGate(hardGate)
                .matched(matched)
                .build();
    }

    private boolean matchesBand(BigDecimal value, BigDecimal min, BigDecimal max, boolean lowerIsBetter) {
        boolean minOk = min == null || value.compareTo(min) >= 0;
        boolean maxOk = max == null || value.compareTo(max) <= 0;
        return minOk && maxOk;
    }

    private SignalMetricMappingResponse.HardGateImpactDto mapHardGateImpact(
            MappingDraft draft,
            BigDecimal value,
            MetricScoreStatus status
    ) {
        boolean hardGate = isHardGate(draft);
        Boolean passed = value == null ? null : !hardGate || status != MetricScoreStatus.FAIL;
        String level = hardGate ? "high" : (failThreshold(draft) != null ? "medium" : "low");
        return SignalMetricMappingResponse.HardGateImpactDto.builder()
                .level(level)
                .label(switch (level) {
                    case "high" -> "Высокое";
                    case "medium" -> "Среднее";
                    default -> "Низкое";
                })
                .hardGate(hardGate)
                .passed(passed)
                .effect(hardGate ? "Может провалить блокирующий порог" : (failThreshold(draft) != null ? "Снижает оценку" : "Поддерживает оценку"))
                .reason(value == null ? null : (Boolean.FALSE.equals(passed) ? "Блокирующий порог нарушен" : "Блокирующий порог не нарушен"))
                .build();
    }

    private MetricScoreStatus metricStatus(MappingDraft draft, BigDecimal value) {
        ScoringMetricRule rule = scoringRule(draft);
        if (value == null) {
            return MetricScoreStatus.NO_DATA;
        }
        if (thresholdEvaluator.isFailing(rule, value)) {
            return MetricScoreStatus.FAIL;
        }
        if (thresholdEvaluator.isWarning(rule, value)) {
            return MetricScoreStatus.WARN;
        }
        return MetricScoreStatus.PASS;
    }

    private ScoringMetricRule scoringRule(MappingDraft draft) {
        if (draft.rule() != null) {
            return draft.rule();
        }
        AgentOpsMetricDefinition metric = draft.metric();
        return ScoringMetricRule.builder()
                .metricId(metric.getId())
                .metricCode(metric.getCode())
                .metricName(metric.getName())
                .groupId(metric.getGroupId())
                .groupCode(draft.group() == null ? null : draft.group().getCode())
                .groupName(draft.group() == null ? null : displayGroupName(draft.group()))
                .unit(metric.getUnit())
                .direction(direction(draft))
                .weightPercent(BigDecimal.ZERO)
                .minValue(BigDecimal.ZERO)
                .targetValue(metric.getPassThreshold())
                .warnThreshold(metric.getWarnThreshold())
                .failThreshold(metric.getFailThreshold())
                .aggregation(metric.getDefaultAggregation())
                .normalization(metric.getNormalization())
                .hardGate(metric.isDefaultHardGate())
                .build();
    }

    private SignalMetricMappingResponse.SignalNodeDto mapSignal(AgentOpsRawSignal signal) {
        return SignalMetricMappingResponse.SignalNodeDto.builder()
                .id(signal.getId())
                .code(signal.getCode())
                .displayName(signal.getDisplayName())
                .signalType(signalType(signal))
                .dataType(signal.getDataType())
                .unit(signal.getUnit())
                .status(statusOf(signal.getStatus(), true))
                .build();
    }

    private SignalMetricMappingResponse.MetricNodeDto mapMetric(AgentOpsMetricDefinition metric) {
        return SignalMetricMappingResponse.MetricNodeDto.builder()
                .id(metric.getId())
                .code(metric.getCode())
                .name(metric.getName())
                .description(metric.getDescription())
                .unit(metric.getUnit())
                .direction(metric.getDirection())
                .status(statusOf(metric.getStatus(), metric.isActive()))
                .build();
    }

    private SignalMetricMappingResponse.MetricGroupDto mapGroup(AgentOpsMetricGroup group) {
        if (group == null) {
            return null;
        }
        return SignalMetricMappingResponse.MetricGroupDto.builder()
                .id(group.getId())
                .code(group.getCode())
                .name(displayGroupName(group))
                .color(group.getColor())
                .icon(group.getIcon())
                .build();
    }

    private SignalMetricMappingResponse.TransformationDto mapTransformation(MappingDraft draft) {
        Map<String, Object> config = draft.derivedSignal() == null
                ? jsonService.toMap(draft.metric().getFormulaConfig())
                : jsonService.toMap(draft.derivedSignal().getFormulaConfig());
        String operator = stringValue(config.get("operator"), inferOperator(formula(draft)));
        return SignalMetricMappingResponse.TransformationDto.builder()
                .type(operator)
                .label(transformationLabel(operator))
                .operator(operator)
                .inputCodes(draft.rawSignals().stream().map(AgentOpsRawSignal::getCode).toList())
                .build();
    }

    private String transformationLabel(String operator) {
        return switch (operator == null ? "" : operator.toLowerCase(Locale.ROOT)) {
            case "divide", "ratio", "rate" -> "Деление";
            case "percentage", "percent" -> "Деление x100";
            case "percentile", "p95", "p99", "p50" -> "Перцентиль";
            case "stddev", "standard_deviation" -> "Станд. откл.";
            case "sum" -> "Сумма";
            case "cost" -> "Сумма x цена";
            default -> "Формула";
        };
    }

    private String meaning(MappingDraft draft, BigDecimal value, SignalMetricMappingResponse.ScoreImpactDto scoreImpact) {
        if (value == null) {
            return "Для выбранной цепочки не хватает данных, поэтому влияние на итоговый балл не рассчитано.";
        }
        MetricScoreStatus status = MetricScoreStatus.valueOf(scoreImpact.status());
        if (status == MetricScoreStatus.FAIL && isHardGate(draft)) {
            return "Значение попало в критический диапазон и может заблокировать прохождение контроля качества.";
        }
        if (status == MetricScoreStatus.FAIL || status == MetricScoreStatus.WARN) {
            return "Значение находится в зоне риска и снижает вклад метрики в итоговый балл.";
        }
        return "Значение находится в допустимом диапазоне и поддерживает итоговую оценку.";
    }

    private List<String> recommendations(
            MappingDraft draft,
            BigDecimal value,
            SignalMetricMappingResponse.ScoreImpactDto scoreImpact
    ) {
        Map<String, Object> config = jsonService.toMap(draft.metric().getFormulaConfig());
        List<String> configured = jsonService.read(jsonService.toJson(config.getOrDefault("recommendations", List.of())), STRING_LIST_TYPE, List.of());
        if (!configured.isEmpty()) {
            return configured;
        }
        List<String> result = new ArrayList<>();
        String metricName = displayName(draft.metric().getName(), draft.metric().getCode());
        MetricScoreStatus status = scoreImpact == null || scoreImpact.status() == null
                ? MetricScoreStatus.NO_DATA
                : MetricScoreStatus.valueOf(scoreImpact.status());

        if (value == null || status == MetricScoreStatus.NO_DATA) {
            result.add("Передать фактическое значение для метрики «" + metricName + "» или подключить источник сигнала к последнему запуску.");
            result.add("Проверить, что формула и связи сырого сигнала сохранены в каталоге метрик.");
            return result;
        }
        if (status == MetricScoreStatus.FAIL || status == MetricScoreStatus.WARN) {
            result.add("Проверить источники сигнала: " + draft.rawSignals().stream()
                    .map(AgentOpsRawSignal::getCode)
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining(", "))
                    + ".");
            String thresholdText = thresholdText(draft);
            if (!thresholdText.isBlank()) {
                result.add("Сверить значение " + value.stripTrailingZeros().toPlainString() + " с порогами метрики «" + metricName + "»: " + thresholdText + ".");
            }
            if (isHardGate(draft)) {
                result.add("Разобрать нарушение блокирующего порога до пересчета итогового scorecard.");
            }
        }
        return result;
    }

    private String thresholdText(MappingDraft draft) {
        List<String> parts = new ArrayList<>();
        BigDecimal fail = failThreshold(draft);
        BigDecimal warn = warnThreshold(draft);
        BigDecimal pass = passThreshold(draft);
        if (fail != null) {
            parts.add("fail=" + fail.stripTrailingZeros().toPlainString());
        }
        if (warn != null) {
            parts.add("warn=" + warn.stripTrailingZeros().toPlainString());
        }
        if (pass != null) {
            parts.add("pass=" + pass.stripTrailingZeros().toPlainString());
        }
        return String.join(", ", parts);
    }

    private String displayName(String name, String fallback) {
        if (name != null && !name.isBlank()) {
            return name;
        }
        return fallback == null || fallback.isBlank() ? "метрика" : fallback;
    }

    private Comparator<MappingDraft> draftComparator(String sort) {
        String value = sort == null || sort.isBlank() ? "metric" : sort.toLowerCase(Locale.ROOT);
        Comparator<MappingDraft> comparator = switch (value) {
            case "weight" -> Comparator.comparing(draft -> weightRatio(weightPercent(draft)), Comparator.nullsLast(Comparator.naturalOrder()));
            case "status" -> Comparator.comparing(this::draftStatus);
            case "group" -> Comparator.comparing(draft -> draft.group() == null ? "" : draft.group().getCode());
            default -> Comparator.comparing(draft -> draft.metric().getCode(), Comparator.nullsLast(String::compareToIgnoreCase));
        };
        return comparator.thenComparing(MappingDraft::mappingId);
    }

    private boolean matchesQuery(MappingDraft draft, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        return containsText(draft.mappingId(), normalized)
                || containsText(formula(draft), normalized)
                || draft.rawSignals().stream().anyMatch(signal -> containsText(signal.getCode(), normalized) || containsText(signal.getDisplayName(), normalized))
                || (draft.derivedSignal() != null && (containsText(draft.derivedSignal().getCode(), normalized) || containsText(draft.derivedSignal().getDisplayName(), normalized)))
                || containsText(draft.metric().getCode(), normalized)
                || containsText(draft.metric().getName(), normalized)
                || (draft.group() != null && (containsText(draft.group().getCode(), normalized) || containsText(displayGroupName(draft.group()), normalized)));
    }

    private boolean matchesGroup(MappingDraft draft, String metricGroup) {
        if (metricGroup == null || metricGroup.isBlank() || "all".equalsIgnoreCase(metricGroup)) {
            return true;
        }
        return draft.group() != null
                && (metricGroup.equalsIgnoreCase(draft.group().getCode()) || metricGroup.equalsIgnoreCase(displayGroupName(draft.group())));
    }

    private boolean containsDomain(List<String> domains, String domain) {
        if (domain == null || domain.isBlank() || "all".equalsIgnoreCase(domain)) {
            return true;
        }
        return domains.stream().anyMatch(item -> domain.equalsIgnoreCase(item));
    }

    private boolean matchesValue(String actual, String expected) {
        if (expected == null || expected.isBlank() || "all".equalsIgnoreCase(expected)) {
            return true;
        }
        return expected.equalsIgnoreCase(actual);
    }

    private java.util.Optional<MappingDraft> findDraft(List<MappingDraft> drafts, String mappingId) {
        if (mappingId == null || mappingId.isBlank()) {
            return java.util.Optional.empty();
        }
        return drafts.stream()
                .filter(draft -> mappingId.equalsIgnoreCase(draft.mappingId()))
                .findFirst();
    }

    private List<AgentOpsRawSignal> sourceSignals(AgentOpsRawSignal signal, Map<String, AgentOpsRawSignal> signalsByCode) {
        List<AgentOpsRawSignal> sources = jsonService.toStringList(signal.getSourceSignalCodes()).stream()
                .map(code -> signalsByCode.get(normalize(code)))
                .filter(Objects::nonNull)
                .toList();
        return sources.isEmpty() ? List.of(signal) : sources;
    }

    private String formula(MappingDraft draft) {
        if (draft.derivedSignal() != null && draft.derivedSignal().getFormula() != null && !draft.derivedSignal().getFormula().isBlank()) {
            return draft.derivedSignal().getFormula();
        }
        if (draft.metric().getFormula() != null && !draft.metric().getFormula().isBlank()) {
            return draft.metric().getFormula();
        }
        return draft.metric().getCode();
    }

    private String metricOrDerivedCode(MappingDraft draft) {
        return draft.derivedSignal() == null ? draft.metric().getCode() : draft.derivedSignal().getCode();
    }

    private List<String> draftDomains(MappingDraft draft) {
        LinkedHashMap<String, String> domains = new LinkedHashMap<>();
        draft.rawSignals().forEach(signal -> jsonService.toStringList(signal.getDomains()).forEach(domain -> domains.putIfAbsent(domain, domain)));
        if (draft.derivedSignal() != null) {
            jsonService.toStringList(draft.derivedSignal().getDomains()).forEach(domain -> domains.putIfAbsent(domain, domain));
        }
        jsonService.toStringList(draft.metric().getDomains()).forEach(domain -> domains.putIfAbsent(domain, domain));
        return List.copyOf(domains.values());
    }

    private String draftStatus(MappingDraft draft) {
        boolean active = statusOf(draft.metric().getStatus(), draft.metric().isActive()).equals("active");
        active = active && draft.rawSignals().stream().allMatch(signal -> "active".equals(statusOf(signal.getStatus(), true)));
        if (draft.derivedSignal() != null) {
            active = active && "active".equals(statusOf(draft.derivedSignal().getStatus(), true));
        }
        return active ? "active" : "inactive";
    }

    private boolean isDerived(AgentOpsRawSignal signal) {
        return "derived".equalsIgnoreCase(signalType(signal));
    }

    private String signalType(AgentOpsRawSignal signal) {
        return signal.getSignalType() == null || signal.getSignalType().isBlank() ? "raw" : signal.getSignalType().toLowerCase(Locale.ROOT);
    }

    private boolean isHardGate(MappingDraft draft) {
        return draft.rule() == null ? draft.metric().isDefaultHardGate() : draft.rule().hardGate();
    }

    private BigDecimal weightPercent(MappingDraft draft) {
        return draft.rule() == null ? BigDecimal.ZERO : draft.rule().weightPercent();
    }

    private BigDecimal weightRatio(BigDecimal weightPercent) {
        if (weightPercent == null) {
            return null;
        }
        BigDecimal value = weightPercent.compareTo(BigDecimal.ONE) > 0
                ? weightPercent.divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP)
                : weightPercent;
        return value.setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal minValue(MappingDraft draft) {
        return draft.rule() == null ? BigDecimal.ZERO : draft.rule().minValue();
    }

    private BigDecimal passThreshold(MappingDraft draft) {
        return draft.rule() == null ? draft.metric().getPassThreshold() : draft.rule().targetValue();
    }

    private BigDecimal warnThreshold(MappingDraft draft) {
        return draft.rule() == null ? draft.metric().getWarnThreshold() : draft.rule().warnThreshold();
    }

    private BigDecimal failThreshold(MappingDraft draft) {
        return draft.rule() == null ? draft.metric().getFailThreshold() : draft.rule().failThreshold();
    }

    private MetricDirection direction(MappingDraft draft) {
        return MetricDirection.fromCode(draft.metric().getDirection());
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        if (group.getDisplayNameEn() != null && !group.getDisplayNameEn().isBlank()) {
            return group.getDisplayNameEn();
        }
        return group.getName();
    }

    private String statusOf(String status, boolean active) {
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toLowerCase(Locale.ROOT);
            return "archived".equals(normalized) || "inactive".equals(normalized) ? "inactive" : normalized;
        }
        return active ? "active" : "inactive";
    }

    private String inferOperator(String formula) {
        if (formula == null) {
            return "formula";
        }
        String normalized = formula.toLowerCase(Locale.ROOT);
        if (normalized.contains("p95") || normalized.contains("percentile")) {
            return "percentile";
        }
        if (normalized.contains("stddev") || normalized.contains("std") || normalized.contains("σ")) {
            return "stddev";
        }
        if (normalized.contains("* 100") || normalized.contains("x100")) {
            return "percentage";
        }
        if (normalized.contains("/")) {
            return "divide";
        }
        if (normalized.contains("+")) {
            return "sum";
        }
        return "formula";
    }

    private String mappingId(String signalCode, String metricCode) {
        return normalize(signalCode) + "__" + normalize(metricCode);
    }

    private String coverageKey(UUID metricId, String signalCode) {
        return metricId + "::" + normalize(signalCode);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean containsText(String value, String normalizedQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    private void putValue(Map<String, BigDecimal> values, String key, BigDecimal value) {
        if (key == null || key.isBlank() || value == null) {
            return;
        }
        values.put(key, value);
        values.putIfAbsent(key.toLowerCase(Locale.ROOT), value);
    }

    private BigDecimal bigDecimalValue(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text) {
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String stringValue(Object value, String fallback) {
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private String camelToSnake(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return value.replaceAll("([a-z])([A-Z])", "$1_$2").replace('-', '_').toLowerCase(Locale.ROOT);
    }

    private record MappingDraft(
            String mappingId,
            List<AgentOpsRawSignal> rawSignals,
            AgentOpsRawSignal derivedSignal,
            AgentOpsMetricDefinition metric,
            AgentOpsMetricGroup group,
            ScoringMetricRule rule,
            AgentOpsRawSignalMetricLink link
    ) {
    }

    private record ResolvedValues(
            UUID runId,
            Map<String, BigDecimal> values
    ) {
    }

    public static class SignalMetricMappingNotFoundException extends RuntimeException {

        public SignalMetricMappingNotFoundException(String mappingId) {
            super("Маппинг сигнала к метрике не найден: " + mappingId);
        }
    }
}
