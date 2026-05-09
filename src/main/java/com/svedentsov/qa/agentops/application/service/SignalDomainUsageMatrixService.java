package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.SignalDomainUsageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.request.SignalDomainUsageUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalDomainUsageMatrixResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDomainLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDomainLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.signalusage.entity.AgentOpsSignalDomain;
import com.svedentsov.qa.agentops.domain.signalusage.entity.AgentOpsSignalDomainUsageRule;
import com.svedentsov.qa.agentops.domain.signalusage.repository.AgentOpsSignalDomainRepository;
import com.svedentsov.qa.agentops.domain.signalusage.repository.AgentOpsSignalDomainUsageRuleRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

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
public class SignalDomainUsageMatrixService {

    private static final Set<String> VALID_STATUSES = Set.of(
            "REQUIRED", "OPTIONAL", "HARD_GATE_SOURCE", "INHERITED", "OVERRIDDEN", "NOT_USED"
    );

    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricDomainLinkRepository metricDomainLinkRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository metricRuleRepository;
    private final AgentOpsSignalDomainRepository domainRepository;
    private final AgentOpsSignalDomainUsageRuleRepository usageRuleRepository;
    private final AgentOpsSignalSourceRepository signalSourceRepository;
    private final SignalDomainUsageValidationService validationService;
    private final AgentOpsAuditService auditService;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<SignalDomainUsageMatrixResponse> getMatrix(SignalDomainUsageMatrixQuery query) {
        SignalDomainUsageMatrixQuery safeQuery = query == null ? SignalDomainUsageMatrixQuery.builder().build() : query;
        return Mono.zip(
                        rawSignalRepository.findAllByOrderByCodeAsc().collectList(),
                        signalMetricLinkRepository.findAll().collectList(),
                        metricDefinitionRepository.findAllByOrderByCodeAsc().collectList(),
                        metricDomainLinkRepository.findAll().collectList(),
                        metricRuleRepository.findAll().collectList(),
                        domainRepository.findByActiveTrueOrderBySortOrderAscCodeAsc().collectList(),
                        usageRuleRepository.findAll().collectList(),
                        signalSourceRepository.findByActiveTrueOrderByCodeAsc().collectList()
                )
                .map(tuple -> buildResponse(
                        safeQuery,
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4(),
                        tuple.getT5(),
                        tuple.getT6(),
                        tuple.getT7(),
                        tuple.getT8()
                ));
    }

    public Mono<SignalDomainUsageMatrixResponse.CellDto> updateCell(SignalDomainUsageUpdateRequest request) {
        SignalDomainUsageUpdateRequest safeRequest = request == null ? SignalDomainUsageUpdateRequest.builder().build() : request;
        String signalCode = requireText(safeRequest.signalCode(), "signalCode");
        String domainCode = normalizeCode(requireText(safeRequest.domainCode(), "domainCode"));
        String usageStatus = normalizeStatus(requireText(safeRequest.usageStatus(), "usageStatus"));

        return actorResolver.resolve(safeRequest.changedBy())
                .flatMap(actor -> Mono.zip(
                                rawSignalRepository.findByCode(signalCode).switchIfEmpty(Mono.error(new IllegalArgumentException("Signal not found: " + signalCode))),
                                domainRepository.findByCode(domainCode).switchIfEmpty(Mono.error(new IllegalArgumentException("Domain not found: " + domainCode)))
                        )
                        .flatMap(tuple -> usageRuleRepository.findBySignalIdAndDomainCode(tuple.getT1().getId(), domainCode)
                                .defaultIfEmpty(AgentOpsSignalDomainUsageRule.builder()
                                        .signalId(tuple.getT1().getId())
                                        .domainCode(domainCode)
                                        .build())
                                .flatMap(rule -> {
                                    rule.setUsageStatus(usageStatus);
                                    rule.setPriority(safeRequest.priority() == null ? 100 : safeRequest.priority());
                                    rule.setOverrideReason(trimToNull(safeRequest.overrideReason()));
                                    rule.setChangedBy(actor);
                                    rule.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                                    return usageRuleRepository.save(rule)
                                            .flatMap(saved -> auditService.record(
                                                            null,
                                                            "signal_domain_usage_rule",
                                                            tuple.getT1().getId(),
                                                            "signal_domain_usage_updated",
                                                            actor,
                                                            Map.of(
                                                                    "signalCode", tuple.getT1().getCode(),
                                                                    "domainCode", domainCode,
                                                                    "usageStatus", usageStatus,
                                                                    "overrideReason", Objects.toString(saved.getOverrideReason(), "")
                                                            )
                                                    )
                                                    .thenReturn(toUpdatedCell(tuple.getT1(), saved)));
                                })));
    }

    private SignalDomainUsageMatrixResponse buildResponse(
            SignalDomainUsageMatrixQuery query,
            List<AgentOpsRawSignal> signals,
            List<AgentOpsRawSignalMetricLink> links,
            List<AgentOpsMetricDefinition> metrics,
            List<AgentOpsMetricDomainLink> domainLinks,
            List<AgentOpsEvaluationModelMetricRule> metricRules,
            List<AgentOpsSignalDomain> storedDomains,
            List<AgentOpsSignalDomainUsageRule> usageRules,
            List<AgentOpsSignalSource> sources
    ) {
        List<SignalDomainUsageMatrixResponse.DomainDto> domains = buildDomains(storedDomains, signals, metrics, domainLinks);
        Map<UUID, AgentOpsMetricDefinition> metricById = metrics.stream()
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getId, Function.identity(), (left, right) -> left));
        Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal = links.stream()
                .collect(Collectors.groupingBy(AgentOpsRawSignalMetricLink::getSignalId));
        Map<UUID, List<AgentOpsMetricDomainLink>> domainLinksByMetric = domainLinks.stream()
                .collect(Collectors.groupingBy(AgentOpsMetricDomainLink::getMetricId));
        Map<UUID, List<AgentOpsEvaluationModelMetricRule>> rulesByMetric = metricRules.stream()
                .filter(AgentOpsEvaluationModelMetricRule::isIncluded)
                .collect(Collectors.groupingBy(AgentOpsEvaluationModelMetricRule::getMetricId));
        Map<UUID, Map<String, AgentOpsSignalDomainUsageRule>> explicitRules = usageRules.stream()
                .collect(Collectors.groupingBy(
                        AgentOpsSignalDomainUsageRule::getSignalId,
                        Collectors.toMap(rule -> normalizeCode(rule.getDomainCode()), Function.identity(), (left, right) -> left)
                ));
        Map<UUID, AgentOpsSignalSource> sourceById = sources.stream()
                .collect(Collectors.toMap(AgentOpsSignalSource::getId, Function.identity(), (left, right) -> left));

        List<SignalDomainUsageMatrixResponse.RowDto> allRows = signals.stream()
                .map(signal -> buildRow(signal, domains, linksBySignal, metricById, domainLinksByMetric, rulesByMetric, explicitRules, sourceById))
                .filter(row -> matches(row, query))
                .toList();
        List<SignalDomainUsageMatrixResponse.InconsistencyDto> inconsistencies = validationService.validate(allRows, domains);
        Map<String, List<String>> issueCodesByCell = inconsistencies.stream()
                .collect(Collectors.groupingBy(
                        issue -> cellKey(issue.signalCode(), issue.domainCode()),
                        Collectors.mapping(SignalDomainUsageMatrixResponse.InconsistencyDto::code, Collectors.toList())
                ));
        List<SignalDomainUsageMatrixResponse.RowDto> rowsWithIssues = allRows.stream()
                .map(row -> attachIssues(row, issueCodesByCell))
                .filter(row -> !Boolean.TRUE.equals(query.differencesOnly()) || row.cells().stream().anyMatch(cell -> cell.overridden() || !cell.inconsistencyCodes().isEmpty()))
                .toList();
        String selectedDomainCode = normalizeCode(firstNonBlank(query.domain(), domains.isEmpty() ? null : domains.get(0).code()));

        return SignalDomainUsageMatrixResponse.builder()
                .summary(buildSummary(rowsWithIssues, domains, inconsistencies))
                .filters(buildFilters(signals, sources, domains))
                .domains(domains)
                .rows(rowsWithIssues)
                .selectedDomain(buildPanel(selectedDomainCode, domains, rowsWithIssues, inconsistencies))
                .build();
    }

    private SignalDomainUsageMatrixResponse.RowDto buildRow(
            AgentOpsRawSignal signal,
            List<SignalDomainUsageMatrixResponse.DomainDto> domains,
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal,
            Map<UUID, AgentOpsMetricDefinition> metricById,
            Map<UUID, List<AgentOpsMetricDomainLink>> domainLinksByMetric,
            Map<UUID, List<AgentOpsEvaluationModelMetricRule>> rulesByMetric,
            Map<UUID, Map<String, AgentOpsSignalDomainUsageRule>> explicitRules,
            Map<UUID, AgentOpsSignalSource> sourceById
    ) {
        List<AgentOpsRawSignalMetricLink> signalLinks = linksBySignal.getOrDefault(signal.getId(), List.of());
        List<AgentOpsMetricDefinition> linkedMetrics = signalLinks.stream()
                .map(link -> metricById.get(link.getMetricId()))
                .filter(Objects::nonNull)
                .toList();
        Set<UUID> metricIds = linkedMetrics.stream().map(AgentOpsMetricDefinition::getId).collect(Collectors.toSet());
        Set<String> metricCodes = linkedMetrics.stream().map(AgentOpsMetricDefinition::getCode).collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> signalDomainCodes = jsonList(signal.getDomains()).stream().map(this::normalizeDomainValue).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, AgentOpsSignalDomainUsageRule> rulesByDomain = explicitRules.getOrDefault(signal.getId(), Map.of());
        List<SignalDomainUsageMatrixResponse.CellDto> baseCells = domains.stream()
                .map(domain -> buildCell(signal, domain, metricIds, metricCodes, signalDomainCodes, domainLinksByMetric, rulesByMetric, rulesByDomain))
                .toList();
        List<SignalDomainUsageMatrixResponse.CellDto> inheritedCells = applyInheritance(baseCells, domains);
        AgentOpsSignalSource source = sourceById.get(signal.getSourceId());
        return SignalDomainUsageMatrixResponse.RowDto.builder()
                .signalId(signal.getId().toString())
                .signalCode(signal.getCode())
                .displayName(firstNonBlank(signal.getDisplayName(), signal.getCode()))
                .category(signal.getCategory())
                .signalType(signal.getSignalType())
                .source(source == null ? null : firstNonBlank(source.getCode(), source.getName()))
                .required(signal.isRequired())
                .metricCodes(List.copyOf(metricCodes))
                .cells(inheritedCells)
                .build();
    }

    private SignalDomainUsageMatrixResponse.CellDto buildCell(
            AgentOpsRawSignal signal,
            SignalDomainUsageMatrixResponse.DomainDto domain,
            Set<UUID> metricIds,
            Set<String> metricCodes,
            Set<String> signalDomainCodes,
            Map<UUID, List<AgentOpsMetricDomainLink>> domainLinksByMetric,
            Map<UUID, List<AgentOpsEvaluationModelMetricRule>> rulesByMetric,
            Map<String, AgentOpsSignalDomainUsageRule> rulesByDomain
    ) {
        String domainCode = normalizeCode(domain.code());
        AgentOpsSignalDomainUsageRule explicit = rulesByDomain.get(domainCode);
        boolean metricDomainLinked = metricIds.stream()
                .flatMap(metricId -> domainLinksByMetric.getOrDefault(metricId, List.of()).stream())
                .anyMatch(link -> domainCode.equals(normalizeDomainValue(link.getDomainCode())) || domainCode.equals(normalizeDomainValue(link.getDomainName())));
        boolean signalDomainLinked = signalDomainCodes.contains(domainCode);
        boolean linkedToDomain = metricDomainLinked || signalDomainLinked;
        boolean hardGateMetric = metricIds.stream()
                .flatMap(metricId -> rulesByMetric.getOrDefault(metricId, List.of()).stream())
                .anyMatch(AgentOpsEvaluationModelMetricRule::isHardGate);
        boolean hardGate = hardGateMetric && metricDomainLinked;
        String computed = computeStatus(signal.isRequired(), hardGate, linkedToDomain);
        String status = explicit == null ? computed : explicit.getUsageStatus();
        if ("HARD_GATE_SOURCE".equals(status)) {
            hardGate = true;
        }
        return SignalDomainUsageMatrixResponse.CellDto.builder()
                .signalCode(signal.getCode())
                .domainCode(domainCode)
                .usageStatus(status)
                .computedStatus(computed)
                .explicitStatus(explicit == null ? null : explicit.getUsageStatus())
                .inherited(false)
                .overridden(explicit != null && !Objects.equals(explicit.getUsageStatus(), computed))
                .hardGate(hardGate)
                .editable(true)
                .overrideReason(explicit == null ? null : explicit.getOverrideReason())
                .changedBy(explicit == null ? null : explicit.getChangedBy())
                .updatedAt(explicit == null ? null : explicit.getUpdatedAt())
                .metricCodes(List.copyOf(metricCodes))
                .inconsistencyCodes(List.of())
                .build();
    }

    private List<SignalDomainUsageMatrixResponse.CellDto> applyInheritance(
            List<SignalDomainUsageMatrixResponse.CellDto> cells,
            List<SignalDomainUsageMatrixResponse.DomainDto> domains
    ) {
        Map<String, SignalDomainUsageMatrixResponse.CellDto> byDomain = cells.stream()
                .collect(Collectors.toMap(SignalDomainUsageMatrixResponse.CellDto::domainCode, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, SignalDomainUsageMatrixResponse.DomainDto> domainByCode = domains.stream()
                .collect(Collectors.toMap(SignalDomainUsageMatrixResponse.DomainDto::code, Function.identity(), (left, right) -> left));
        List<SignalDomainUsageMatrixResponse.CellDto> result = new ArrayList<>();
        for (SignalDomainUsageMatrixResponse.CellDto cell : cells) {
            SignalDomainUsageMatrixResponse.DomainDto domain = domainByCode.get(cell.domainCode());
            SignalDomainUsageMatrixResponse.CellDto parent = domain == null || domain.parentDomainCode() == null
                    ? null
                    : byDomain.get(domain.parentDomainCode());
            if (cell.explicitStatus() == null && parent != null && isInheritable(parent.usageStatus()) && "NOT_USED".equals(cell.usageStatus())) {
                result.add(copyCell(cell, "INHERITED", cell.computedStatus(), null, true, false, cell.inconsistencyCodes()));
            } else {
                result.add(cell);
            }
        }
        return result;
    }

    private SignalDomainUsageMatrixResponse.RowDto attachIssues(
            SignalDomainUsageMatrixResponse.RowDto row,
            Map<String, List<String>> issueCodesByCell
    ) {
        List<SignalDomainUsageMatrixResponse.CellDto> cells = row.cells().stream()
                .map(cell -> copyCell(
                        cell,
                        cell.usageStatus(),
                        cell.computedStatus(),
                        cell.explicitStatus(),
                        cell.inherited(),
                        cell.overridden(),
                        issueCodesByCell.getOrDefault(cellKey(cell.signalCode(), cell.domainCode()), List.of())
                ))
                .toList();
        return SignalDomainUsageMatrixResponse.RowDto.builder()
                .signalId(row.signalId())
                .signalCode(row.signalCode())
                .displayName(row.displayName())
                .category(row.category())
                .signalType(row.signalType())
                .source(row.source())
                .required(row.required())
                .metricCodes(row.metricCodes())
                .cells(cells)
                .build();
    }

    private SignalDomainUsageMatrixResponse.CellDto copyCell(
            SignalDomainUsageMatrixResponse.CellDto cell,
            String usageStatus,
            String computedStatus,
            String explicitStatus,
            boolean inherited,
            boolean overridden,
            List<String> inconsistencyCodes
    ) {
        return SignalDomainUsageMatrixResponse.CellDto.builder()
                .signalCode(cell.signalCode())
                .domainCode(cell.domainCode())
                .usageStatus(usageStatus)
                .computedStatus(computedStatus)
                .explicitStatus(explicitStatus)
                .inherited(inherited)
                .overridden(overridden)
                .hardGate(cell.hardGate())
                .editable(cell.editable())
                .overrideReason(cell.overrideReason())
                .changedBy(cell.changedBy())
                .updatedAt(cell.updatedAt())
                .metricCodes(cell.metricCodes())
                .inconsistencyCodes(inconsistencyCodes)
                .build();
    }

    private boolean matches(SignalDomainUsageMatrixResponse.RowDto row, SignalDomainUsageMatrixQuery query) {
        String text = normalizeText(query.query());
        if (hasText(text) && !normalizeText(row.signalCode()).contains(text) && !normalizeText(row.displayName()).contains(text)) {
            return false;
        }
        if (hasText(query.signalType()) && !normalizeText(query.signalType()).equals(normalizeText(row.signalType()))) {
            return false;
        }
        if (hasText(query.source()) && !normalizeText(query.source()).equals(normalizeText(row.source()))) {
            return false;
        }
        if (hasText(query.status()) && row.cells().stream().noneMatch(cell -> normalizeText(query.status()).equals(normalizeText(cell.usageStatus())))) {
            return false;
        }
        if (hasText(query.domain())) {
            String domainCode = normalizeCode(query.domain());
            return row.cells().stream()
                    .filter(cell -> domainCode.equals(cell.domainCode()))
                    .anyMatch(cell -> !Set.of("NOT_USED").contains(cell.usageStatus()));
        }
        return true;
    }

    private SignalDomainUsageMatrixResponse.SummaryDto buildSummary(
            List<SignalDomainUsageMatrixResponse.RowDto> rows,
            List<SignalDomainUsageMatrixResponse.DomainDto> domains,
            List<SignalDomainUsageMatrixResponse.InconsistencyDto> inconsistencies
    ) {
        List<SignalDomainUsageMatrixResponse.CellDto> cells = rows.stream().flatMap(row -> row.cells().stream()).toList();
        return SignalDomainUsageMatrixResponse.SummaryDto.builder()
                .totalSignals(rows.size())
                .totalDomains(domains.size())
                .requiredCells(count(cells, "REQUIRED"))
                .optionalCells(count(cells, "OPTIONAL"))
                .hardGateCells(count(cells, "HARD_GATE_SOURCE"))
                .inheritedCells((int) cells.stream().filter(SignalDomainUsageMatrixResponse.CellDto::inherited).count())
                .overriddenCells((int) cells.stream().filter(SignalDomainUsageMatrixResponse.CellDto::overridden).count())
                .notUsedCells(count(cells, "NOT_USED"))
                .inconsistencyCount(inconsistencies.size())
                .updatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private SignalDomainUsageMatrixResponse.FiltersDto buildFilters(
            List<AgentOpsRawSignal> signals,
            List<AgentOpsSignalSource> sources,
            List<SignalDomainUsageMatrixResponse.DomainDto> domains
    ) {
        return SignalDomainUsageMatrixResponse.FiltersDto.builder()
                .signalTypes(distinctSorted(signals.stream().map(AgentOpsRawSignal::getSignalType).toList()))
                .statuses(VALID_STATUSES.stream().sorted().toList())
                .sources(distinctSorted(sources.stream().map(AgentOpsSignalSource::getCode).toList()))
                .domains(domains.stream().map(SignalDomainUsageMatrixResponse.DomainDto::code).toList())
                .build();
    }

    private SignalDomainUsageMatrixResponse.DomainPanelDto buildPanel(
            String selectedDomainCode,
            List<SignalDomainUsageMatrixResponse.DomainDto> domains,
            List<SignalDomainUsageMatrixResponse.RowDto> rows,
            List<SignalDomainUsageMatrixResponse.InconsistencyDto> inconsistencies
    ) {
        SignalDomainUsageMatrixResponse.DomainDto domain = domains.stream()
                .filter(item -> item.code().equals(selectedDomainCode))
                .findFirst()
                .orElse(domains.isEmpty() ? null : domains.get(0));
        String domainCode = domain == null ? selectedDomainCode : domain.code();
        List<SignalDomainUsageMatrixResponse.CriticalSignalDto> criticalSignals = rows.stream()
                .map(row -> row.cells().stream().filter(cell -> domainCode.equals(cell.domainCode())).findFirst()
                        .filter(cell -> Set.of("REQUIRED", "HARD_GATE_SOURCE", "INHERITED", "OVERRIDDEN").contains(cell.usageStatus()))
                        .map(cell -> SignalDomainUsageMatrixResponse.CriticalSignalDto.builder()
                                .signalCode(row.signalCode())
                                .displayName(row.displayName())
                                .usageStatus(cell.usageStatus())
                                .metricCodes(cell.metricCodes())
                                .build())
                        .orElse(null))
                .filter(Objects::nonNull)
                .toList();
        int hardGateSignals = (int) rows.stream()
                .flatMap(row -> row.cells().stream())
                .filter(cell -> domainCode.equals(cell.domainCode()) && "HARD_GATE_SOURCE".equals(cell.usageStatus()))
                .count();
        int overrides = (int) rows.stream()
                .flatMap(row -> row.cells().stream())
                .filter(cell -> domainCode.equals(cell.domainCode()) && cell.overridden())
                .count();
        return SignalDomainUsageMatrixResponse.DomainPanelDto.builder()
                .domain(domain)
                .evaluationModel(null)
                .hardGateSignals(hardGateSignals)
                .parentDomainCode(domain == null ? null : domain.parentDomainCode())
                .overrideCount(overrides)
                .criticalSignals(criticalSignals)
                .inconsistencies(inconsistencies.stream().filter(issue -> domainCode.equals(issue.domainCode())).toList())
                .build();
    }

    private List<SignalDomainUsageMatrixResponse.DomainDto> buildDomains(
            List<AgentOpsSignalDomain> storedDomains,
            List<AgentOpsRawSignal> signals,
            List<AgentOpsMetricDefinition> metrics,
            List<AgentOpsMetricDomainLink> domainLinks
    ) {
        Map<String, SignalDomainUsageMatrixResponse.DomainDto> result = new LinkedHashMap<>();
        for (AgentOpsSignalDomain domain : storedDomains) {
            result.put(normalizeCode(domain.getCode()), SignalDomainUsageMatrixResponse.DomainDto.builder()
                    .code(normalizeCode(domain.getCode()))
                    .name(domain.getName())
                    .description(domain.getDescription())
                    .parentDomainCode(domain.getParentDomainCode() == null ? null : normalizeCode(domain.getParentDomainCode()))
                    .sortOrder(domain.getSortOrder())
                    .active(domain.isActive())
                    .build());
        }
        signals.stream().flatMap(signal -> jsonList(signal.getDomains()).stream()).map(this::normalizeDomainValue).filter(this::hasText)
                .forEach(code -> result.putIfAbsent(code, adHocDomain(code)));
        metrics.stream().flatMap(metric -> jsonList(metric.getDomains()).stream()).map(this::normalizeDomainValue).filter(this::hasText)
                .forEach(code -> result.putIfAbsent(code, adHocDomain(code)));
        domainLinks.stream().map(link -> firstNonBlank(link.getDomainCode(), link.getDomainName())).map(this::normalizeDomainValue).filter(this::hasText)
                .forEach(code -> result.putIfAbsent(code, adHocDomain(code)));
        return result.values().stream()
                .sorted(Comparator.comparingInt(SignalDomainUsageMatrixResponse.DomainDto::sortOrder).thenComparing(SignalDomainUsageMatrixResponse.DomainDto::code))
                .toList();
    }

    private SignalDomainUsageMatrixResponse.DomainDto adHocDomain(String code) {
        return SignalDomainUsageMatrixResponse.DomainDto.builder()
                .code(code)
                .name(labelFromCode(code))
                .sortOrder(500)
                .active(true)
                .build();
    }

    private SignalDomainUsageMatrixResponse.CellDto toUpdatedCell(AgentOpsRawSignal signal, AgentOpsSignalDomainUsageRule rule) {
        return SignalDomainUsageMatrixResponse.CellDto.builder()
                .signalCode(signal.getCode())
                .domainCode(normalizeCode(rule.getDomainCode()))
                .usageStatus(rule.getUsageStatus())
                .computedStatus(null)
                .explicitStatus(rule.getUsageStatus())
                .inherited(false)
                .overridden(true)
                .hardGate(false)
                .editable(true)
                .overrideReason(rule.getOverrideReason())
                .changedBy(rule.getChangedBy())
                .updatedAt(rule.getUpdatedAt())
                .metricCodes(List.of())
                .inconsistencyCodes(List.of())
                .build();
    }

    private String computeStatus(boolean signalRequired, boolean hardGate, boolean linkedToDomain) {
        if (hardGate && linkedToDomain) {
            return "HARD_GATE_SOURCE";
        }
        if (signalRequired && linkedToDomain) {
            return "REQUIRED";
        }
        if (linkedToDomain) {
            return "OPTIONAL";
        }
        return "NOT_USED";
    }

    private boolean isInheritable(String status) {
        return Set.of("REQUIRED", "HARD_GATE_SOURCE", "OVERRIDDEN").contains(status);
    }

    private int count(List<SignalDomainUsageMatrixResponse.CellDto> cells, String status) {
        return (int) cells.stream().filter(cell -> status.equals(cell.usageStatus())).count();
    }

    private List<String> jsonList(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toStringList(json);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private String normalizeStatus(String status) {
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("usageStatus must be one of: " + String.join(", ", VALID_STATUSES));
        }
        return normalized;
    }

    private String normalizeDomainValue(String value) {
        return normalizeCode(value)
                .replace("customer support", "customer_support")
                .replace("customer-support", "customer_support");
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    }

    private String normalizeText(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String requireText(String value, String field) {
        if (!hasText(value)) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private List<String> distinctSorted(List<String> values) {
        return values.stream()
                .filter(this::hasText)
                .map(String::trim)
                .distinct()
                .sorted(String::compareToIgnoreCase)
                .toList();
    }

    private String labelFromCode(String code) {
        if (!hasText(code)) {
            return "Домен";
        }
        return java.util.Arrays.stream(code.split("_"))
                .filter(this::hasText)
                .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
                .collect(Collectors.joining(" "));
    }

    private String cellKey(String signalCode, String domainCode) {
        return normalizeText(signalCode) + "::" + normalizeCode(domainCode);
    }

}
