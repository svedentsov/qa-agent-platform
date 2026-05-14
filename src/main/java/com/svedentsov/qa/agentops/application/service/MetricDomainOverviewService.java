package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricDomainOverviewResponse;
import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import com.svedentsov.qa.agentops.domain.audit.repository.AgentOpsAuditEventRepository;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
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
public class MetricDomainOverviewService {

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 250;
    private static final int HISTORY_LIMIT = 25;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final List<String> DOMAIN_TYPES = List.of("business", "technical", "internal");

    private final AgentOpsEvaluationDomainRepository domainRepository;
    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsAuditEventRepository auditEventRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final DomainProfileQueryService domainProfileQueryService;
    private final EvaluationModelConfigurationService configurationService;
    private final AgentOpsJsonService jsonService;

    public Mono<MetricDomainOverviewResponse> getOverview(
            UUID projectId,
            String domainCode,
            String query,
            String status,
            String type,
            String profileKind,
            String environment,
            Integer offset,
            Integer limit
    ) {
        int safeOffset = Math.max(0, offset == null ? 0 : offset);
        int safeLimit = Math.min(MAX_LIMIT, Math.max(1, limit == null ? DEFAULT_LIMIT : limit));
        Mono<List<AgentOpsEvaluationDomain>> domainsMono = domainRepository.findAllOrdered().collectList();
        Mono<List<AgentOpsEvaluationModel>> profilesMono = modelRepository.findDomainProfiles(projectId, null).collectList();
        Mono<List<AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc().collectList();

        return Mono.zip(domainsMono, profilesMono, metricsMono)
                .flatMap(tuple -> {
                    Map<String, Integer> activeMetricCounts = metricDomainCounts(tuple.getT3());
                    List<AgentOpsEvaluationDomain> domains = mergeDomains(tuple.getT1(), activeMetricCounts.keySet());
                    List<AgentOpsEvaluationModel> profiles = tuple.getT2();
                    Map<String, AgentOpsEvaluationDomain> domainsByCode = domains.stream()
                            .filter(domain -> !isBlank(domain.getCode()))
                            .collect(Collectors.toMap(
                                    domain -> domain.getCode().toLowerCase(Locale.ROOT),
                                    Function.identity(),
                                    (left, right) -> left,
                                    LinkedHashMap::new
                            ));
                    Map<String, List<AgentOpsEvaluationModel>> profilesByDomain = profiles.stream()
                            .filter(profile -> !isBlank(profile.getDomainCode()))
                            .collect(Collectors.groupingBy(
                                    profile -> MetricDomainCodes.normalize(profile.getDomainCode()),
                                    LinkedHashMap::new,
                                    Collectors.toList()
                            ));
                    Set<UUID> versionIds = profiles.stream()
                            .map(this::selectedVersionId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.toCollection(LinkedHashSet::new));

                    Mono<Map<UUID, AgentOpsEvaluationModelVersion>> versionsMono = versionIds.isEmpty()
                            ? Mono.just(Map.of())
                            : versionRepository.findAllById(versionIds).collectMap(AgentOpsEvaluationModelVersion::getId);

                    List<AgentOpsEvaluationDomain> filteredDomains = domains.stream()
                            .filter(domain -> matches(domain, profilesByDomain.getOrDefault(normalizeCode(domain.getCode()), List.of()), query, status, type, profileKind))
                            .toList();

                    return versionsMono.flatMap(versionsById -> Flux.fromIterable(filteredDomains)
                            .concatMap(domain -> buildRow(
                                    domain,
                                    domainsByCode,
                                    activeMetricCounts,
                                    selectPrimaryProfile(profilesByDomain.getOrDefault(normalizeCode(domain.getCode()), List.of())).orElse(null),
                                    versionsById
                            ))
                            .collectList()
                            .flatMap(allRows -> {
                                String selectedDomainCode = selectDomainCode(allRows, domains, domainCode);
                                MetricDomainOverviewResponse.MetricDomainRowDto selectedRow = allRows.stream()
                                        .filter(row -> equalsIgnoreCase(row.domainCode(), selectedDomainCode))
                                        .findFirst()
                                        .orElse(null);
                                List<MetricDomainOverviewResponse.MetricDomainRowDto> pageRows = allRows.stream()
                                        .skip(safeOffset)
                                        .limit(safeLimit)
                                        .toList();
                                Mono<Optional<MetricDomainOverviewResponse.MetricDomainInspectorDto>> inspectorMono = selectedRow == null
                                        ? Mono.just(Optional.empty())
                                        : buildInspector(projectId, selectedRow, environment).map(Optional::of);
                                return inspectorMono.map(inspector -> MetricDomainOverviewResponse.builder()
                                        .domains(pageRows)
                                        .selectedDomainCode(selectedDomainCode)
                                        .inspector(inspector.orElse(null))
                                        .summary(summary(allRows))
                                        .filters(filters(domains, profiles, inspector.map(MetricDomainOverviewResponse.MetricDomainInspectorDto::environmentOverrides).orElse(List.of()), environment))
                                        .build());
                            }));
                });
    }

    private Map<String, Integer> metricDomainCounts(List<AgentOpsMetricDefinition> metrics) {
        if (metrics == null || metrics.isEmpty()) {
            return Map.of();
        }
        return metrics.stream()
                .flatMap(metric -> MetricDomainCodes.normalizeAll(jsonService.toStringList(metric.getDomains())).stream())
                .collect(Collectors.groupingBy(
                        Function.identity(),
                        LinkedHashMap::new,
                        Collectors.collectingAndThen(Collectors.counting(), Long::intValue)
                ));
    }

    private List<AgentOpsEvaluationDomain> mergeDomains(
            List<AgentOpsEvaluationDomain> domains,
            Set<String> metricDomainCodes
    ) {
        LinkedHashMap<String, AgentOpsEvaluationDomain> byCode = new LinkedHashMap<>();
        domains.stream()
                .map(this::normalizeDomain)
                .filter(domain -> !isBlank(domain.getCode()))
                .forEach(domain -> byCode.putIfAbsent(domain.getCode(), domain));
        metricDomainCodes.stream()
                .map(MetricDomainCodes::normalize)
                .filter(code -> code != null && !code.isBlank())
                .forEach(code -> byCode.putIfAbsent(code, metricOnlyDomain(code)));
        return byCode.values().stream()
                .sorted(Comparator
                        .comparingInt(AgentOpsEvaluationDomain::getSortOrder)
                        .thenComparing(AgentOpsEvaluationDomain::getName, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    private AgentOpsEvaluationDomain normalizeDomain(AgentOpsEvaluationDomain domain) {
        String code = MetricDomainCodes.normalize(domain.getCode());
        return AgentOpsEvaluationDomain.builder()
                .id(domain.getId())
                .code(code)
                .name(MetricDomainCodes.displayName(code, domain.getName()))
                .description(domain.getDescription())
                .parentCode(MetricDomainCodes.normalize(domain.getParentCode()))
                .domainType(MetricDomainCodes.normalizeType(domain.getDomainType()))
                .sortOrder(domain.getSortOrder())
                .status(defaultString(domain.getStatus(), "active"))
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .build();
    }

    private AgentOpsEvaluationDomain metricOnlyDomain(String code) {
        return AgentOpsEvaluationDomain.builder()
                .code(code)
                .name(code)
                .description("Домен указан в метриках, но отсутствует в agentops_evaluation_domains.")
                .domainType("business")
                .sortOrder(Integer.MAX_VALUE)
                .status("unregistered")
                .build();
    }

    private Mono<MetricDomainOverviewResponse.MetricDomainRowDto> buildRow(
            AgentOpsEvaluationDomain domain,
            Map<String, AgentOpsEvaluationDomain> domainsByCode,
            Map<String, Integer> activeMetricCounts,
            AgentOpsEvaluationModel profile,
            Map<UUID, AgentOpsEvaluationModelVersion> versionsById
    ) {
        UUID versionId = profile == null ? null : selectedVersionId(profile);
        AgentOpsEvaluationModelVersion version = versionId == null ? null : versionsById.get(versionId);
        if (versionId == null) {
            return Mono.just(toRow(domain, domainsByCode, activeMetricCounts, profile, version, null));
        }
        return configurationService.getConfiguration(versionId)
                .map(configuration -> toRow(domain, domainsByCode, activeMetricCounts, profile, version, configuration));
    }

    private MetricDomainOverviewResponse.MetricDomainRowDto toRow(
            AgentOpsEvaluationDomain domain,
            Map<String, AgentOpsEvaluationDomain> domainsByCode,
            Map<String, Integer> activeMetricCounts,
            AgentOpsEvaluationModel profile,
            AgentOpsEvaluationModelVersion version,
            EvaluationModelConfigurationResponse configuration
    ) {
        String domainType = normalizeDomainType(domain.getDomainType(), domain.getCode());
        AgentOpsEvaluationDomain parent = isBlank(domain.getParentCode())
                ? null
                : domainsByCode.get(domain.getParentCode().toLowerCase(Locale.ROOT));
        int configuredMetricCount = configuration == null || configuration.rules() == null
                ? 0
                : (int) configuration.rules().stream().filter(EvaluationModelRuleResponse::included).count();
        int activeMetricCount = Math.max(
                activeMetricCounts.getOrDefault(MetricDomainCodes.normalize(domain.getCode()), 0),
                configuredMetricCount
        );
        int overrideCount = profile == null ? 0 : profile.getOverrideCountCache();
        int conflictCount = profile == null ? 0 : profile.getConflictCountCache();
        OffsetDateTime lastChangedAt = latest(domain.getUpdatedAt(), profile == null ? null : profile.getUpdatedAt(), version == null ? null : version.getUpdatedAt());

        return MetricDomainOverviewResponse.MetricDomainRowDto.builder()
                .domainId(domain.getId())
                .domainCode(domain.getCode())
                .domainName(domain.getName())
                .description(domain.getDescription())
                .domainType(domainType)
                .domainTypeLabel(domainTypeLabel(domainType))
                .parentDomainCode(domain.getParentCode())
                .parentDomainName(parent == null ? null : parent.getName())
                .activeMetricCount(activeMetricCount)
                .scoringModelLabel(scoringModelLabel(profile, version))
                .selectedProfileId(profile == null ? null : profile.getId())
                .selectedVersionId(version == null ? null : version.getId())
                .thresholds(thresholds(configuration))
                .verdictPolicyLabel(verdictPolicyLabel(configuration))
                .inheritance(inheritanceSummary(profile, activeMetricCount, overrideCount))
                .overrideCount(overrideCount)
                .conflictCount(conflictCount)
                .lastChangedAt(lastChangedAt)
                .status(defaultString(domain.getStatus(), "active"))
                .build();
    }

    private Mono<MetricDomainOverviewResponse.MetricDomainInspectorDto> buildInspector(
            UUID projectId,
            MetricDomainOverviewResponse.MetricDomainRowDto row,
            String environment
    ) {
        Mono<DomainProfilesWorkspaceResponse> workspaceMono = domainProfileQueryService.getWorkspace(
                projectId,
                row.domainCode(),
                row.selectedProfileId(),
                environment
        );
        Mono<Optional<EvaluationModelConfigurationResponse>> configurationMono = row.selectedVersionId() == null
                ? Mono.just(Optional.empty())
                : configurationService.getConfiguration(row.selectedVersionId())
                        .map(Optional::of);
        Mono<Optional<AgentOpsScorecard>> latestScorecardMono = row.selectedVersionId() == null
                ? Mono.just(Optional.empty())
                : scorecardRepository.findLatest(row.selectedVersionId(), projectId, null, null, null)
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty());

        return Mono.zip(workspaceMono, configurationMono, latestScorecardMono)
                .flatMap(tuple -> {
                    DomainProfilesWorkspaceResponse workspace = tuple.getT1();
                    Optional<EvaluationModelConfigurationResponse> configuration = tuple.getT2();
                    Optional<AgentOpsScorecard> latestScorecard = tuple.getT3();
                    List<UUID> versionIds = workspace.profiles().stream()
                            .map(DomainProfilesWorkspaceResponse.ProfileDto::selectedVersionId)
                            .filter(Objects::nonNull)
                            .toList();
                    Mono<Map<UUID, AgentOpsEvaluationModelVersion>> versionsMono = versionIds.isEmpty()
                            ? Mono.just(Map.of())
                            : versionRepository.findAllById(versionIds).collectMap(AgentOpsEvaluationModelVersion::getId);
                    return versionsMono.flatMap(versionsById -> {
                        List<MetricDomainOverviewResponse.RelatedEvaluationProfileDto> relatedProfiles = workspace.profiles().stream()
                                .map(profile -> toRelatedProfile(profile, versionsById.get(profile.selectedVersionId())))
                                .toList();
                        return history(projectId, row, relatedProfiles)
                                .map(history -> MetricDomainOverviewResponse.MetricDomainInspectorDto.builder()
                                        .domain(row)
                                        .relatedProfiles(relatedProfiles)
                                        .supportedAgentTypes(workspace.inspector() == null ? List.of() : workspace.inspector().supportedAgentTypes())
                                        .metricGroups(metricGroups(workspace, configuration.orElse(null)))
                                        .scoringModel(scoringModel(configuration.orElse(null), latestScorecard.orElse(null)))
                                        .hardGates(hardGates(configuration.orElse(null)))
                                        .conflicts(workspace.inspector() == null ? List.of() : workspace.inspector().conflicts())
                                        .environmentOverrides(workspace.inspector() == null ? List.of() : workspace.inspector().environmentOverrides())
                                        .history(history)
                                        .editable(true)
                                        .build());
                    });
                });
    }

    private List<MetricDomainOverviewResponse.MetricDomainGroupAssignmentDto> metricGroups(
            DomainProfilesWorkspaceResponse workspace,
            EvaluationModelConfigurationResponse configuration
    ) {
        if (workspace.matrix() != null && workspace.matrix().groups() != null && !workspace.matrix().groups().isEmpty()) {
            return workspace.matrix().groups().stream()
                    .map(group -> {
                        EvaluationModelGroupRuleResponse rule = group.rule();
                        List<MetricDomainOverviewResponse.MetricDomainMetricDto> metrics = group.metrics() == null ? List.of() : group.metrics().stream()
                                .map(metric -> toMetric(metric.rule()))
                                .toList();
                        return MetricDomainOverviewResponse.MetricDomainGroupAssignmentDto.builder()
                                .groupId(rule.groupId())
                                .groupCode(rule.groupCode())
                                .groupName(rule.groupName())
                                .groupColor(rule.groupColor())
                                .groupIcon(rule.groupIcon())
                                .weightPercent(rule.weightPercent())
                                .metricCount((int) metrics.stream().filter(MetricDomainOverviewResponse.MetricDomainMetricDto::included).count())
                                .metrics(metrics)
                                .build();
                    })
                    .toList();
        }
        if (configuration == null || configuration.weightTree() == null || configuration.weightTree().groups() == null) {
            return List.of();
        }
        return configuration.weightTree().groups().stream()
                .map(group -> MetricDomainOverviewResponse.MetricDomainGroupAssignmentDto.builder()
                        .groupId(group.groupId())
                        .groupCode(group.groupCode())
                        .groupName(group.groupName())
                        .groupColor(group.groupColor())
                        .groupIcon(group.groupIcon())
                        .weightPercent(group.weightPercent())
                        .metricCount(group.metrics() == null ? 0 : (int) group.metrics().stream().filter(EvaluationModelConfigurationResponse.WeightMetricDto::included).count())
                        .metrics(group.metrics() == null ? List.of() : group.metrics().stream()
                                .map(metric -> MetricDomainOverviewResponse.MetricDomainMetricDto.builder()
                                        .metricId(metric.metricId())
                                        .metricCode(metric.metricCode())
                                        .metricName(metric.metricName())
                                        .weightPercent(metric.weightPercent())
                                        .hardGate(metric.hardGate())
                                        .hardGateAction(metric.hardGateAction())
                                        .severity(metric.severity())
                                        .included(metric.included())
                                        .build())
                                .toList())
                        .build())
                .toList();
    }

    private MetricDomainOverviewResponse.MetricDomainMetricDto toMetric(EvaluationModelRuleResponse rule) {
        return MetricDomainOverviewResponse.MetricDomainMetricDto.builder()
                .metricId(rule.metricId())
                .metricCode(rule.metricCode())
                .metricName(rule.metricName())
                .weightPercent(rule.weightPercent())
                .targetValue(rule.targetValue())
                .warnThreshold(rule.warnThreshold())
                .failThreshold(rule.failThreshold())
                .hardGate(rule.hardGate())
                .hardGateAction(rule.hardGateAction())
                .severity(rule.severity())
                .included(rule.included())
                .build();
    }

    private MetricDomainOverviewResponse.MetricDomainScoringModelDto scoringModel(
            EvaluationModelConfigurationResponse configuration,
            AgentOpsScorecard latestScorecard
    ) {
        if (configuration == null || configuration.version() == null) {
            return null;
        }
        return MetricDomainOverviewResponse.MetricDomainScoringModelDto.builder()
                .modelId(configuration.model() == null ? null : configuration.model().id())
                .modelVersionId(configuration.version().id())
                .version(configuration.version().version())
                .versionStatus(configuration.version().status())
                .formula(configuration.version().formula())
                .totalWeightPercent(configuration.weightTree() == null ? BigDecimal.ZERO : configuration.weightTree().totalWeightPercent())
                .scoreScale(configuration.formulaPreview() == null ? null : configuration.formulaPreview().scoreScale())
                .verdictRanges(configuration.verdictRanges() == null ? List.of() : configuration.verdictRanges().stream()
                        .map(range -> MetricDomainOverviewResponse.VerdictRangeDto.builder()
                                .verdict(range.verdict())
                                .minInclusive(range.minInclusive())
                                .maxExclusive(range.maxExclusive())
                                .rule(range.rule())
                                .build())
                        .toList())
                .scoringSettings(configuration.scoringSettings())
                .latestSimulation(configuration.latestSimulation())
                .latestScorecard(toLatestScorecard(latestScorecard))
                .build();
    }

    private MetricDomainOverviewResponse.LatestScorecardDto toLatestScorecard(AgentOpsScorecard scorecard) {
        if (scorecard == null) {
            return null;
        }
        return MetricDomainOverviewResponse.LatestScorecardDto.builder()
                .id(scorecard.getId())
                .runId(scorecard.getRunId())
                .agentName(scorecard.getAgentName())
                .agentLevel(scorecard.getAgentLevel())
                .totalScore(scorecard.getTotalScore())
                .verdict(scorecard.getVerdict())
                .calculatedAt(scorecard.getCalculatedAt())
                .build();
    }

    private List<MetricDomainOverviewResponse.HardGateDto> hardGates(EvaluationModelConfigurationResponse configuration) {
        if (configuration == null) {
            return List.of();
        }
        List<MetricDomainOverviewResponse.HardGateDto> groupGates = configuration.groupRules() == null ? List.of() : configuration.groupRules().stream()
                .filter(EvaluationModelGroupRuleResponse::hardGate)
                .map(rule -> MetricDomainOverviewResponse.HardGateDto.builder()
                        .ruleId(rule.id())
                        .ruleKind("group")
                        .name(rule.groupName())
                        .action(rule.hardGateAction())
                        .severity(rule.severity())
                        .gateMode(rule.gateMode())
                        .warnThreshold(rule.warnThreshold())
                        .failThreshold(rule.failThreshold())
                        .build())
                .toList();
        List<MetricDomainOverviewResponse.HardGateDto> metricGates = configuration.rules() == null ? List.of() : configuration.rules().stream()
                .filter(EvaluationModelRuleResponse::hardGate)
                .map(rule -> MetricDomainOverviewResponse.HardGateDto.builder()
                        .ruleId(rule.id())
                        .ruleKind("metric")
                        .name(rule.metricName())
                        .action(rule.hardGateAction())
                        .severity(rule.severity())
                        .gateMode(rule.gateMode())
                        .warnThreshold(rule.warnThreshold())
                        .failThreshold(rule.failThreshold())
                        .build())
                .toList();
        return Stream.concat(groupGates.stream(), metricGates.stream()).toList();
    }

    private Mono<List<MetricDomainOverviewResponse.MetricDomainHistoryEventDto>> history(
            UUID projectId,
            MetricDomainOverviewResponse.MetricDomainRowDto row,
            List<MetricDomainOverviewResponse.RelatedEvaluationProfileDto> profiles
    ) {
        Flux<AgentOpsAuditEvent> domainEvents = auditEventRepository.findDomainAuditEvents(
                projectId,
                row.domainId(),
                row.domainCode(),
                HISTORY_LIMIT
        );
        Flux<AgentOpsAuditEvent> profileEvents = Flux.fromIterable(profiles)
                .flatMap(profile -> auditEventRepository.findAuditEvents("evaluation_domain_profile", profile.id(), 5));
        Flux<AgentOpsAuditEvent> versionEvents = Flux.fromIterable(profiles)
                .map(MetricDomainOverviewResponse.RelatedEvaluationProfileDto::selectedVersionId)
                .filter(Objects::nonNull)
                .flatMap(versionId -> auditEventRepository.findAuditEvents("evaluation_model_version", versionId, 5));
        return Flux.concat(domainEvents, profileEvents, versionEvents)
                .sort(Comparator.comparing(AgentOpsAuditEvent::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .take(HISTORY_LIMIT)
                .map(this::toHistoryEvent)
                .collectList();
    }

    private MetricDomainOverviewResponse.MetricDomainHistoryEventDto toHistoryEvent(AgentOpsAuditEvent event) {
        return MetricDomainOverviewResponse.MetricDomainHistoryEventDto.builder()
                .id(event.getId())
                .entityType(event.getEntityType())
                .entityId(event.getEntityId())
                .action(event.getAction())
                .actor(event.getActor())
                .details(event.getDetails() == null ? null : event.getDetails().asString())
                .label(historyLabel(event))
                .createdAt(event.getCreatedAt())
                .build();
    }

    private MetricDomainOverviewResponse.RelatedEvaluationProfileDto toRelatedProfile(
            DomainProfilesWorkspaceResponse.ProfileDto profile,
            AgentOpsEvaluationModelVersion version
    ) {
        return MetricDomainOverviewResponse.RelatedEvaluationProfileDto.builder()
                .id(profile.id())
                .projectId(profile.projectId())
                .name(profile.name())
                .profileCode(profile.profileCode())
                .profileKind(profile.baseProfile() ? "base" : "profile")
                .status(profile.status())
                .baseProfile(profile.baseProfile())
                .starred(profile.starred())
                .overrideCount(profile.overrideCount())
                .conflictCount(profile.conflictCount())
                .draftVersionId(profile.draftVersionId())
                .publishedVersionId(profile.publishedVersionId())
                .selectedVersionId(profile.selectedVersionId())
                .selectedVersionStatus(version == null ? null : version.getStatus())
                .supportedAgentTypes(profile.supportedAgentTypes() == null ? List.of() : profile.supportedAgentTypes())
                .updatedAt(profile.updatedAt())
                .build();
    }

    private MetricDomainOverviewResponse.ThresholdBadgeSetDto thresholds(EvaluationModelConfigurationResponse configuration) {
        if (configuration == null || configuration.version() == null) {
            return MetricDomainOverviewResponse.ThresholdBadgeSetDto.builder().build();
        }
        EvaluationModelConfigurationResponse.VersionDto version = configuration.version();
        return MetricDomainOverviewResponse.ThresholdBadgeSetDto.builder()
                .excellent(version.verdictExcellentThreshold())
                .target(version.verdictTargetThreshold())
                .pass(version.verdictPassThreshold())
                .warn(version.verdictWarnThreshold())
                .fail(version.verdictFailThreshold())
                .build();
    }

    private MetricDomainOverviewResponse.InheritanceSummaryDto inheritanceSummary(
            AgentOpsEvaluationModel profile,
            int activeMetricCount,
            int overrideCount
    ) {
        if (profile == null || profile.getInheritsFromModelId() == null) {
            return MetricDomainOverviewResponse.InheritanceSummaryDto.builder()
                    .enabled(false)
                    .localCount(activeMetricCount)
                    .inheritedPercent(BigDecimal.ZERO)
                    .build();
        }
        int inheritedCount = Math.max(0, activeMetricCount - overrideCount);
        BigDecimal inheritedPercent = activeMetricCount == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(inheritedCount)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(activeMetricCount), 1, RoundingMode.HALF_UP);
        return MetricDomainOverviewResponse.InheritanceSummaryDto.builder()
                .enabled(true)
                .parentProfileId(profile.getInheritsFromModelId())
                .inheritedCount(inheritedCount)
                .localCount(Math.max(0, activeMetricCount - inheritedCount - overrideCount))
                .overriddenCount(overrideCount)
                .inheritedPercent(inheritedPercent)
                .build();
    }

    private String verdictPolicyLabel(EvaluationModelConfigurationResponse configuration) {
        if (configuration == null) {
            return "Не настроена";
        }
        boolean hasGroups = configuration.groupRules() != null && configuration.groupRules().stream().anyMatch(EvaluationModelGroupRuleResponse::included);
        String formula = configuration.version() == null ? null : configuration.version().formula();
        String normalizedFormula = defaultString(formula, "").toLowerCase(Locale.ROOT);
        if (normalizedFormula.contains("strict") || normalizedFormula.contains("all_critical")) {
            return "Строгий (все критические)";
        }
        if (hasGroups) {
            return "Большинство (взвешенное)";
        }
        return "Взвешенная сумма";
    }

    private String scoringModelLabel(AgentOpsEvaluationModel profile, AgentOpsEvaluationModelVersion version) {
        if (profile == null) {
            return "Нет профиля";
        }
        if (version == null || isBlank(version.getVersion())) {
            return profile.getName();
        }
        return profile.getName() + " " + version.getVersion();
    }

    private MetricDomainOverviewResponse.MetricDomainSummaryDto summary(List<MetricDomainOverviewResponse.MetricDomainRowDto> rows) {
        return MetricDomainOverviewResponse.MetricDomainSummaryDto.builder()
                .totalDomains(rows.size())
                .activeDomains((int) rows.stream().filter(row -> "active".equalsIgnoreCase(row.status())).count())
                .draftDomains((int) rows.stream().filter(row -> "draft".equalsIgnoreCase(row.status())).count())
                .businessDomains((int) rows.stream().filter(row -> "business".equalsIgnoreCase(row.domainType())).count())
                .technicalDomains((int) rows.stream().filter(row -> "technical".equalsIgnoreCase(row.domainType())).count())
                .internalDomains((int) rows.stream().filter(row -> "internal".equalsIgnoreCase(row.domainType())).count())
                .totalActiveMetrics(rows.stream().mapToInt(MetricDomainOverviewResponse.MetricDomainRowDto::activeMetricCount).sum())
                .totalConflicts(rows.stream().mapToInt(MetricDomainOverviewResponse.MetricDomainRowDto::conflictCount).sum())
                .build();
    }

    private MetricDomainOverviewResponse.MetricDomainFiltersDto filters(
            List<AgentOpsEvaluationDomain> domains,
            List<AgentOpsEvaluationModel> profiles,
            List<DomainProfilesWorkspaceResponse.EnvironmentOverrideDto> environmentOverrides,
            String selectedEnvironment
    ) {
        LinkedHashSet<String> statuses = domains.stream()
                .map(domain -> defaultString(domain.getStatus(), "active"))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        LinkedHashSet<String> profileKinds = profiles.stream()
                .map(profile -> defaultString(profile.getProfileKind(), "profile"))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        LinkedHashSet<String> environments = new LinkedHashSet<>();
        if (!isBlank(selectedEnvironment)) {
            environments.add(selectedEnvironment.trim());
        }
        if (environmentOverrides != null) {
            environmentOverrides.stream()
                    .map(DomainProfilesWorkspaceResponse.EnvironmentOverrideDto::environment)
                    .filter(value -> !isBlank(value))
                    .forEach(environments::add);
        }
        return MetricDomainOverviewResponse.MetricDomainFiltersDto.builder()
                .domainTypes(DOMAIN_TYPES)
                .statuses(List.copyOf(statuses))
                .environments(List.copyOf(environments))
                .profileKinds(List.copyOf(profileKinds))
                .build();
    }

    private boolean matches(
            AgentOpsEvaluationDomain domain,
            List<AgentOpsEvaluationModel> profiles,
            String query,
            String status,
            String type,
            String profileKind
    ) {
        if (!isBlank(status) && !status.trim().equalsIgnoreCase(defaultString(domain.getStatus(), "active"))) {
            return false;
        }
        if (!isBlank(type) && !type.trim().equalsIgnoreCase(normalizeDomainType(domain.getDomainType(), domain.getCode()))) {
            return false;
        }
        if (!isBlank(profileKind) && profiles.stream().noneMatch(profile -> profileKind.trim().equalsIgnoreCase(defaultString(profile.getProfileKind(), "profile")))) {
            return false;
        }
        if (isBlank(query)) {
            return true;
        }
        String normalizedQuery = query.trim().toLowerCase(Locale.ROOT);
        return contains(domain.getCode(), normalizedQuery)
                || contains(domain.getName(), normalizedQuery)
                || contains(domain.getDescription(), normalizedQuery)
                || profiles.stream().anyMatch(profile -> contains(profile.getName(), normalizedQuery) || contains(profile.getProfileCode(), normalizedQuery));
    }

    private Optional<AgentOpsEvaluationModel> selectPrimaryProfile(List<AgentOpsEvaluationModel> profiles) {
        return profiles.stream()
                .sorted(profileComparator())
                .findFirst();
    }

    private Comparator<AgentOpsEvaluationModel> profileComparator() {
        return Comparator
                .comparing((AgentOpsEvaluationModel profile) -> !"active".equalsIgnoreCase(defaultString(profile.getStatus(), "active")))
                .thenComparing(AgentOpsEvaluationModel::isBaseProfile, Comparator.reverseOrder())
                .thenComparing(AgentOpsEvaluationModel::isStarred, Comparator.reverseOrder())
                .thenComparing(AgentOpsEvaluationModel::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(AgentOpsEvaluationModel::getName, Comparator.nullsLast(String::compareToIgnoreCase));
    }

    private UUID selectedVersionId(AgentOpsEvaluationModel profile) {
        if (profile == null) {
            return null;
        }
        if (profile.getDraftVersionId() != null) {
            return profile.getDraftVersionId();
        }
        return profile.getPublishedVersionId();
    }

    private String selectDomainCode(
            List<MetricDomainOverviewResponse.MetricDomainRowDto> rows,
            List<AgentOpsEvaluationDomain> domains,
            String requestedDomainCode
    ) {
        if (!isBlank(requestedDomainCode)) {
            String normalized = MetricDomainCodes.normalize(requestedDomainCode);
            boolean exists = rows.stream().anyMatch(row -> equalsIgnoreCase(row.domainCode(), normalized))
                    || domains.stream().anyMatch(domain -> equalsIgnoreCase(domain.getCode(), normalized));
            if (exists) {
                return normalized;
            }
        }
        return rows.stream()
                .findFirst()
                .map(MetricDomainOverviewResponse.MetricDomainRowDto::domainCode)
                .orElse(null);
    }

    private String normalizeDomainType(String value, String domainCode) {
        return MetricDomainCodes.normalizeType(value);
    }

    private String domainTypeLabel(String domainType) {
        return switch (defaultString(domainType, "business")) {
            case "technical" -> "Технический";
            case "internal" -> "Внутренний";
            default -> "Бизнес";
        };
    }

    private String historyLabel(AgentOpsAuditEvent event) {
        String action = defaultString(event.getAction(), "update");
        String entityType = defaultString(event.getEntityType(), "entity");
        return switch (action) {
            case "create" -> "Создание " + entityLabel(entityType);
            case "publish" -> "Публикация " + entityLabel(entityType);
            case "validate" -> "Валидация " + entityLabel(entityType);
            case "simulate" -> "Симуляция " + entityLabel(entityType);
            default -> "Изменение " + entityLabel(entityType);
        };
    }

    private String entityLabel(String entityType) {
        return switch (entityType) {
            case "evaluation_domain" -> "домена";
            case "evaluation_domain_profile", "evaluation_model" -> "профиля";
            case "evaluation_model_version" -> "версии модели";
            case "evaluation_rule_environment_override" -> "переопределения окружения";
            default -> "объекта";
        };
    }

    private OffsetDateTime latest(OffsetDateTime... values) {
        OffsetDateTime latest = null;
        for (OffsetDateTime value : values) {
            if (value != null && (latest == null || value.isAfter(latest))) {
                latest = value;
            }
        }
        return latest;
    }

    private boolean contains(String value, String normalizedQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    private boolean equalsIgnoreCase(String left, String right) {
        if (left == null || right == null) {
            return left == right;
        }
        return left.equalsIgnoreCase(right);
    }

    private String normalizeCode(String value) {
        return defaultString(value, "").trim().toLowerCase(Locale.ROOT);
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
