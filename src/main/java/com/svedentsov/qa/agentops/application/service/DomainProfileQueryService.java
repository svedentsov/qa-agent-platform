package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfileAgentType;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationRuleEnvironmentOverride;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfileAgentTypeRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationRuleEnvironmentOverrideRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDomainLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDomainLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DomainProfileQueryService {

    private static final String UNKNOWN_ENVIRONMENT = "unknown";

    private final AgentOpsEvaluationDomainRepository domainRepository;
    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsEvaluationProfileAgentTypeRepository agentTypeRepository;
    private final AgentOpsEvaluationRuleEnvironmentOverrideRepository overrideRepository;
    private final AgentOpsMetricDomainLinkRepository metricDomainLinkRepository;
    private final EvaluationModelQueryService evaluationModelQueryService;
    private final AgentRegistryService agentRegistryService;
    private final DomainProfileConflictService conflictService;
    private final DomainProfilePreviewService previewService;

    public Mono<DomainProfilesWorkspaceResponse> getWorkspace(
            UUID projectId,
            String domainCode,
            UUID profileId,
            String environment
    ) {
        Mono<List<AgentOpsEvaluationDomain>> domainsMono = domainRepository.findActive().collectList();
        Mono<List<AgentOpsEvaluationModel>> profilesMono = modelRepository.findDomainProfiles(projectId, null).collectList();
        Mono<List<String>> environmentsMono = overrideRepository.findDistinctEnvironments().collectList();

        return Mono.zip(domainsMono, profilesMono, environmentsMono)
                .flatMap(tuple -> {
                    List<AgentOpsEvaluationDomain> domains = tuple.getT1();
                    List<AgentOpsEvaluationModel> allProfiles = tuple.getT2();
                    List<String> environments = environmentsForResponse(tuple.getT3(), environment);
                    String selectedEnvironment = selectEnvironment(environment, environments);
                    String selectedDomain = selectDomainCode(domains, allProfiles, domainCode);
                    List<AgentOpsEvaluationModel> domainProfiles = allProfiles.stream()
                            .filter(profile -> selectedDomain.equalsIgnoreCase(defaultString(profile.getDomainCode(), "universal")))
                            .sorted(profileComparator())
                            .toList();
                    AgentOpsEvaluationModel selectedProfile = selectProfile(domainProfiles, profileId).orElse(null);
                    return profileAgentTypes(allProfiles)
                            .flatMap(agentTypesByProfile -> buildWorkspace(
                                    projectId,
                                    domains,
                                    allProfiles,
                                    domainProfiles,
                                    selectedProfile,
                                    selectedDomain,
                                    selectedEnvironment,
                                    environments,
                                    agentTypesByProfile
                            ));
                });
    }

    private Mono<DomainProfilesWorkspaceResponse> buildWorkspace(
            UUID projectId,
            List<AgentOpsEvaluationDomain> domains,
            List<AgentOpsEvaluationModel> allProfiles,
            List<AgentOpsEvaluationModel> domainProfiles,
            AgentOpsEvaluationModel selectedProfile,
            String selectedDomain,
            String environment,
            List<String> environments,
            Map<UUID, List<String>> agentTypesByProfile
    ) {
        Map<UUID, AgentOpsEvaluationModel> modelsById = allProfiles.stream()
                .collect(Collectors.toMap(AgentOpsEvaluationModel::getId, Function.identity(), (left, right) -> left));
        List<DomainProfilesWorkspaceResponse.DomainDto> domainDtos = buildDomains(domains, allProfiles);
        List<DomainProfilesWorkspaceResponse.ProfileDto> profileDtos = domainProfiles.stream()
                .map(profile -> toProfileDto(profile, modelsById, agentTypesByProfile.getOrDefault(profile.getId(), List.of()), null))
                .toList();

        if (selectedProfile == null) {
            DomainProfilesWorkspaceResponse.ProfileMatrixDto emptyMatrix = emptyMatrix();
            return Mono.just(DomainProfilesWorkspaceResponse.builder()
                    .domains(domainDtos)
                    .profiles(profileDtos)
                    .environments(environments)
                    .selectedDomainCode(selectedDomain)
                    .selectedEnvironment(environment)
                    .matrix(emptyMatrix)
                    .inspector(DomainProfilesWorkspaceResponse.ProfileInspectorDto.builder()
                            .supportedAgentTypes(agentCatalog(Set.of()))
                            .conflicts(List.of())
                            .environmentOverrides(List.of())
                            .auditHighlights(List.of())
                            .build())
                    .preview(previewService.build(null, emptyMatrix, environment))
                    .build());
        }

        UUID versionId = selectedVersionId(selectedProfile);
        if (versionId == null) {
            DomainProfilesWorkspaceResponse.ProfileDto selectedProfileDto = toProfileDto(
                    selectedProfile,
                    modelsById,
                    agentTypesByProfile.getOrDefault(selectedProfile.getId(), List.of()),
                    null
            );
            DomainProfilesWorkspaceResponse.ProfileMatrixDto emptyMatrix = emptyMatrix();
            return Mono.just(DomainProfilesWorkspaceResponse.builder()
                    .domains(domainDtos)
                    .profiles(profileDtos)
                    .environments(environments)
                    .selectedProfileId(selectedProfile.getId())
                    .selectedDomainCode(selectedDomain)
                    .selectedEnvironment(environment)
                    .matrix(emptyMatrix)
                    .inspector(DomainProfilesWorkspaceResponse.ProfileInspectorDto.builder()
                            .profile(selectedProfileDto)
                            .supportedAgentTypes(agentCatalog(Set.copyOf(selectedProfileDto.supportedAgentTypes())))
                            .conflicts(List.of())
                            .environmentOverrides(List.of())
                            .auditHighlights(List.of("У профиля нет черновой или опубликованной версии."))
                            .build())
                    .preview(previewService.build(selectedProfileDto, emptyMatrix, environment))
                    .build());
        }

        return buildMatrix(selectedProfile, versionId, environment, agentTypesByProfile.getOrDefault(selectedProfile.getId(), List.of()))
                .map(matrixBundle -> {
                    DomainProfilesWorkspaceResponse.ProfileDto selectedProfileDto = toProfileDto(
                            selectedProfile,
                            modelsById,
                            agentTypesByProfile.getOrDefault(selectedProfile.getId(), List.of()),
                            matrixBundle.version()
                    );
                    DomainProfilesWorkspaceResponse.ProfileInspectorDto inspector = DomainProfilesWorkspaceResponse.ProfileInspectorDto.builder()
                            .profile(selectedProfileDto)
                            .supportedAgentTypes(agentCatalog(Set.copyOf(selectedProfileDto.supportedAgentTypes())))
                            .conflicts(matrixBundle.matrix().conflicts())
                            .environmentOverrides(matrixBundle.overrides())
                            .auditHighlights(auditHighlights(selectedProfile, matrixBundle.matrix()))
                            .build();
                    return DomainProfilesWorkspaceResponse.builder()
                            .domains(domainDtos)
                            .profiles(profileDtos.stream()
                                    .map(profile -> profile.id().equals(selectedProfile.getId()) ? selectedProfileDto : profile)
                                    .toList())
                            .environments(environments)
                            .selectedProfileId(selectedProfile.getId())
                            .selectedDomainCode(selectedDomain)
                            .selectedEnvironment(environment)
                            .matrix(matrixBundle.matrix())
                            .inspector(inspector)
                            .preview(previewService.build(selectedProfileDto, matrixBundle.matrix(), environment))
                            .build();
                });
    }

    private Mono<MatrixBundle> buildMatrix(
            AgentOpsEvaluationModel profile,
            UUID versionId,
            String environment,
            List<String> supportedAgentTypes
    ) {
        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(versionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия профиля оценки не найдена: " + versionId)));
        Mono<List<AgentOpsEvaluationModelMetricRule>> rawRulesMono = ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)
                .collectList()
                .cache();
        Mono<List<AgentOpsEvaluationModelGroupRule>> rawGroupRulesMono = groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)
                .collectList();
        Mono<List<AgentOpsEvaluationRuleEnvironmentOverride>> overridesMono = UNKNOWN_ENVIRONMENT.equalsIgnoreCase(defaultString(environment, UNKNOWN_ENVIRONMENT))
                ? Mono.just(List.of())
                : overrideRepository
                        .findByModelVersionIdAndEnvironment(versionId, environment)
                        .collectList();
        Mono<ParentSnapshot> parentSnapshotMono = parentSnapshot(profile);
        Mono<List<AgentOpsMetricDomainLink>> metricDomainLinksMono = rawRulesMono
                .flatMapMany(rawRules -> Flux.fromIterable(rawRules)
                        .map(AgentOpsEvaluationModelMetricRule::getMetricId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .flatMap(metricDomainLinkRepository::findByMetricId))
                .collectList();

        return Mono.zip(versionMono, rawRulesMono, rawGroupRulesMono, overridesMono, parentSnapshotMono, metricDomainLinksMono)
                .flatMap(tuple -> Mono.zip(
                                evaluationModelQueryService.mapRules(tuple.getT2()),
                                evaluationModelQueryService.mapGroupRules(tuple.getT3())
                        )
                        .map(mapped -> {
                            AgentOpsEvaluationModelVersion version = tuple.getT1();
                            List<AgentOpsEvaluationModelMetricRule> rawRules = tuple.getT2();
                            List<AgentOpsEvaluationModelGroupRule> rawGroupRules = tuple.getT3();
                            List<AgentOpsEvaluationRuleEnvironmentOverride> overrides = tuple.getT4();
                            ParentSnapshot parentSnapshot = tuple.getT5();
                            List<AgentOpsMetricDomainLink> metricDomainLinks = tuple.getT6();
                            List<EvaluationModelRuleResponse> rules = mapped.getT1();
                            List<EvaluationModelGroupRuleResponse> groupRules = mapped.getT2();
                            return matrixBundle(
                                    profile.getDomainCode(),
                                    version,
                                    rawRules,
                                    rawGroupRules,
                                    rules,
                                    groupRules,
                                    overrides,
                                    parentSnapshot,
                                    metricDomainLinks,
                                    supportedAgentTypes
                            );
                        }));
    }

    private MatrixBundle matrixBundle(
            String profileDomainCode,
            AgentOpsEvaluationModelVersion version,
            List<AgentOpsEvaluationModelMetricRule> rawRules,
            List<AgentOpsEvaluationModelGroupRule> rawGroupRules,
            List<EvaluationModelRuleResponse> rules,
            List<EvaluationModelGroupRuleResponse> groupRules,
            List<AgentOpsEvaluationRuleEnvironmentOverride> overrides,
            ParentSnapshot parentSnapshot,
            List<AgentOpsMetricDomainLink> metricDomainLinks,
            List<String> supportedAgentTypes
    ) {
        Map<UUID, AgentOpsEvaluationModelMetricRule> rawRuleById = rawRules.stream()
                .filter(rule -> rule.getId() != null)
                .collect(Collectors.toMap(AgentOpsEvaluationModelMetricRule::getId, Function.identity()));
        Map<UUID, EvaluationModelRuleResponse> ruleResponseById = rules.stream()
                .filter(rule -> rule.id() != null)
                .collect(Collectors.toMap(EvaluationModelRuleResponse::id, Function.identity(), (left, right) -> left));
        Map<String, AgentOpsEvaluationRuleEnvironmentOverride> overrideByKey = overrides.stream()
                .filter(override -> override.getRuleId() != null)
                .collect(Collectors.toMap(this::overrideKey, Function.identity(), (left, right) -> left));
        Map<UUID, List<EvaluationModelRuleResponse>> rulesByGroup = rules.stream()
                .filter(rule -> rule.groupId() != null)
                .collect(Collectors.groupingBy(EvaluationModelRuleResponse::groupId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AgentOpsMetricDomainLink>> domainLinksByMetricId = metricDomainLinks.stream()
                .filter(link -> link.getMetricId() != null)
                .collect(Collectors.groupingBy(AgentOpsMetricDomainLink::getMetricId, LinkedHashMap::new, Collectors.toList()));

        List<DomainProfilesWorkspaceResponse.GroupRowDto> groups = groupRules.stream()
                .map(groupRule -> {
                    AgentOpsEvaluationModelGroupRule rawGroupRule = rawGroupRules.stream()
                            .filter(raw -> Objects.equals(raw.getId(), groupRule.id()))
                            .findFirst()
                            .orElse(null);
                    String origin = groupOrigin(rawGroupRule, parentSnapshot);
                    List<DomainProfilesWorkspaceResponse.MetricRowDto> metricRows = rulesByGroup
                            .getOrDefault(groupRule.groupId(), List.of())
                            .stream()
                            .map(rule -> metricRow(
                                    rule,
                                    rawRuleById.get(rule.id()),
                                    parentSnapshot,
                                    overrideByKey.get(key("metric", rule.id())),
                                    domainLinksByMetricId.getOrDefault(rule.metricId(), List.of())
                            ))
                            .toList();
                    AgentOpsEvaluationRuleEnvironmentOverride groupOverride = overrideByKey.get(key("group", groupRule.id()));
                    return DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                            .rule(groupRule)
                            .origin(origin)
                            .overridden("overridden".equals(origin) || groupOverride != null)
                            .conflict(false)
                            .environmentOverride(toOverrideDto(groupOverride))
                            .metrics(metricRows)
                            .build();
                })
                .toList();

        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = conflictService.detect(groups, supportedAgentTypes, profileDomainCode);
        Set<UUID> conflictRuleIds = conflicts.stream()
                .map(DomainProfilesWorkspaceResponse.ConflictDto::ruleId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<UUID> domainMismatchRuleIds = conflicts.stream()
                .filter(conflict -> "METRIC_DOMAIN_MISMATCH".equals(conflict.code()))
                .map(DomainProfilesWorkspaceResponse.ConflictDto::ruleId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<DomainProfilesWorkspaceResponse.GroupRowDto> markedGroups = groups.stream()
                .map(group -> DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                        .rule(group.rule())
                        .origin(group.origin())
                        .overridden(group.overridden())
                        .conflict(conflictRuleIds.contains(group.rule().id()))
                        .environmentOverride(group.environmentOverride())
                        .metrics(group.metrics().stream()
                                .map(row -> DomainProfilesWorkspaceResponse.MetricRowDto.builder()
                                        .rule(row.rule())
                                        .origin(row.origin())
                                        .overridden(row.overridden())
                                        .conflict(conflictRuleIds.contains(row.rule().id()))
                                        .domainMismatch(domainMismatchRuleIds.contains(row.rule().id()))
                                        .catalogDomains(row.catalogDomains())
                                        .escalationTarget(row.escalationTarget())
                                        .escalationPolicy(row.escalationPolicy())
                                        .escalationSlaMinutes(row.escalationSlaMinutes())
                                        .environmentOverride(row.environmentOverride())
                                        .build())
                                .toList())
                        .build())
                .toList();
        int overriddenCount = (int) markedGroups.stream()
                .flatMap(group -> group.metrics().stream())
                .filter(DomainProfilesWorkspaceResponse.MetricRowDto::overridden)
                .count();
        overriddenCount += (int) markedGroups.stream().filter(DomainProfilesWorkspaceResponse.GroupRowDto::overridden).count();
        DomainProfilesWorkspaceResponse.ProfileMatrixDto matrix = DomainProfilesWorkspaceResponse.ProfileMatrixDto.builder()
                .modelVersionId(version.getId())
                .version(version.getVersion())
                .status(version.getStatus())
                .groups(markedGroups)
                .conflicts(conflicts)
                .totals(DomainProfilesWorkspaceResponse.TotalsDto.builder()
                        .includedGroupWeight(sumGroupWeight(groupRules))
                        .includedMetricWeight(sumMetricWeight(rules))
                        .groupCount(groupRules.size())
                        .metricCount(rules.size())
                        .overriddenCount(overriddenCount)
                        .conflictCount(conflicts.size())
                        .build())
                .build();

        return new MatrixBundle(matrix, overrides.stream().map(this::toOverrideDto).toList(), version);
    }

    private DomainProfilesWorkspaceResponse.MetricRowDto metricRow(
            EvaluationModelRuleResponse rule,
            AgentOpsEvaluationModelMetricRule rawRule,
            ParentSnapshot parentSnapshot,
            AgentOpsEvaluationRuleEnvironmentOverride override,
            List<AgentOpsMetricDomainLink> catalogDomains
    ) {
        String origin = metricOrigin(rawRule, parentSnapshot);
        return DomainProfilesWorkspaceResponse.MetricRowDto.builder()
                .rule(rule)
                .origin(origin)
                .overridden("overridden".equals(origin) || override != null)
                .conflict(false)
                .domainMismatch(false)
                .catalogDomains(catalogDomains.stream()
                        .sorted(Comparator.comparing(AgentOpsMetricDomainLink::getDomainCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                        .map(link -> DomainProfilesWorkspaceResponse.MetricDomainDto.builder()
                                .code(link.getDomainCode())
                                .name(link.getDomainName())
                                .build())
                        .toList())
                .escalationTarget(rawRule == null ? null : rawRule.getEscalationTarget())
                .escalationPolicy(rawRule == null ? null : rawRule.getEscalationPolicy())
                .escalationSlaMinutes(rawRule == null ? null : rawRule.getEscalationSlaMinutes())
                .environmentOverride(toOverrideDto(override))
                .build();
    }

    private Mono<ParentSnapshot> parentSnapshot(AgentOpsEvaluationModel profile) {
        if (profile.getInheritsFromModelId() == null) {
            return Mono.just(ParentSnapshot.empty());
        }
        return modelRepository.findById(profile.getInheritsFromModelId())
                .flatMap(parent -> {
                    UUID parentVersionId = selectedVersionId(parent);
                    if (parentVersionId == null) {
                        return Mono.just(ParentSnapshot.empty());
                    }
                    Mono<List<AgentOpsEvaluationModelMetricRule>> parentRules = ruleRepository
                            .findByModelVersionIdOrderBySortOrderAsc(parentVersionId)
                            .collectList();
                    Mono<List<AgentOpsEvaluationModelGroupRule>> parentGroups = groupRuleRepository
                            .findByModelVersionIdOrderBySortOrderAsc(parentVersionId)
                            .collectList();
                    return Mono.zip(parentRules, parentGroups)
                            .map(tuple -> new ParentSnapshot(
                                    tuple.getT1().stream()
                                            .collect(Collectors.toMap(AgentOpsEvaluationModelMetricRule::getMetricId, Function.identity(), (left, right) -> left)),
                                    tuple.getT2().stream()
                                            .collect(Collectors.toMap(AgentOpsEvaluationModelGroupRule::getGroupId, Function.identity(), (left, right) -> left))
                            ));
                })
                .defaultIfEmpty(ParentSnapshot.empty());
    }

    private String metricOrigin(AgentOpsEvaluationModelMetricRule rule, ParentSnapshot parentSnapshot) {
        if (rule == null || parentSnapshot.metricRulesByMetricId().isEmpty()) {
            return "local";
        }
        AgentOpsEvaluationModelMetricRule parent = parentSnapshot.metricRulesByMetricId().get(rule.getMetricId());
        if (parent == null) {
            return "local";
        }
        return sameMetricRule(rule, parent) ? "inherited" : "overridden";
    }

    private String groupOrigin(AgentOpsEvaluationModelGroupRule rule, ParentSnapshot parentSnapshot) {
        if (rule == null || parentSnapshot.groupRulesByGroupId().isEmpty()) {
            return "local";
        }
        AgentOpsEvaluationModelGroupRule parent = parentSnapshot.groupRulesByGroupId().get(rule.getGroupId());
        if (parent == null) {
            return "local";
        }
        return sameGroupRule(rule, parent) ? "inherited" : "overridden";
    }

    private boolean sameMetricRule(AgentOpsEvaluationModelMetricRule left, AgentOpsEvaluationModelMetricRule right) {
        return same(left.getWeightPercent(), right.getWeightPercent())
                && same(left.getWarnThreshold(), right.getWarnThreshold())
                && same(left.getFailThreshold(), right.getFailThreshold())
                && left.isHardGate() == right.isHardGate()
                && Objects.equals(left.getHardGateAction(), right.getHardGateAction())
                && left.isIncluded() == right.isIncluded();
    }

    private boolean sameGroupRule(AgentOpsEvaluationModelGroupRule left, AgentOpsEvaluationModelGroupRule right) {
        return same(left.getWeightPercent(), right.getWeightPercent())
                && same(left.getWarnThreshold(), right.getWarnThreshold())
                && same(left.getFailThreshold(), right.getFailThreshold())
                && left.isHardGate() == right.isHardGate()
                && Objects.equals(left.getHardGateAction(), right.getHardGateAction())
                && left.isIncluded() == right.isIncluded();
    }

    private boolean same(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            return left == right;
        }
        return left.compareTo(right) == 0;
    }

    private List<DomainProfilesWorkspaceResponse.DomainDto> buildDomains(
            List<AgentOpsEvaluationDomain> domains,
            List<AgentOpsEvaluationModel> profiles
    ) {
        Map<String, List<AgentOpsEvaluationModel>> profilesByDomain = profiles.stream()
                .collect(Collectors.groupingBy(profile -> defaultString(profile.getDomainCode(), "universal")));
        return domains.stream()
                .sorted(Comparator.comparingInt(AgentOpsEvaluationDomain::getSortOrder).thenComparing(AgentOpsEvaluationDomain::getName))
                .map(domain -> {
                    List<AgentOpsEvaluationModel> domainProfiles = profilesByDomain.getOrDefault(domain.getCode(), List.of());
                    return DomainProfilesWorkspaceResponse.DomainDto.builder()
                            .id(domain.getId())
                            .code(domain.getCode())
                            .name(domain.getName())
                            .description(domain.getDescription())
                            .parentCode(domain.getParentCode())
                            .sortOrder(domain.getSortOrder())
                            .profileCount(domainProfiles.size())
                            .conflictCount(domainProfiles.stream().mapToInt(AgentOpsEvaluationModel::getConflictCountCache).sum())
                            .build();
                })
                .toList();
    }

    private DomainProfilesWorkspaceResponse.ProfileDto toProfileDto(
            AgentOpsEvaluationModel profile,
            Map<UUID, AgentOpsEvaluationModel> modelsById,
            List<String> agentTypes,
            AgentOpsEvaluationModelVersion version
    ) {
        AgentOpsEvaluationModel parent = profile.getInheritsFromModelId() == null
                ? null
                : modelsById.get(profile.getInheritsFromModelId());
        return DomainProfilesWorkspaceResponse.ProfileDto.builder()
                .id(profile.getId())
                .projectId(profile.getProjectId())
                .name(profile.getName())
                .description(profile.getDescription())
                .status(profile.getStatus())
                .profileCode(profile.getProfileCode())
                .domainCode(defaultString(profile.getDomainCode(), "universal"))
                .inheritsFromModelId(profile.getInheritsFromModelId())
                .inheritsFromName(parent == null ? null : parent.getName())
                .baseProfile(profile.isBaseProfile())
                .starred(profile.isStarred())
                .overrideCount(profile.getOverrideCountCache())
                .conflictCount(profile.getConflictCountCache())
                .draftVersionId(profile.getDraftVersionId())
                .publishedVersionId(profile.getPublishedVersionId())
                .selectedVersionId(version == null ? selectedVersionId(profile) : version.getId())
                .supportedAgentTypes(agentTypes)
                .createdAt(profile.getCreatedAt())
                .updatedAt(profile.getUpdatedAt())
                .build();
    }

    private Mono<Map<UUID, List<String>>> profileAgentTypes(List<AgentOpsEvaluationModel> profiles) {
        if (profiles.isEmpty()) {
            return Mono.just(Map.of());
        }
        return Flux.fromIterable(profiles)
                .flatMap(profile -> agentTypeRepository.findByModelIdOrderByAgentTypeAsc(profile.getId())
                        .filter(AgentOpsEvaluationProfileAgentType::isSupported)
                        .map(AgentOpsEvaluationProfileAgentType::getAgentType)
                        .collectList()
                        .map(agentTypes -> Map.entry(profile.getId(), agentTypes)))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
    }

    private List<DomainProfilesWorkspaceResponse.SupportedAgentTypeDto> agentCatalog(Set<String> supportedAgentTypes) {
        return agentRegistryService.getAllAgents().stream()
                .map(definition -> agentTypeDto(definition, supportedAgentTypes.contains(definition.name())))
                .toList();
    }

    private DomainProfilesWorkspaceResponse.SupportedAgentTypeDto agentTypeDto(AgentDefinition definition, boolean supported) {
        return DomainProfilesWorkspaceResponse.SupportedAgentTypeDto.builder()
                .name(definition.name())
                .description(definition.description())
                .level(definition.level() == null ? null : definition.level().name())
                .category(definition.category() == null ? null : definition.category().name())
                .tags(definition.tags() == null ? List.of() : definition.tags())
                .supported(supported)
                .build();
    }

    private Optional<AgentOpsEvaluationModel> selectProfile(List<AgentOpsEvaluationModel> profiles, UUID profileId) {
        if (profiles.isEmpty()) {
            return Optional.empty();
        }
        if (profileId != null) {
            Optional<AgentOpsEvaluationModel> selected = profiles.stream()
                    .filter(profile -> profileId.equals(profile.getId()))
                    .findFirst();
            if (selected.isPresent()) {
                return selected;
            }
        }
        return profiles.stream().filter(AgentOpsEvaluationModel::isBaseProfile).findFirst()
                .or(() -> profiles.stream().findFirst());
    }

    private String selectDomainCode(
            List<AgentOpsEvaluationDomain> domains,
            List<AgentOpsEvaluationModel> profiles,
            String requestedDomain
    ) {
        if (requestedDomain != null && !requestedDomain.isBlank()) {
            return requestedDomain.trim().toLowerCase(java.util.Locale.ROOT);
        }
        return profiles.stream()
                .map(AgentOpsEvaluationModel::getDomainCode)
                .filter(code -> code != null && !code.isBlank())
                .findFirst()
                .orElseGet(() -> domains.stream()
                        .findFirst()
                        .map(AgentOpsEvaluationDomain::getCode)
                        .orElse("universal"));
    }

    private Comparator<AgentOpsEvaluationModel> profileComparator() {
        return Comparator.comparing(AgentOpsEvaluationModel::isBaseProfile).reversed()
                .thenComparing(AgentOpsEvaluationModel::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(AgentOpsEvaluationModel::getName, Comparator.nullsLast(String::compareToIgnoreCase));
    }

    private UUID selectedVersionId(AgentOpsEvaluationModel profile) {
        if (profile.getDraftVersionId() != null) {
            return profile.getDraftVersionId();
        }
        return profile.getPublishedVersionId();
    }

    private DomainProfilesWorkspaceResponse.ProfileMatrixDto emptyMatrix() {
        return DomainProfilesWorkspaceResponse.ProfileMatrixDto.builder()
                .groups(List.of())
                .conflicts(List.of())
                .totals(DomainProfilesWorkspaceResponse.TotalsDto.builder()
                        .includedGroupWeight(BigDecimal.ZERO)
                        .includedMetricWeight(BigDecimal.ZERO)
                        .groupCount(0)
                        .metricCount(0)
                        .overriddenCount(0)
                        .conflictCount(0)
                        .build())
                .build();
    }

    private List<String> auditHighlights(
            AgentOpsEvaluationModel profile,
            DomainProfilesWorkspaceResponse.ProfileMatrixDto matrix
    ) {
        return List.of(
                "Последнее изменение: " + defaultString(profile.getLastChangedBy(), defaultString(profile.getCreatedBy(), "неизвестно")),
                "Переопределений: " + matrix.totals().overriddenCount(),
                "Конфликтов: " + matrix.totals().conflictCount()
        );
    }

    private DomainProfilesWorkspaceResponse.EnvironmentOverrideDto toOverrideDto(
            AgentOpsEvaluationRuleEnvironmentOverride override
    ) {
        if (override == null) {
            return null;
        }
        return DomainProfilesWorkspaceResponse.EnvironmentOverrideDto.builder()
                .id(override.getId())
                .environment(override.getEnvironment())
                .weightPercent(override.getWeightPercent())
                .warnThreshold(override.getWarnThreshold())
                .failThreshold(override.getFailThreshold())
                .hardGate(override.getHardGate())
                .gateMode(override.getGateMode())
                .hardGateAction(override.getHardGateAction())
                .severity(override.getSeverity())
                .escalationTarget(override.getEscalationTarget())
                .escalationPolicy(override.getEscalationPolicy())
                .escalationSlaMinutes(override.getEscalationSlaMinutes())
                .updatedBy(override.getUpdatedBy())
                .updatedAt(override.getUpdatedAt())
                .build();
    }

    private BigDecimal sumGroupWeight(List<EvaluationModelGroupRuleResponse> rules) {
        return rules.stream()
                .filter(EvaluationModelGroupRuleResponse::included)
                .map(EvaluationModelGroupRuleResponse::weightPercent)
                .map(this::valueOrZero)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal sumMetricWeight(List<EvaluationModelRuleResponse> rules) {
        return rules.stream()
                .filter(EvaluationModelRuleResponse::included)
                .map(EvaluationModelRuleResponse::weightPercent)
                .map(this::valueOrZero)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private List<String> environmentsForResponse(List<String> persistedEnvironments, String requestedEnvironment) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (persistedEnvironments != null) {
            persistedEnvironments.stream()
                    .map(this::trimToNull)
                    .filter(Objects::nonNull)
                    .filter(environment -> !UNKNOWN_ENVIRONMENT.equalsIgnoreCase(environment))
                    .forEach(values::add);
        }
        String requested = trimToNull(requestedEnvironment);
        if (requested != null && !UNKNOWN_ENVIRONMENT.equalsIgnoreCase(requested)) {
            values.add(requested);
        }
        return List.copyOf(values);
    }

    private String selectEnvironment(String requestedEnvironment, List<String> environments) {
        String requested = trimToNull(requestedEnvironment);
        if (requested != null && !UNKNOWN_ENVIRONMENT.equalsIgnoreCase(requested)) {
            return requested;
        }
        return environments == null || environments.isEmpty() ? null : environments.getFirst();
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String overrideKey(AgentOpsEvaluationRuleEnvironmentOverride override) {
        return key(override.getRuleKind(), override.getRuleId());
    }

    private String key(String ruleKind, UUID ruleId) {
        return defaultString(ruleKind, "metric").toLowerCase(java.util.Locale.ROOT) + ":" + ruleId;
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private record ParentSnapshot(
            Map<UUID, AgentOpsEvaluationModelMetricRule> metricRulesByMetricId,
            Map<UUID, AgentOpsEvaluationModelGroupRule> groupRulesByGroupId
    ) {
        static ParentSnapshot empty() {
            return new ParentSnapshot(Map.of(), Map.of());
        }
    }

    private record MatrixBundle(
            DomainProfilesWorkspaceResponse.ProfileMatrixDto matrix,
            List<DomainProfilesWorkspaceResponse.EnvironmentOverrideDto> overrides,
            AgentOpsEvaluationModelVersion version
    ) {
    }
}
