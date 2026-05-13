package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.DomainManagementMatrixResponse;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class DomainManagementMatrixService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final TypeReference<List<ScoringSimulationResponse.HardGateResultDto>> HARD_GATE_RESULTS =
            new TypeReference<>() {
            };

    private final AgentOpsEvaluationDomainRepository domainRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final DomainProfileQueryService domainProfileQueryService;
    private final EvaluationModelConfigurationService configurationService;
    private final AgentOpsJsonService jsonService;

    private record DomainRowBundle(DomainManagementMatrixResponse.DomainRowDto row,
                                   DomainProfilesWorkspaceResponse workspace) {
    }

    public Mono<DomainManagementMatrixResponse> getMatrix(
            UUID projectId,
            String domainCode,
            UUID profileId,
            String environment,
            String query,
            String status,
            boolean conflictsOnly
    ) {
        Mono<List<AgentOpsEvaluationDomain>> domainsMono = domainRepository.findActive()
                .filter(domain -> matchesQuery(domain, query))
                .collectList();
        Mono<List<AgentOpsMetricGroup>> groupsMono = metricGroupRepository.findAllByOrderBySortOrderAsc()
                .filter(AgentOpsMetricGroup::isActive)
                .collectList();
        Mono<Map<UUID, Long>> metricCountsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                .collectMultimap(AgentOpsMetricDefinition::getGroupId)
                .map(grouped -> grouped.entrySet().stream()
                        .filter(entry -> entry.getKey() != null)
                        .collect(Collectors.toMap(Map.Entry::getKey, entry -> (long) entry.getValue().size())));

        return Mono.zip(domainsMono, groupsMono, metricCountsMono)
                .flatMap(tuple -> {
                    List<AgentOpsEvaluationDomain> domains = tuple.getT1();
                    List<AgentOpsMetricGroup> groups = tuple.getT2();
                    Map<UUID, Long> metricCounts = tuple.getT3();
                    List<DomainManagementMatrixResponse.MetricGroupColumnDto> columns = groups.stream()
                            .map(group -> toColumn(group, metricCounts))
                            .toList();

                    return Flux.fromIterable(domains)
                            .concatMap(domain -> domainProfileQueryService
                                    .getWorkspace(projectId, domain.getCode(), null, environment)
                                    .flatMap(workspace -> latestScorecards(projectId, workspace)
                                            .map(scorecards -> new DomainRowBundle(
                                                    toRow(domain, workspace, columns, metricCounts, scorecards),
                                                    workspace
                                            ))))
                            .collectList()
                            .flatMap(rowBundles -> {
                                List<DomainManagementMatrixResponse.DomainRowDto> rows = rowBundles.stream()
                                        .map(DomainRowBundle::row)
                                        .toList();
                                List<DomainManagementMatrixResponse.DomainRowDto> filteredRows = filterRows(rows, status, conflictsOnly);
                                String selectedDomain = selectDomain(domainCode, filteredRows, rows);
                                List<String> environments = environments(rowBundles, environment);
                                String selectedEnvironment = selectEnvironment(environment, environments);
                                return buildInspector(projectId, selectedDomain, profileId, selectedEnvironment, domains)
                                        .map(inspector -> response(columns, filteredRows, selectedDomain, selectedEnvironment,
                                                environments, inspector));
                            });
                });
    }

    private DomainManagementMatrixResponse.MetricGroupColumnDto toColumn(
            AgentOpsMetricGroup group,
            Map<UUID, Long> metricCounts
    ) {
        return DomainManagementMatrixResponse.MetricGroupColumnDto.builder()
                .groupId(group.getId())
                .groupCode(group.getCode())
                .groupName(displayGroupName(group))
                .color(group.getColor())
                .icon(group.getIcon())
                .metricCount(Math.toIntExact(metricCounts.getOrDefault(group.getId(), 0L)))
                .build();
    }

    private DomainManagementMatrixResponse.DomainRowDto toRow(
            AgentOpsEvaluationDomain domain,
            DomainProfilesWorkspaceResponse workspace,
            List<DomainManagementMatrixResponse.MetricGroupColumnDto> columns,
            Map<UUID, Long> metricCounts,
            List<AgentOpsScorecard> latestScorecards
    ) {
        DomainProfilesWorkspaceResponse.ProfileDto profile = workspace.inspector() == null
                ? null
                : workspace.inspector().profile();
        Map<String, DomainProfilesWorkspaceResponse.GroupRowDto> groupsByCode = workspace.matrix() == null
                ? Map.of()
                : workspace.matrix().groups().stream()
                .filter(group -> group.rule() != null && group.rule().groupCode() != null)
                .collect(Collectors.toMap(
                        group -> normalize(group.rule().groupCode()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = workspace.matrix() == null
                ? List.of()
                : workspace.matrix().conflicts();

        List<DomainManagementMatrixResponse.DomainCellDto> cells = columns.stream()
                .map(column -> toCell(column, groupsByCode.get(normalize(column.groupCode())), conflicts, metricCounts))
                .toList();

        int agentCount = countRealAgents(latestScorecards);
        int conflictCount = workspace.matrix() == null || workspace.matrix().totals() == null
                ? 0
                : workspace.matrix().totals().conflictCount();
        BigDecimal totalWeight = workspace.matrix() == null || workspace.matrix().totals() == null
                ? BigDecimal.ZERO
                : workspace.matrix().totals().includedGroupWeight();

        return DomainManagementMatrixResponse.DomainRowDto.builder()
                .domainId(domain.getId())
                .domainCode(domain.getCode())
                .domainName(domain.getName())
                .description(domain.getDescription())
                .profileId(profile == null ? null : profile.id())
                .profileName(profile == null ? null : profile.name())
                .profileStatus(profile == null ? null : profile.status())
                .modelVersionId(workspace.matrix() == null ? null : workspace.matrix().modelVersionId())
                .agentCount(agentCount)
                .conflictCount(conflictCount)
                .totalWeightPercent(totalWeight)
                .cells(cells)
                .build();
    }

    private DomainManagementMatrixResponse.DomainCellDto toCell(
            DomainManagementMatrixResponse.MetricGroupColumnDto column,
            DomainProfilesWorkspaceResponse.GroupRowDto group,
            List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts,
            Map<UUID, Long> metricCounts
    ) {
        if (group == null || group.rule() == null || !group.rule().included()) {
            int catalogMetricCount = Math.toIntExact(metricCounts.getOrDefault(column.groupId(), 0L));
            return DomainManagementMatrixResponse.DomainCellDto.builder()
                    .groupId(column.groupId())
                    .groupCode(column.groupCode())
                    .status("not_assigned")
                    .statusLabel(statusLabel("not_assigned"))
                    .statusReason("Группа не включена в профиль домена.")
                    .statusDetails(List.of(
                            "В каталоге группы " + catalogMetricCount + " метрик.",
                            "Вес группы в формуле домена: 0%."
                    ))
                    .partialReasons(List.of())
                    .weightPercent(BigDecimal.ZERO)
                    .includedMetricCount(0)
                    .totalMetricCount(catalogMetricCount)
                    .hardGate(false)
                    .conflictCodes(List.of())
                    .tooltip("Группа не назначена домену.")
                    .build();
        }

        Set<UUID> metricRuleIds = group.metrics().stream()
                .map(DomainProfilesWorkspaceResponse.MetricRowDto::rule)
                .filter(Objects::nonNull)
                .map(EvaluationModelRuleResponse::id)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<String> conflictCodes = conflicts.stream()
                .filter(conflict -> appliesToGroup(conflict, group.rule().id(), metricRuleIds))
                .map(DomainProfilesWorkspaceResponse.ConflictDto::code)
                .distinct()
                .toList();

        int totalMetricCount = group.metrics().isEmpty()
                ? Math.toIntExact(metricCounts.getOrDefault(column.groupId(), 0L))
                : group.metrics().size();
        int includedMetricCount = (int) group.metrics().stream()
                .map(DomainProfilesWorkspaceResponse.MetricRowDto::rule)
                .filter(Objects::nonNull)
                .filter(EvaluationModelRuleResponse::included)
                .count();
        boolean hasMetricConflict = group.metrics().stream().anyMatch(DomainProfilesWorkspaceResponse.MetricRowDto::conflict);
        boolean hasConflict = group.conflict() || hasMetricConflict || !conflictCodes.isEmpty();
        String status = cellStatus(group.rule(), totalMetricCount, includedMetricCount, hasConflict);
        List<String> partialReasons = partialReasons(group, totalMetricCount, includedMetricCount);
        List<String> statusDetails = statusDetails(status, partialReasons, includedMetricCount, totalMetricCount,
                group.rule().weightPercent(), conflictCodes);

        return DomainManagementMatrixResponse.DomainCellDto.builder()
                .groupId(column.groupId())
                .groupCode(column.groupCode())
                .status(status)
                .statusLabel(statusLabel(status))
                .statusReason(statusReason(status, partialReasons, conflictCodes))
                .statusDetails(statusDetails)
                .partialReasons("partial".equals(status) ? partialReasons : List.of())
                .weightPercent(valueOrZero(group.rule().weightPercent()))
                .includedMetricCount(includedMetricCount)
                .totalMetricCount(totalMetricCount)
                .hardGate(group.rule().hardGate() || group.metrics().stream()
                        .map(DomainProfilesWorkspaceResponse.MetricRowDto::rule)
                        .filter(Objects::nonNull)
                        .anyMatch(EvaluationModelRuleResponse::hardGate))
                .conflictCodes(conflictCodes)
                .tooltip(cellTooltip(status, includedMetricCount, totalMetricCount, group.rule().weightPercent(), conflictCodes))
                .build();
    }

    private List<String> partialReasons(
            DomainProfilesWorkspaceResponse.GroupRowDto group,
            int totalMetricCount,
            int includedMetricCount
    ) {
        List<String> reasons = Stream.of(
                        totalMetricCount == 0
                                ? "В группе нет активных метрик каталога."
                                : null,
                        includedMetricCount < totalMetricCount
                                ? includedMetricCount + "/" + totalMetricCount + " метрик включено."
                                : null,
                        group.rule().impactMode() != null && !"FULL".equalsIgnoreCase(group.rule().impactMode())
                                ? "Режим влияния группы: " + group.rule().impactMode() + "."
                                : null,
                        group.overridden() || group.environmentOverride() != null || group.metrics().stream()
                                .anyMatch(metric -> metric.overridden() || metric.environmentOverride() != null)
                                ? "Есть переопределение для окружения."
                                : null
                )
                .filter(Objects::nonNull)
                .toList();
        return reasons.isEmpty() && includedMetricCount < totalMetricCount
                ? List.of("Группа покрыта не полностью.")
                : reasons;
    }

    private String statusLabel(String status) {
        return switch (status) {
            case "assigned" -> "Назначено";
            case "partial" -> "Частично";
            case "conflict" -> "Конфликт";
            default -> "Не назначено";
        };
    }

    private String statusReason(String status, List<String> partialReasons, List<String> conflictCodes) {
        return switch (status) {
            case "assigned" -> "Группа полностью включена в профиль домена.";
            case "partial" -> partialReasons == null || partialReasons.isEmpty()
                    ? "Группа включена не полностью."
                    : partialReasons.getFirst();
            case "conflict" -> conflictCodes == null || conflictCodes.isEmpty()
                    ? "Для группы есть конфликт конфигурации."
                    : "Для группы есть конфликт: " + String.join(", ", conflictCodes) + ".";
            default -> "Группа не назначена домену.";
        };
    }

    private List<String> statusDetails(
            String status,
            List<String> partialReasons,
            int includedMetricCount,
            int totalMetricCount,
            BigDecimal weight,
            List<String> conflictCodes
    ) {
        List<String> base = Stream.of(
                        includedMetricCount + "/" + totalMetricCount + " метрик включено.",
                        "Вес группы: " + valueOrZero(weight).stripTrailingZeros().toPlainString() + "%."
                )
                .collect(Collectors.toList());
        if ("partial".equals(status)) {
            return Stream.concat(base.stream(), partialReasons.stream()).distinct().toList();
        }
        if ("conflict".equals(status) && conflictCodes != null && !conflictCodes.isEmpty()) {
            return Stream.concat(base.stream(), Stream.of("Коды конфликтов: " + String.join(", ", conflictCodes) + ".")).toList();
        }
        return base;
    }

    private String cellStatus(
            EvaluationModelGroupRuleResponse rule,
            int totalMetricCount,
            int includedMetricCount,
            boolean hasConflict
    ) {
        if (hasConflict) {
            return "conflict";
        }
        if (!rule.included()) {
            return "not_assigned";
        }
        boolean partialImpact = rule.impactMode() != null && !"FULL".equalsIgnoreCase(rule.impactMode());
        if (totalMetricCount == 0 || includedMetricCount < totalMetricCount || partialImpact) {
            return "partial";
        }
        return "assigned";
    }

    private boolean appliesToGroup(
            DomainProfilesWorkspaceResponse.ConflictDto conflict,
            UUID groupRuleId,
            Set<UUID> metricRuleIds
    ) {
        if (conflict.ruleId() == null) {
            return false;
        }
        if ("group".equalsIgnoreCase(conflict.ruleKind())) {
            return conflict.ruleId().equals(groupRuleId);
        }
        return metricRuleIds.contains(conflict.ruleId());
    }

    private String cellTooltip(
            String status,
            int includedMetricCount,
            int totalMetricCount,
            BigDecimal weight,
            List<String> conflictCodes
    ) {
        String base = switch (status) {
            case "assigned" -> "Назначено";
            case "partial" -> "Назначено частично";
            case "conflict" -> "Есть конфликт";
            default -> "Не назначено";
        };
        String metrics = includedMetricCount + "/" + totalMetricCount + " метрик";
        String weightText = "вес " + valueOrZero(weight).stripTrailingZeros().toPlainString() + "%";
        if (conflictCodes == null || conflictCodes.isEmpty()) {
            return base + ": " + metrics + ", " + weightText + ".";
        }
        return base + ": " + metrics + ", " + weightText + "; " + String.join(", ", conflictCodes) + ".";
    }

    private List<DomainManagementMatrixResponse.DomainRowDto> filterRows(
            List<DomainManagementMatrixResponse.DomainRowDto> rows,
            String status,
            boolean conflictsOnly
    ) {
        String normalizedStatus = normalize(status);
        return rows.stream()
                .filter(row -> !conflictsOnly || row.conflictCount() > 0 || row.cells().stream().anyMatch(cell -> "conflict".equals(cell.status())))
                .filter(row -> normalizedStatus.isBlank() || row.cells().stream().anyMatch(cell -> normalizedStatus.equals(normalize(cell.status()))))
                .toList();
    }

    private String selectDomain(
            String requestedDomain,
            List<DomainManagementMatrixResponse.DomainRowDto> filteredRows,
            List<DomainManagementMatrixResponse.DomainRowDto> allRows
    ) {
        String requested = normalize(requestedDomain);
        if (!requested.isBlank()) {
            boolean exists = allRows.stream().anyMatch(row -> requested.equals(normalize(row.domainCode())));
            if (exists) {
                return requested;
            }
        }
        List<DomainManagementMatrixResponse.DomainRowDto> source = filteredRows.isEmpty() ? allRows : filteredRows;
        return source.isEmpty() ? null : source.getFirst().domainCode();
    }

    private Mono<DomainManagementMatrixResponse.DomainInspectorDto> buildInspector(
            UUID projectId,
            String domainCode,
            UUID profileId,
            String environment,
            List<AgentOpsEvaluationDomain> domains
    ) {
        if (domainCode == null || domainCode.isBlank()) {
            return Mono.just(emptyInspector(null, null));
        }
        AgentOpsEvaluationDomain domain = domains.stream()
                .filter(candidate -> domainCode.equalsIgnoreCase(candidate.getCode()))
                .findFirst()
                .orElse(null);
        return domainProfileQueryService.getWorkspace(projectId, domainCode, profileId, environment)
                .flatMap(workspace -> {
                    DomainProfilesWorkspaceResponse.ProfileDto profile = workspace.inspector() == null
                            ? null
                            : workspace.inspector().profile();
                    if (profile == null || profile.selectedVersionId() == null) {
                        return Mono.just(emptyInspector(domain, workspace));
                    }
                    UUID versionId = profile.selectedVersionId();
                    Mono<Optional<EvaluationModelConfigurationResponse>> configMono = configurationService.getConfiguration(versionId)
                            .map(Optional::of);
                    Mono<Optional<AgentOpsScorecard>> latestScoreMono = scorecardRepository
                            .findLatest(versionId, projectId, null, null, null)
                            .map(Optional::of)
                            .defaultIfEmpty(Optional.empty());
                    Mono<List<AgentOpsScorecard>> scorecardsMono = scorecardRepository
                            .findLatestPerAgent(projectId, versionId, null, null, 500)
                            .collectList();

                    return Mono.zip(configMono, latestScoreMono, scorecardsMono)
                            .map(tuple -> toInspector(
                                    domain,
                                    workspace,
                                    tuple.getT1().orElse(null),
                                    tuple.getT2().orElse(null),
                                    tuple.getT3()
                            ));
                });
    }

    private Mono<List<AgentOpsScorecard>> latestScorecards(
            UUID projectId,
            DomainProfilesWorkspaceResponse workspace
    ) {
        UUID versionId = workspace == null || workspace.inspector() == null || workspace.inspector().profile() == null
                ? null
                : workspace.inspector().profile().selectedVersionId();
        if (versionId == null) {
            return Mono.just(List.of());
        }
        return scorecardRepository.findLatestPerAgent(projectId, versionId, null, null, 500)
                .collectList();
    }

    private DomainManagementMatrixResponse.DomainInspectorDto toInspector(
            AgentOpsEvaluationDomain domain,
            DomainProfilesWorkspaceResponse workspace,
        EvaluationModelConfigurationResponse configuration,
        AgentOpsScorecard latestScore,
        List<AgentOpsScorecard> scorecards
    ) {
        DomainProfilesWorkspaceResponse.ProfileDto profile = workspace.inspector().profile();
        List<AgentOpsScorecard> latestScorecards = Optional.ofNullable(scorecards).orElse(List.of());
        List<DomainProfilesWorkspaceResponse.SupportedAgentTypeDto> supportedAgentTypes =
                Optional.ofNullable(workspace.inspector().supportedAgentTypes()).orElse(List.of());
        Map<String, AgentOpsScorecard> scorecardByAgent = latestScorecards.stream()
                .filter(scorecard -> scorecard.getAgentName() != null)
                .collect(Collectors.toMap(
                        scorecard -> normalize(scorecard.getAgentName()),
                        Function.identity(),
                        this::latestScorecard
                ));
        Map<String, DomainProfilesWorkspaceResponse.SupportedAgentTypeDto> supportedTypesByName =
                supportedAgentTypes.stream()
                        .collect(Collectors.toMap(
                                agent -> normalize(agent.name()),
                                Function.identity(),
                                (left, right) -> left,
                                LinkedHashMap::new
                        ));

        List<DomainManagementMatrixResponse.AffectedAgentDto> agents = scorecardByAgent.values().stream()
                .sorted(Comparator.comparing(AgentOpsScorecard::getAgentName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .map(scorecard -> toAffectedAgent(scorecard, supportedTypesByName.get(normalize(scorecard.getAgentName()))))
                .toList();

        return DomainManagementMatrixResponse.DomainInspectorDto.builder()
                .domain(toDomainDto(domain))
                .profile(toProfileDto(profile))
                .formula(toFormula(configuration))
                .thresholds(toThresholds(configuration))
                .latestScore(toLatestScore(latestScore))
                .hardGates(toHardGates(configuration, latestScore))
                .affectedAgents(agents)
                .supportedAgentTypes(toSupportedAgentTypes(supportedAgentTypes))
                .environmentOverrides(toEnvironmentOverrides(workspace.matrix()))
                .conflicts(toConflicts(workspace.inspector().conflicts()))
                .auditHighlights(Optional.ofNullable(workspace.inspector().auditHighlights()).orElse(List.of()))
                .editable(profile.draftVersionId() != null)
                .build();
    }

    private DomainManagementMatrixResponse.DomainInspectorDto emptyInspector(
            AgentOpsEvaluationDomain domain,
            DomainProfilesWorkspaceResponse workspace
    ) {
        return DomainManagementMatrixResponse.DomainInspectorDto.builder()
                .domain(toDomainDto(domain))
                .profile(workspace == null || workspace.inspector() == null ? null : toProfileDto(workspace.inspector().profile()))
                .formula(null)
                .thresholds(null)
                .latestScore(null)
                .hardGates(List.of())
                .affectedAgents(List.of())
                .supportedAgentTypes(workspace == null || workspace.inspector() == null
                        ? List.of()
                        : toSupportedAgentTypes(workspace.inspector().supportedAgentTypes()))
                .environmentOverrides(workspace == null
                        ? List.of()
                        : toEnvironmentOverrides(workspace.matrix()))
                .conflicts(workspace == null || workspace.inspector() == null
                        ? List.of()
                        : toConflicts(workspace.inspector().conflicts()))
                .auditHighlights(workspace == null || workspace.inspector() == null
                        ? List.of()
                        : workspace.inspector().auditHighlights())
                .editable(false)
                .build();
    }

    private DomainManagementMatrixResponse response(
            List<DomainManagementMatrixResponse.MetricGroupColumnDto> columns,
            List<DomainManagementMatrixResponse.DomainRowDto> rows,
            String selectedDomain,
            String selectedEnvironment,
            List<String> environments,
            DomainManagementMatrixResponse.DomainInspectorDto inspector
    ) {
        return DomainManagementMatrixResponse.builder()
                .metricGroups(columns)
                .domains(rows)
                .selectedDomainCode(selectedDomain)
                .selectedProfileId(inspector == null || inspector.profile() == null ? null : inspector.profile().id())
                .selectedEnvironment(selectedEnvironment)
                .selectedDomain(selectedDomain(rows, selectedDomain, selectedEnvironment, inspector))
                .environments(environments == null ? List.of() : environments)
                .inspector(inspector)
                .summary(summary(columns, rows))
                .build();
    }

    private DomainManagementMatrixResponse.SelectedDomainDto selectedDomain(
            List<DomainManagementMatrixResponse.DomainRowDto> rows,
            String selectedDomain,
            String selectedEnvironment,
            DomainManagementMatrixResponse.DomainInspectorDto inspector
    ) {
        if (selectedDomain == null || selectedDomain.isBlank()) {
            return null;
        }
        DomainManagementMatrixResponse.DomainRowDto row = rows.stream()
                .filter(candidate -> selectedDomain.equalsIgnoreCase(candidate.domainCode()))
                .findFirst()
                .orElse(null);
        String domainName = row == null ? null : row.domainName();
        UUID profileId = row == null ? null : row.profileId();
        UUID modelVersionId = row == null ? null : row.modelVersionId();
        if (inspector != null) {
            if (inspector.domain() != null && inspector.domain().name() != null) {
                domainName = inspector.domain().name();
            }
            if (inspector.profile() != null) {
                profileId = inspector.profile().id();
                modelVersionId = inspector.profile().selectedVersionId();
            }
        }
        return DomainManagementMatrixResponse.SelectedDomainDto.builder()
                .domainCode(selectedDomain)
                .domainName(domainName)
                .profileId(profileId)
                .modelVersionId(modelVersionId)
                .environment(selectedEnvironment)
                .editable(inspector != null && inspector.editable())
                .build();
    }

    private List<String> environments(List<DomainRowBundle> rowBundles, String requestedEnvironment) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        Optional.ofNullable(rowBundles).orElse(List.of()).stream()
                .map(DomainRowBundle::workspace)
                .filter(Objects::nonNull)
                .flatMap(workspace -> Optional.ofNullable(workspace.environments()).orElse(List.of()).stream())
                .map(String::trim)
                .filter(environment -> !environment.isBlank())
                .filter(environment -> !"unknown".equalsIgnoreCase(environment))
                .forEach(values::add);
        Optional.ofNullable(requestedEnvironment)
                .map(String::trim)
                .filter(environment -> !environment.isBlank())
                .filter(environment -> !"unknown".equalsIgnoreCase(environment))
                .ifPresent(values::add);
        return List.copyOf(values);
    }

    private String selectEnvironment(String requestedEnvironment, List<String> environments) {
        return Optional.ofNullable(requestedEnvironment)
                .map(String::trim)
                .filter(environment -> !environment.isBlank())
                .filter(environment -> !"unknown".equalsIgnoreCase(environment))
                .orElseGet(() -> environments == null || environments.isEmpty() ? null : environments.getFirst());
    }

    private DomainManagementMatrixResponse.MatrixSummaryDto summary(
            List<DomainManagementMatrixResponse.MetricGroupColumnDto> columns,
            List<DomainManagementMatrixResponse.DomainRowDto> rows
    ) {
        Map<String, Long> counts = rows.stream()
                .flatMap(row -> row.cells().stream())
                .collect(Collectors.groupingBy(DomainManagementMatrixResponse.DomainCellDto::status, Collectors.counting()));
        return DomainManagementMatrixResponse.MatrixSummaryDto.builder()
                .domainCount(rows.size())
                .groupCount(columns.size())
                .assignedCount(Math.toIntExact(counts.getOrDefault("assigned", 0L)))
                .partialCount(Math.toIntExact(counts.getOrDefault("partial", 0L)))
                .notAssignedCount(Math.toIntExact(counts.getOrDefault("not_assigned", 0L)))
                .conflictCount(Math.toIntExact(counts.getOrDefault("conflict", 0L)))
                .domainsWithConflictsCount(Math.toIntExact(rows.stream()
                        .filter(row -> row.conflictCount() > 0 || row.cells().stream()
                                .anyMatch(cell -> "conflict".equals(cell.status())))
                        .count()))
                .partialDomainsCount(Math.toIntExact(rows.stream()
                        .filter(row -> row.cells().stream().anyMatch(cell -> "partial".equals(cell.status())))
                        .count()))
                .domainsWithoutProfileCount(Math.toIntExact(rows.stream()
                        .filter(row -> row.profileId() == null)
                        .count()))
                .build();
    }

    private DomainManagementMatrixResponse.DomainDto toDomainDto(AgentOpsEvaluationDomain domain) {
        if (domain == null) {
            return null;
        }
        return DomainManagementMatrixResponse.DomainDto.builder()
                .id(domain.getId())
                .code(domain.getCode())
                .name(domain.getName())
                .description(domain.getDescription())
                .sortOrder(domain.getSortOrder())
                .status(domain.getStatus())
                .build();
    }

    private DomainManagementMatrixResponse.ProfileDto toProfileDto(DomainProfilesWorkspaceResponse.ProfileDto profile) {
        if (profile == null) {
            return null;
        }
        return DomainManagementMatrixResponse.ProfileDto.builder()
                .id(profile.id())
                .name(profile.name())
                .description(profile.description())
                .status(profile.status())
                .profileCode(profile.profileCode())
                .draftVersionId(profile.draftVersionId())
                .publishedVersionId(profile.publishedVersionId())
                .selectedVersionId(profile.selectedVersionId())
                .overrideCount(profile.overrideCount())
                .conflictCount(profile.conflictCount())
                .build();
    }

    private DomainManagementMatrixResponse.FormulaDto toFormula(EvaluationModelConfigurationResponse configuration) {
        if (configuration == null) {
            return null;
        }
        BigDecimal total = configuration.weightTree() == null
                ? BigDecimal.ZERO
                : valueOrZero(configuration.weightTree().totalWeightPercent());
        String expression = humanFormula(configuration);
        return DomainManagementMatrixResponse.FormulaDto.builder()
                .expression(expression)
                .sourceExpression(configuration.formulaPreview() == null ? null : configuration.formulaPreview().expression())
                .description(configuration.formulaPreview() == null ? null : configuration.formulaPreview().description())
                .totalWeightPercent(total)
                .balanced(total.compareTo(ONE_HUNDRED) == 0)
                .build();
    }

    private String humanFormula(EvaluationModelConfigurationResponse configuration) {
        if (configuration.weightTree() == null || configuration.weightTree().groups() == null
                || configuration.weightTree().groups().isEmpty()) {
            return configuration.formulaPreview() == null ? null : configuration.formulaPreview().expression();
        }
        String expression = configuration.weightTree().groups().stream()
                .filter(group -> valueOrZero(group.weightPercent()).compareTo(BigDecimal.ZERO) > 0)
                .map(group -> fraction(group.weightPercent()) + " x " + defaultString(group.groupName(), group.groupCode()))
                .collect(Collectors.joining(" + "));
        if (expression.isBlank()) {
            return configuration.formulaPreview() == null ? null : configuration.formulaPreview().expression();
        }
        return expression;
    }

    private String fraction(BigDecimal percent) {
        return valueOrZero(percent)
                .divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    private DomainManagementMatrixResponse.ThresholdsDto toThresholds(EvaluationModelConfigurationResponse configuration) {
        if (configuration == null || configuration.version() == null) {
            return null;
        }
        return DomainManagementMatrixResponse.ThresholdsDto.builder()
                .fail(configuration.version().verdictFailThreshold())
                .warn(configuration.version().verdictWarnThreshold())
                .pass(configuration.version().verdictPassThreshold())
                .target(configuration.version().verdictTargetThreshold())
                .excellent(configuration.version().verdictExcellentThreshold())
                .build();
    }

    private List<DomainManagementMatrixResponse.HardGateDto> toHardGates(
            EvaluationModelConfigurationResponse configuration,
            AgentOpsScorecard latestScore
    ) {
        if (configuration == null) {
            return List.of();
        }
        Map<String, ScoringSimulationResponse.HardGateResultDto> actualByKey = hardGateResults(latestScore).stream()
                .collect(Collectors.toMap(this::hardGateKey, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        List<DomainManagementMatrixResponse.HardGateDto> groupGates = configuration.groupRules() == null
                ? List.of()
                : configuration.groupRules().stream()
                .filter(EvaluationModelGroupRuleResponse::hardGate)
                .map(rule -> {
                    ScoringSimulationResponse.HardGateResultDto actual = actualByKey.get(hardGateKey("group", rule.groupCode(), rule.groupId()));
                    return DomainManagementMatrixResponse.HardGateDto.builder()
                            .scope("group")
                            .ruleId(rule.id())
                            .code(rule.groupCode())
                            .name(rule.groupName())
                            .groupCode(rule.groupCode())
                            .failThreshold(rule.failThreshold())
                            .gateMode(defaultString(actual == null ? null : actual.gateMode(), rule.gateMode()))
                            .hardGateAction(defaultString(actual == null ? null : actual.hardGateAction(), rule.hardGateAction()))
                            .severity(rule.severity())
                            .status(actual == null ? "configured" : actual.status())
                            .actualValue(actual == null ? null : firstNonNull(actual.actualValue(), actual.rawValue()))
                            .thresholdLabel(defaultString(actual == null ? null : actual.thresholdLabel(), thresholdLabel(">=", rule.failThreshold())))
                            .build();
                })
                .toList();
        List<DomainManagementMatrixResponse.HardGateDto> metricGates = configuration.rules() == null
                ? List.of()
                : configuration.rules().stream()
                .filter(EvaluationModelRuleResponse::hardGate)
                .map(rule -> {
                    ScoringSimulationResponse.HardGateResultDto actual = actualByKey.get(hardGateKey("metric", rule.metricCode(), rule.metricId()));
                    return DomainManagementMatrixResponse.HardGateDto.builder()
                            .scope("metric")
                            .ruleId(rule.id())
                            .code(rule.metricCode())
                            .name(rule.metricName())
                            .groupCode(rule.groupCode())
                            .failThreshold(rule.failThreshold())
                            .gateMode(defaultString(actual == null ? null : actual.gateMode(), rule.gateMode()))
                            .hardGateAction(defaultString(actual == null ? null : actual.hardGateAction(), rule.hardGateAction()))
                            .severity(rule.severity())
                            .status(actual == null ? "configured" : actual.status())
                            .actualValue(actual == null ? null : firstNonNull(actual.actualValue(), actual.rawValue()))
                            .thresholdLabel(defaultString(
                                    actual == null ? null : actual.thresholdLabel(),
                                    thresholdLabel(operator(rule.metricDirection()), rule.failThreshold())
                            ))
                            .build();
                })
                .toList();
        return Stream.concat(groupGates.stream(), metricGates.stream()).toList();
    }

    private List<ScoringSimulationResponse.HardGateResultDto> hardGateResults(AgentOpsScorecard scorecard) {
        if (scorecard == null || scorecard.getHardGateResults() == null) {
            return List.of();
        }
        return jsonService.read(scorecard.getHardGateResults(), HARD_GATE_RESULTS, List.of());
    }

    private String hardGateKey(ScoringSimulationResponse.HardGateResultDto gate) {
        if ("group".equalsIgnoreCase(gate.scope())) {
            return hardGateKey("group", gate.groupCode(), gate.groupId());
        }
        return hardGateKey("metric", gate.metricCode(), gate.metricId());
    }

    private String hardGateKey(String scope, String code, UUID id) {
        String key = code == null || code.isBlank() ? String.valueOf(id) : code;
        return normalize(scope) + ":" + normalize(key);
    }

    private DomainManagementMatrixResponse.LatestScoreDto toLatestScore(AgentOpsScorecard scorecard) {
        if (scorecard == null) {
            return null;
        }
        return DomainManagementMatrixResponse.LatestScoreDto.builder()
                .scorecardId(scorecard.getId())
                .runId(scorecard.getRunId())
                .score(scorecard.getTotalScore())
                .verdict(scorecard.getVerdict())
                .calculatedAt(scorecard.getCalculatedAt())
                .build();
    }

    private int countRealAgents(List<AgentOpsScorecard> latestScorecards) {
        if (latestScorecards == null || latestScorecards.isEmpty()) {
            return 0;
        }
        return Math.toIntExact(latestScorecards.stream()
                .map(AgentOpsScorecard::getAgentName)
                .map(this::normalize)
                .filter(value -> !value.isBlank())
                .distinct()
                .count());
    }

    private AgentOpsScorecard latestScorecard(AgentOpsScorecard left, AgentOpsScorecard right) {
        if (left.getCalculatedAt() == null) {
            return right;
        }
        if (right.getCalculatedAt() == null) {
            return left;
        }
        return left.getCalculatedAt().isAfter(right.getCalculatedAt()) ? left : right;
    }

    private DomainManagementMatrixResponse.AffectedAgentDto toAffectedAgent(
            AgentOpsScorecard scorecard,
            DomainProfilesWorkspaceResponse.SupportedAgentTypeDto supportedType
    ) {
        return DomainManagementMatrixResponse.AffectedAgentDto.builder()
                .name(scorecard.getAgentName())
                .description(supportedType == null ? null : supportedType.description())
                .level(firstNonBlank(scorecard.getAgentLevel(), supportedType == null ? null : supportedType.level()))
                .category(supportedType == null ? null : supportedType.category())
                .status("evaluated")
                .lastRunId(scorecard.getRunId())
                .lastScore(scorecard.getTotalScore())
                .lastVerdict(scorecard.getVerdict())
                .lastCalculatedAt(scorecard.getCalculatedAt())
                .build();
    }

    private List<DomainManagementMatrixResponse.ConflictDto> toConflicts(
            List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts
    ) {
        if (conflicts == null) {
            return List.of();
        }
        return conflicts.stream()
                .map(conflict -> DomainManagementMatrixResponse.ConflictDto.builder()
                        .code(conflict.code())
                        .severity(conflict.severity())
                        .title(conflict.title())
                        .message(conflict.message())
                        .ruleKind(conflict.ruleKind())
                        .ruleId(conflict.ruleId())
                        .affectedEntityName(conflict.affectedEntityName())
                        .suggestedFix(conflict.suggestedFix())
                        .build())
                .toList();
    }

    private List<DomainManagementMatrixResponse.SupportedAgentTypeDto> toSupportedAgentTypes(
            List<DomainProfilesWorkspaceResponse.SupportedAgentTypeDto> agents
    ) {
        if (agents == null) {
            return List.of();
        }
        return agents.stream()
                .map(agent -> DomainManagementMatrixResponse.SupportedAgentTypeDto.builder()
                        .name(agent.name())
                        .description(agent.description())
                        .level(agent.level())
                        .category(agent.category())
                        .tags(agent.tags())
                        .supported(agent.supported())
                        .build())
                .toList();
    }

    private List<DomainManagementMatrixResponse.EnvironmentOverrideDto> toEnvironmentOverrides(
            DomainProfilesWorkspaceResponse.ProfileMatrixDto matrix
    ) {
        if (matrix == null || matrix.groups() == null) {
            return List.of();
        }
        return matrix.groups().stream()
                .flatMap(group -> Stream.concat(
                        Stream.of(toEnvironmentOverride("group", group.rule() == null ? null : group.rule().id(), group.environmentOverride())),
                        group.metrics().stream()
                                .map(metric -> toEnvironmentOverride("metric", metric.rule() == null ? null : metric.rule().id(), metric.environmentOverride()))
                ))
                .filter(Objects::nonNull)
                .toList();
    }

    private DomainManagementMatrixResponse.EnvironmentOverrideDto toEnvironmentOverride(
            String ruleKind,
            UUID ruleId,
            DomainProfilesWorkspaceResponse.EnvironmentOverrideDto override
    ) {
        if (override == null) {
            return null;
        }
        return DomainManagementMatrixResponse.EnvironmentOverrideDto.builder()
                .id(override.id())
                .environment(override.environment())
                .ruleId(ruleId)
                .ruleKind(ruleKind)
                .weightPercent(override.weightPercent())
                .warnThreshold(override.warnThreshold())
                .failThreshold(override.failThreshold())
                .hardGate(override.hardGate())
                .gateMode(override.gateMode())
                .hardGateAction(override.hardGateAction())
                .severity(override.severity())
                .updatedBy(override.updatedBy())
                .updatedAt(override.updatedAt())
                .build();
    }

    private boolean matchesQuery(AgentOpsEvaluationDomain domain, String query) {
        String normalized = normalize(query);
        if (normalized.isBlank()) {
            return true;
        }
        return normalize(domain.getCode()).contains(normalized)
                || normalize(domain.getName()).contains(normalized)
                || normalize(domain.getDescription()).contains(normalized);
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

    private String operator(String direction) {
        if (direction == null) {
            return ">=";
        }
        return direction.toLowerCase(Locale.ROOT).contains("lower") ? "<=" : ">=";
    }

    private String thresholdLabel(String operator, BigDecimal threshold) {
        if (threshold == null) {
            return null;
        }
        return operator + " " + threshold.stripTrailingZeros().toPlainString();
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private BigDecimal firstNonNull(BigDecimal value, BigDecimal fallback) {
        return value == null ? fallback : value;
    }

    private String firstNonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
