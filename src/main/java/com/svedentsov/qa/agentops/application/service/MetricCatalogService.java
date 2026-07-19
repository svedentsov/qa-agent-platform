package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.MetricDefinitionUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricDetailUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricGroupStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricGroupUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricCatalogResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricDefinitionResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricDetailResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricGroupResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDomainLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricProfileLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricScenario;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricSourceLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricThresholdProfile;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDomainLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricProfileLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricScenarioRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricSourceLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricThresholdProfileRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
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
public class MetricCatalogService {

    private static final int MAX_PAGE_SIZE = 10_000;
    private static final TypeReference<List<Map<String, Object>>> EXAMPLES_TYPE = new TypeReference<>() {
    };
    private static final List<String> SEED_EXAMPLE_MARKERS = List.of(
            "sample evaluation request for",
            "проверить показатель",
            "оценить диалог поддержки по метрике",
            "demo",
            "placeholder",
            "заглуш",
            "демонстрац"
    );
    private static final Set<String> SEED_EXAMPLE_CHANGED_BY = Set.of(
            "agentops-russian-catalog-migration",
            "agentops-support-quality-seed",
            "agentops-reference-evaluation-metrics",
            "agentops-what-if-profile-seed"
    );
    private static final Set<String> GENERATED_EXAMPLE_KEYS = Set.of(
            "name",
            "title",
            "request",
            "query",
            "input",
            "expectedsignal",
            "expected",
            "expectedanswer",
            "expectedoutput",
            "score",
            "samplescore",
            "evaluation"
    );
    private static final Set<String> ALLOWED_DIRECTIONS = Set.of("higher_is_better", "lower_is_better");
    private static final Set<String> ALLOWED_METRIC_STATUSES = Set.of("draft", "active", "deprecated", "archived");

    private final AgentOpsMetricGroupRepository groupRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsMetricScenarioRepository scenarioRepository;
    private final AgentOpsMetricSourceLinkRepository sourceLinkRepository;
    private final AgentOpsMetricDomainLinkRepository domainLinkRepository;
    private final AgentOpsMetricProfileLinkRepository profileLinkRepository;
    private final AgentOpsMetricThresholdProfileRepository thresholdProfileRepository;
    private final AgentOpsSignalSourceRepository signalSourceRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository metricRuleRepository;
    private final AgentOpsEvaluationModelVersionRepository modelVersionRepository;
    private final AgentOpsEvaluationDomainRepository domainRepository;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;

    public Flux<MetricGroupResponse> getGroups() {
        return groupRepository.findAllByOrderBySortOrderAsc()
                .map(group -> mapGroup(group, null));
    }

    public Mono<MetricGroupResponse> createGroup(MetricGroupUpsertRequest request) {
        validateGroupRequired(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> groupRepository.findByCode(code)
                .flatMap(existing -> Mono.<AgentOpsMetricGroup>error(new IllegalArgumentException("Metric group code already exists: " + code)))
                .switchIfEmpty(Mono.defer(() -> {
                    AgentOpsMetricGroup group = applyGroupRequest(AgentOpsMetricGroup.builder()
                            .code(code)
                            .active(true)
                            .metricCountCache(0)
                            .build(), request);
                    return groupRepository.save(group);
                }))
                .flatMap(saved -> auditService.record(
                                null,
                                "metric_group",
                                saved.getId(),
                                "create",
                                actor,
                                Map.of("code", saved.getCode())
                        )
                        .then(mapGroupMono(saved))));
    }

    public Mono<MetricGroupResponse> updateGroup(UUID groupId, MetricGroupUpsertRequest request) {
        validateGroupRequired(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ensureGroupCodeAvailable(code, groupId)
                .then(groupRepository.findById(groupId))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric group not found: " + groupId)))
                .flatMap(group -> metricCountForGroup(group.getId())
                        .flatMap(metricCount -> {
                            AgentOpsMetricGroup updated = applyGroupRequest(group, request);
                            updated.setMetricCountCache(Math.toIntExact(metricCount));
                            return groupRepository.save(updated);
                        }))
                .flatMap(saved -> auditService.record(
                                null,
                                "metric_group",
                                saved.getId(),
                                "update",
                                actor,
                                Map.of("code", saved.getCode())
                        )
                        .then(mapGroupMono(saved))));
    }

    public Mono<MetricGroupResponse> updateGroupStatus(UUID groupId, MetricGroupStatusUpdateRequest request) {
        if (request == null || request.active() == null) {
            return Mono.error(new IllegalArgumentException("active is required"));
        }
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> groupRepository.findById(groupId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric group not found: " + groupId)))
                .flatMap(group -> metricCountForGroup(group.getId())
                        .flatMap(metricCount -> {
                            group.setActive(request.active());
                            group.setMetricCountCache(Math.toIntExact(metricCount));
                            return groupRepository.save(group);
                        }))
                .flatMap(saved -> auditService.record(
                                null,
                                "metric_group",
                                saved.getId(),
                                "status_update",
                                actor,
                                Map.of("active", saved.isActive())
                        )
                        .then(mapGroupMono(saved))));
    }

    public Flux<MetricDefinitionResponse> getMetrics(UUID groupId) {
        Flux<AgentOpsMetricDefinition> metrics = groupId == null
                ? metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                : metricDefinitionRepository.findByGroupIdAndActiveTrueOrderByCodeAsc(groupId);

        return groupRepository.findAll()
                .collectMap(AgentOpsMetricGroup::getId)
                .flatMapMany(groups -> metrics.map(metric -> mapMetric(metric, groups)));
    }

    public Mono<MetricDefinitionResponse> createMetric(MetricDefinitionUpsertRequest request) {
        validateRequired(request);
        validateMetricRules(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ensureMetricCodeAvailable(code, null)
                        .then(Mono.zip(resolveGroupId(request), normalizeAndValidateDomains(request.domains()))
                                .map(tuple -> applyRequest(AgentOpsMetricDefinition.builder()
                                        .code(code)
                                        .active(true)
                                        .build(), request, tuple.getT1(), tuple.getT2(), actor)))
                        .flatMap(metricDefinitionRepository::save)
                        .flatMap(saved -> auditService.record(
                                        null,
                                        "metric_definition",
                                        saved.getId(),
                                        "create",
                                        actor,
                                        Map.of("code", saved.getCode())
                                )
                                .then(mapMetricMono(saved))));
    }

    public Mono<MetricDefinitionResponse> updateMetric(UUID metricId, MetricDefinitionUpsertRequest request) {
        validateRequired(request);
        validateMetricRules(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ensureMetricCodeAvailable(code, metricId)
                        .then(metricDefinitionRepository.findById(metricId))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + metricId)))
                        .zipWith(Mono.zip(resolveGroupId(request), normalizeAndValidateDomains(request.domains())))
                        .flatMap(tuple -> {
                            AgentOpsMetricDefinition metric = applyRequest(tuple.getT1(), request, tuple.getT2().getT1(), tuple.getT2().getT2(), actor);
                            return metricDefinitionRepository.save(metric);
                        })
                        .flatMap(saved -> auditService.record(
                                        null,
                                        "metric_definition",
                                        saved.getId(),
                                        "update",
                                        actor,
                                        Map.of("code", saved.getCode())
                                )
                                .then(mapMetricMono(saved))));
    }

    public Mono<MetricDefinitionResponse> updateMetricStatus(UUID metricId, MetricStatusUpdateRequest request) {
        if (request.status() == null || request.status().isBlank()) {
            return Mono.error(new IllegalArgumentException("status is required"));
        }
        String status = request.status().trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_METRIC_STATUSES.contains(status)) {
            return Mono.error(new IllegalArgumentException("Unsupported metric status: " + request.status()));
        }
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> metricDefinitionRepository.findById(metricId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + metricId)))
                        .flatMap(metric -> {
                            metric.setStatus(status);
                            metric.setActive(!"archived".equals(status));
                            metric.setChangedBy(actor);
                            return metricDefinitionRepository.save(metric);
                        })
                        .flatMap(saved -> auditService.record(
                                        null,
                                        "metric_definition",
                                        saved.getId(),
                                        "status_update",
                                        actor,
                                        Map.of("status", status)
                                )
                                .then(mapMetricMono(saved))));
    }

    public Mono<MetricCatalogResponse> searchMetrics(
            String query,
            UUID groupId,
            String groupCode,
            String status,
            Boolean hardGate,
            String domain,
            String profile,
            int offset,
            int limit,
            String sort
    ) {
        int safeOffset = Math.max(offset, 0);
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);

        Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = groupRepository.findAllByOrderBySortOrderAsc()
                .collectMap(AgentOpsMetricGroup::getId, Function.identity(), LinkedHashMap::new);
        Mono<List<AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findAllByOrderByCodeAsc().collectList();

        return groupsMono.zipWith(metricsMono)
                .map(tuple -> {
                    Map<UUID, AgentOpsMetricGroup> groups = tuple.getT1();
                    List<AgentOpsMetricDefinition> allMetrics = tuple.getT2();
                    List<MetricDefinitionResponse> filtered = allMetrics.stream()
                            .filter(metric -> matchesQuery(metric, query))
                            .filter(metric -> matchesGroup(metric, groups, groupId, groupCode))
                            .filter(metric -> matchesStatus(metric, status))
                            .filter(metric -> hardGate == null || metric.isDefaultHardGate() == hardGate)
                            .filter(metric -> containsDomain(jsonService.toStringList(metric.getDomains()), domain))
                            .filter(metric -> contains(jsonService.toStringList(metric.getProfiles()), profile))
                            .sorted(metricComparator(sort, groups))
                            .map(metric -> mapMetric(metric, groups))
                            .toList();

                    Map<UUID, Long> activeCounts = allMetrics.stream()
                            .filter(AgentOpsMetricDefinition::isActive)
                            .collect(Collectors.groupingBy(AgentOpsMetricDefinition::getGroupId, Collectors.counting()));

                    List<MetricGroupResponse> groupResponses = groups.values().stream()
                            .map(group -> mapGroup(group, activeCounts.get(group.getId())))
                            .toList();

                    List<MetricDefinitionResponse> page = filtered.stream()
                            .skip(safeOffset)
                            .limit(safeLimit)
                            .toList();

                    return MetricCatalogResponse.builder()
                            .items(page)
                            .groups(groupResponses)
                            .facets(buildFacets(allMetrics))
                            .pageMeta(MetricCatalogResponse.PageMetaDto.builder()
                                    .offset(safeOffset)
                                    .limit(safeLimit)
                                    .returned(page.size())
                                    .total(filtered.size())
                                    .hasMore(safeOffset + page.size() < filtered.size())
                                    .build())
                            .build();
                });
    }

    public Mono<MetricDetailResponse> getMetricDetail(UUID metricId) {
        Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = groupRepository.findAll()
                .collectMap(AgentOpsMetricGroup::getId);
        Mono<AgentOpsMetricDefinition> metricMono = metricDefinitionRepository.findById(metricId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + metricId)));

        return groupsMono.zipWith(metricMono)
                .flatMap(tuple -> {
                    Map<UUID, AgentOpsMetricGroup> groups = tuple.getT1();
                    AgentOpsMetricDefinition metric = tuple.getT2();
                    Mono<List<AgentOpsMetricResult>> recentMono = metricResultRepository
                            .findRecentByMetricCode(metric.getCode(), 14)
                            .collectList();
                    var historyMono = auditService.getAuditEvents("metric_definition", metric.getId(), 10)
                            .collectList();
                    Mono<List<AgentOpsMetricScenario>> scenariosMono = scenarioRepository.findByMetricId(metric.getId())
                            .collectList()
                            .defaultIfEmpty(List.of());
                    Mono<List<MetricDetailResponse.MetricSourceLinkDto>> sourcesMono = sourceLinkRepository.findByMetricId(metric.getId())
                            .collectList()
                            .flatMap(this::mapSourceLinks);
                    Mono<List<MetricDetailResponse.MetricDomainLinkDto>> domainsMono = domainLinkRepository.findByMetricId(metric.getId())
                            .collectList()
                            .zipWith(loadDomainsByCode())
                            .map(domainParts -> mapDomainLinks(domainParts.getT1(), domainParts.getT2()));
                    Mono<List<MetricDetailResponse.MetricProfileLinkDto>> profilesMono = profileLinkRepository.findByMetricId(metric.getId())
                            .collectList()
                            .map(this::mapProfileLinks);
                    Mono<List<MetricDetailResponse.MetricThresholdProfileDto>> thresholdProfilesMono = thresholdProfileRepository.findByMetricId(metric.getId())
                            .collectList()
                            .map(this::mapThresholdProfiles);

                    return Mono.zip(recentMono, historyMono, scenariosMono, sourcesMono, domainsMono, profilesMono, thresholdProfilesMono)
                            .flatMap(detailParts -> {
                                List<AgentOpsMetricResult> recentResults = detailParts.getT1();
                                AgentOpsMetricResult latest = recentResults.stream().findFirst().orElse(null);
                                List<MetricDetailResponse.MetricSourceLinkDto> sources = detailParts.getT4();
                                List<MetricDetailResponse.MetricDomainLinkDto> domains = detailParts.getT5();
                                List<MetricDetailResponse.MetricProfileLinkDto> profiles = detailParts.getT6();
                                List<MetricDetailResponse.MetricThresholdProfileDto> thresholdProfiles = detailParts.getT7();

                                Mono<List<MetricDetailResponse.MetricRelatedRunDto>> relatedRunsMono = buildRelatedRuns(recentResults);
                                Mono<MetricDetailResponse.MetricUsageDto> usageMono = buildUsage(
                                        metric,
                                        sources,
                                        domains,
                                        profiles,
                                        thresholdProfiles,
                                        detailParts.getT3(),
                                        recentResults
                                );

                                return relatedRunsMono.zipWith(usageMono)
                                        .map(operationalParts -> MetricDetailResponse.builder()
                                                .metric(mapMetric(metric, groups))
                                                .group(mapGroup(groups.get(metric.getGroupId()), null))
                                                .scenarios(mapScenarios(detailParts.getT3(), recentResults, metric))
                                                .examples(mapExamples(metric, recentResults))
                                                .sources(sources)
                                                .domains(domains)
                                                .profiles(profiles)
                                                .thresholdProfiles(thresholdProfiles)
                                                .effectiveThresholds(mapEffectiveThresholds(metric, thresholdProfiles))
                                                .latestResult(mapLatest(latest))
                                                .trend(recentResults.stream()
                                                        .sorted(Comparator.comparing(AgentOpsMetricResult::getCalculatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                                                        .map(this::mapTrend)
                                                        .toList())
                                                .relatedRuns(operationalParts.getT1())
                                                .usage(operationalParts.getT2())
                                                .changeHistory(mapChangeHistory(detailParts.getT2()))
                                                .auditHistory(detailParts.getT2())
                                                .build());
                            });
                });
    }

    public Mono<MetricDetailResponse> updateMetricDetail(UUID metricId, MetricDetailUpsertRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Metric detail payload is required"));
        }
        String requestedActor = request.changedBy() != null ? request.changedBy() : request.metric() == null ? null : request.metric().changedBy();
        return actorResolver.resolve(requestedActor)
                .flatMap(actor -> metricDefinitionRepository.findById(metricId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + metricId)))
                        .flatMap(existing -> {
                            Map<String, Object> before = snapshotMetric(existing);
                            Mono<AgentOpsMetricDefinition> savedMono;
                            if (request.metric() == null) {
                                savedMono = Mono.just(existing);
                            } else {
                                validateRequired(request.metric());
                                validateMetricRules(request.metric());
                                String code = normalizeCode(request.metric().code());
                                savedMono = ensureMetricCodeAvailable(code, metricId)
                                        .then(Mono.zip(resolveGroupId(request.metric()), normalizeAndValidateDomains(request.metric().domains())))
                                        .map(tuple -> applyRequest(existing, request.metric(), tuple.getT1(), tuple.getT2(), actor))
                                        .flatMap(metricDefinitionRepository::save);
                            }
                            return savedMono.flatMap(saved -> replaceNestedMetricData(saved, request)
                                    .then(auditService.record(
                                            null,
                                            "metric_definition",
                                            saved.getId(),
                                            "detail_update",
                                            actor,
                                            buildDetailAudit(before, saved, request)
                                    ))
                                    .then(getMetricDetail(saved.getId())));
                        }));
    }

    public Flux<AgentOpsAuditEventResponse> getMetricHistory(UUID metricId, int limit) {
        return metricDefinitionRepository.findById(metricId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + metricId)))
                .flatMapMany(metric -> auditService.getAuditEvents("metric_definition", metric.getId(), Math.min(Math.max(limit, 1), 200)));
    }

    private Mono<Void> replaceNestedMetricData(AgentOpsMetricDefinition metric, MetricDetailUpsertRequest request) {
        List<Mono<?>> operations = new ArrayList<>();
        if (request.sources() != null) {
            operations.add(replaceSourceLinks(metric.getId(), request.sources()));
        }
        if (request.domains() != null) {
            operations.add(replaceDomainLinks(metric, request.domains()));
        }
        if (request.profiles() != null) {
            operations.add(replaceProfileLinks(metric, request.profiles()));
        }
        if (request.thresholdProfiles() != null) {
            operations.add(replaceThresholdProfiles(metric.getId(), request.thresholdProfiles(), metric.getDirection()));
        }
        if (request.scenarios() != null) {
            operations.add(replaceScenarios(metric.getId(), request.scenarios()));
        }
        if (operations.isEmpty()) {
            return Mono.empty();
        }
        return Mono.when(operations).then();
    }

    private Mono<Void> replaceSourceLinks(UUID metricId, List<MetricDetailUpsertRequest.MetricSourceLinkRequest> links) {
        validateUnique(links.stream()
                .filter(link -> link.sourceId() != null)
                .map(link -> link.sourceId() + ":" + defaultString(link.role(), "primary").toLowerCase(Locale.ROOT))
                .toList(), "Duplicate source links are not allowed");
        List<AgentOpsMetricSourceLink> entities = links.stream()
                .filter(link -> link.sourceId() != null)
                .map(link -> AgentOpsMetricSourceLink.builder()
                        .metricId(metricId)
                        .sourceId(link.sourceId())
                        .role(defaultString(link.role(), "primary"))
                        .confidence(link.confidence())
                        .build())
                .toList();
        return sourceLinkRepository.deleteByMetricId(metricId)
                .thenMany(Flux.fromIterable(entities))
                .flatMap(sourceLinkRepository::save)
                .then();
    }

    private Mono<Void> replaceDomainLinks(AgentOpsMetricDefinition metric, List<MetricDetailUpsertRequest.MetricDomainLinkRequest> links) {
        List<MetricDetailUpsertRequest.MetricDomainLinkRequest> normalized = links.stream()
                .filter(link -> link.code() != null && !link.code().isBlank())
                .toList();
        List<String> canonicalCodes = MetricDomainCodes.normalizeAll(
                normalized.stream().map(MetricDetailUpsertRequest.MetricDomainLinkRequest::code).toList()
        );
        validateUnique(canonicalCodes, "Duplicate domain links are not allowed");
        return loadDomainsByCode()
                .flatMap(domainsByCode -> {
                    ensureRegisteredDomains(canonicalCodes, domainsByCode);
                    metric.setDomains(jsonService.toJson(canonicalCodes));
                    List<AgentOpsMetricDomainLink> entities = canonicalCodes.stream()
                            .map(code -> {
                                AgentOpsEvaluationDomain domain = domainsByCode.get(code);
                                return AgentOpsMetricDomainLink.builder()
                                        .metricId(metric.getId())
                                        .domainCode(code)
                                        .domainName(MetricDomainCodes.displayName(code, domain == null ? null : domain.getName()))
                                        .build();
                            })
                            .toList();
                    return metricDefinitionRepository.save(metric)
                            .then(domainLinkRepository.deleteByMetricId(metric.getId()))
                            .thenMany(Flux.fromIterable(entities))
                            .flatMap(domainLinkRepository::save)
                            .then();
                });
    }

    private Mono<Void> replaceProfileLinks(AgentOpsMetricDefinition metric, List<MetricDetailUpsertRequest.MetricProfileLinkRequest> links) {
        List<MetricDetailUpsertRequest.MetricProfileLinkRequest> normalized = links.stream()
                .filter(link -> link.code() != null && !link.code().isBlank())
                .toList();
        validateUnique(normalized.stream().map(link -> normalizeCode(link.code())).toList(), "Duplicate profile links are not allowed");
        metric.setProfiles(jsonService.toJson(normalized.stream().map(link -> normalizeCode(link.code())).toList()));
        List<AgentOpsMetricProfileLink> entities = normalized.stream()
                .map(link -> AgentOpsMetricProfileLink.builder()
                        .metricId(metric.getId())
                        .profileCode(normalizeCode(link.code()))
                        .profileName(defaultString(link.name(), link.code()))
                        .weightHint(link.weightHint())
                        .hardGateHint(Boolean.TRUE.equals(link.hardGateHint()))
                        .build())
                .toList();
        return metricDefinitionRepository.save(metric)
                .then(profileLinkRepository.deleteByMetricId(metric.getId()))
                .thenMany(Flux.fromIterable(entities))
                .flatMap(profileLinkRepository::save)
                .then();
    }

    private Mono<Void> replaceThresholdProfiles(
            UUID metricId,
            List<MetricDetailUpsertRequest.MetricThresholdProfileRequest> profiles,
            String direction
    ) {
        List<MetricDetailUpsertRequest.MetricThresholdProfileRequest> normalized = profiles.stream()
                .filter(profile -> profile.profileCode() != null && !profile.profileCode().isBlank())
                .toList();
        validateUnique(normalized.stream().map(profile -> normalizeCode(profile.profileCode())).toList(), "Duplicate threshold profiles are not allowed");
        normalized.forEach(profile -> validateThresholdOrder(profile.passThreshold(), profile.warnThreshold(), profile.failThreshold(), direction));
        List<AgentOpsMetricThresholdProfile> entities = normalized.stream()
                .map(profile -> AgentOpsMetricThresholdProfile.builder()
                        .metricId(metricId)
                        .profileCode(normalizeCode(profile.profileCode()))
                        .passThreshold(profile.passThreshold())
                        .warnThreshold(profile.warnThreshold())
                        .failThreshold(profile.failThreshold())
                        .hardGate(Boolean.TRUE.equals(profile.hardGate()))
                        .normalization(profile.normalization())
                        .build())
                .toList();
        return thresholdProfileRepository.deleteByMetricId(metricId)
                .thenMany(Flux.fromIterable(entities))
                .flatMap(thresholdProfileRepository::save)
                .then();
    }

    private Mono<Void> replaceScenarios(UUID metricId, List<MetricDetailUpsertRequest.MetricScenarioRequest> scenarios) {
        List<MetricDetailUpsertRequest.MetricScenarioRequest> normalized = scenarios.stream()
                .filter(scenario -> scenario.code() != null && !scenario.code().isBlank())
                .toList();
        validateUnique(normalized.stream().map(scenario -> normalizeCode(scenario.code())).toList(), "Duplicate scenarios are not allowed");
        List<AgentOpsMetricScenario> entities = normalized.stream()
                .map(scenario -> AgentOpsMetricScenario.builder()
                        .metricId(metricId)
                        .code(normalizeCode(scenario.code()))
                        .name(defaultString(scenario.name(), scenario.code()))
                        .description(scenario.description())
                        .inputExample(jsonService.toJson(scenario.inputExample() == null ? Map.of() : scenario.inputExample()))
                        .expectedOutput(jsonService.toJson(scenario.expectedOutput() == null ? Map.of() : scenario.expectedOutput()))
                        .sampleScore(scenario.sampleScore())
                        .sortOrder(scenario.sortOrder() == null ? 0 : scenario.sortOrder())
                        .build())
                .toList();
        return scenarioRepository.deleteByMetricId(metricId)
                .thenMany(Flux.fromIterable(entities))
                .flatMap(scenarioRepository::save)
                .then();
    }

    private void validateUnique(List<String> values, String message) {
        Set<String> unique = new HashSet<>();
        boolean hasDuplicate = values.stream()
                .map(value -> value == null ? "" : value.trim().toLowerCase(Locale.ROOT))
                .anyMatch(value -> !unique.add(value));
        if (hasDuplicate) {
            throw new IllegalArgumentException(message);
        }
    }

    private Mono<MetricDefinitionResponse> mapMetricMono(AgentOpsMetricDefinition metric) {
        return groupRepository.findAll()
                .collectMap(AgentOpsMetricGroup::getId)
                .map(groups -> mapMetric(metric, groups));
    }

    private Mono<MetricGroupResponse> mapGroupMono(AgentOpsMetricGroup group) {
        return metricCountForGroup(group.getId())
                .map(count -> mapGroup(group, count));
    }

    private void validateRequired(MetricDefinitionUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Metric payload is required");
        }
        if (request.code() == null || request.code().isBlank()) {
            throw new IllegalArgumentException("code is required");
        }
        if (request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
    }

    private void validateGroupRequired(MetricGroupUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Metric group payload is required");
        }
        if (request.code() == null || request.code().isBlank()) {
            throw new IllegalArgumentException("code is required");
        }
        if (request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
    }

    private void validateMetricRules(MetricDefinitionUpsertRequest request) {
        String direction = defaultString(request.direction(), "higher_is_better").toLowerCase(Locale.ROOT);
        if (!ALLOWED_DIRECTIONS.contains(direction)) {
            throw new IllegalArgumentException("Unsupported metric direction: " + request.direction());
        }
        String status = defaultString(request.status(), "active").toLowerCase(Locale.ROOT);
        if (!ALLOWED_METRIC_STATUSES.contains(status)) {
            throw new IllegalArgumentException("Unsupported metric status: " + request.status());
        }
        if (hasThresholdOrderProblem(request, direction)) {
            throw new IllegalArgumentException("Thresholds must be ordered as Pass/Warn/Fail for metric direction");
        }
    }

    private void validateThresholdOrder(BigDecimal pass, BigDecimal warn, BigDecimal fail, String directionValue) {
        String direction = defaultString(directionValue, "higher_is_better").toLowerCase(Locale.ROOT);
        if (pass == null || warn == null || fail == null) {
            return;
        }
        boolean invalid = "lower_is_better".equals(direction)
                ? pass.compareTo(warn) > 0 || warn.compareTo(fail) > 0
                : pass.compareTo(warn) < 0 || warn.compareTo(fail) < 0;
        if (invalid) {
            throw new IllegalArgumentException("Thresholds must be ordered as Pass/Warn/Fail for metric direction");
        }
    }

    private Mono<UUID> resolveGroupId(MetricDefinitionUpsertRequest request) {
        if (request.groupId() != null) {
            return Mono.just(request.groupId());
        }
        if (request.groupCode() == null || request.groupCode().isBlank()) {
            return Mono.error(new IllegalArgumentException("groupId or groupCode is required"));
        }
        return groupRepository.findByCode(normalizeCode(request.groupCode()))
                .map(AgentOpsMetricGroup::getId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric group not found: " + request.groupCode())));
    }

    private Mono<Void> ensureMetricCodeAvailable(String code, UUID allowedMetricId) {
        return metricDefinitionRepository.findByCode(code)
                .flatMap(existing -> {
                    if (allowedMetricId != null && Objects.equals(existing.getId(), allowedMetricId)) {
                        return Mono.<Void>empty();
                    }
                    return Mono.error(new IllegalArgumentException("Metric code already exists: " + code));
                })
                .then();
    }

    private Mono<Void> ensureGroupCodeAvailable(String code, UUID allowedGroupId) {
        return groupRepository.findByCode(code)
                .flatMap(existing -> {
                    if (allowedGroupId != null && Objects.equals(existing.getId(), allowedGroupId)) {
                        return Mono.<Void>empty();
                    }
                    return Mono.error(new IllegalArgumentException("Metric group code already exists: " + code));
                })
                .then();
    }

    private Mono<Long> metricCountForGroup(UUID groupId) {
        if (groupId == null) {
            return Mono.just(0L);
        }
        return metricDefinitionRepository.findByGroupIdOrderByCodeAsc(groupId)
                .filter(AgentOpsMetricDefinition::isActive)
                .count();
    }

    private AgentOpsMetricGroup applyGroupRequest(AgentOpsMetricGroup group, MetricGroupUpsertRequest request) {
        group.setCode(normalizeCode(request.code()));
        group.setName(request.name().trim());
        group.setDisplayNameRu(defaultString(request.displayNameRu(), group.getName()));
        group.setDisplayNameEn(defaultString(request.displayNameEn(), group.getName()));
        group.setDescription(defaultString(request.description(), group.getName()));
        group.setParentGroupId(request.parentGroupId());
        group.setSortOrder(request.sortOrder() == null ? group.getSortOrder() : request.sortOrder());
        group.setColor(defaultString(request.color(), "#2563eb"));
        group.setIcon(defaultString(request.icon(), "Circle"));
        group.setRiskWeight(request.riskWeight());
        group.setActive(request.active() == null ? group.isActive() : request.active());
        return group;
    }

    private AgentOpsMetricDefinition applyRequest(
            AgentOpsMetricDefinition metric,
            MetricDefinitionUpsertRequest request,
            UUID groupId,
            List<String> normalizedDomains,
            String changedBy
    ) {
        metric.setCode(normalizeCode(request.code()));
        metric.setName(request.name().trim());
        metric.setShortName(defaultString(request.shortName(), request.name().trim()));
        metric.setDescription(defaultString(request.description(), request.name().trim()));
        metric.setWhatMeasures(defaultString(request.whatMeasures(), request.description()));
        metric.setGroupId(groupId);
        metric.setUnit(defaultString(request.unit(), "ratio"));
        metric.setValueType(defaultString(request.valueType(), "decimal"));
        metric.setDirection(defaultString(request.direction(), "higher_is_better").toLowerCase(Locale.ROOT));
        metric.setDefaultAggregation(defaultString(request.defaultAggregation(), "average"));
        metric.setSourceType(defaultString(request.sourceType(), "evaluation"));
        metric.setSignalSource(defaultString(request.signalSource(), request.sourceType()));
        metric.setFormula(defaultString(request.formula(), metric.getCode()));
        metric.setFormulaConfig(jsonService.toJson(request.formulaConfig() == null
                ? Map.of("expression", metric.getFormula())
                : request.formulaConfig()));
        metric.setNormalization(defaultString(request.normalization(), "min_max"));
        metric.setPassThreshold(request.passThreshold());
        metric.setWarnThreshold(request.warnThreshold());
        metric.setFailThreshold(request.failThreshold());
        metric.setDefaultHardGate(Boolean.TRUE.equals(request.defaultHardGate()));
        metric.setStatus(defaultString(request.status(), "active").toLowerCase(Locale.ROOT));
        metric.setOwner(defaultString(request.owner(), "agentops"));
        metric.setTags(jsonService.toJson(request.tags() == null ? List.of(metric.getCode()) : request.tags()));
        metric.setDomains(jsonService.toJson(normalizedDomains));
        metric.setProfiles(jsonService.toJson(request.profiles() == null ? List.of() : request.profiles()));
        metric.setExamples(jsonService.toJson(request.examples() == null ? List.of() : request.examples()));
        metric.setSourceConfidence(request.sourceConfidence());
        metric.setChangedBy(changedBy);
        metric.setActive(request.active() == null ? !"archived".equals(metric.getStatus()) : request.active());
        return metric;
    }

    private Mono<List<String>> normalizeAndValidateDomains(List<String> domains) {
        List<String> normalizedDomains = MetricDomainCodes.normalizeAll(domains);
        validateUnique(normalizedDomains, "Duplicate metric domains are not allowed");
        if (normalizedDomains.isEmpty()) {
            return Mono.just(normalizedDomains);
        }
        return loadDomainsByCode()
                .map(domainsByCode -> {
                    ensureRegisteredDomains(normalizedDomains, domainsByCode);
                    return normalizedDomains;
                });
    }

    private Mono<Map<String, AgentOpsEvaluationDomain>> loadDomainsByCode() {
        return domainRepository.findAllOrdered()
                .filter(domain -> MetricDomainCodes.normalize(domain.getCode()) != null)
                .collectMap(
                        domain -> MetricDomainCodes.normalize(domain.getCode()),
                        Function.identity(),
                        LinkedHashMap::new
                );
    }

    private void ensureRegisteredDomains(
            List<String> domainCodes,
            Map<String, AgentOpsEvaluationDomain> domainsByCode
    ) {
        List<String> missing = domainCodes.stream()
                .filter(code -> !domainsByCode.containsKey(code))
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Metric domains are not registered: " + String.join(", ", missing));
        }
    }

    private boolean hasThresholdOrderProblem(MetricDefinitionUpsertRequest request, String direction) {
        BigDecimal pass = request.passThreshold();
        BigDecimal warn = request.warnThreshold();
        BigDecimal fail = request.failThreshold();
        if (pass == null || warn == null || fail == null) {
            return false;
        }
        if ("lower_is_better".equals(direction)) {
            return pass.compareTo(warn) > 0 || warn.compareTo(fail) > 0;
        }
        return pass.compareTo(warn) < 0 || warn.compareTo(fail) < 0;
    }

    private String normalizeCode(String value) {
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private MetricCatalogResponse.FacetsDto buildFacets(List<AgentOpsMetricDefinition> metrics) {
        return MetricCatalogResponse.FacetsDto.builder()
                .statuses(counts(metrics.stream().map(this::statusOf).toList()))
                .hardGate(counts(metrics.stream().map(metric -> Boolean.toString(metric.isDefaultHardGate())).toList()))
                .domains(counts(metrics.stream()
                        .flatMap(metric -> MetricDomainCodes.normalizeAll(jsonService.toStringList(metric.getDomains())).stream())
                        .toList()))
                .profiles(counts(metrics.stream().flatMap(metric -> jsonService.toStringList(metric.getProfiles()).stream()).toList()))
                .build();
    }

    private List<MetricCatalogResponse.FacetCountDto> counts(List<String> values) {
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .entrySet()
                .stream()
                .map(entry -> MetricCatalogResponse.FacetCountDto.builder()
                        .value(entry.getKey())
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private boolean matchesQuery(AgentOpsMetricDefinition metric, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        return containsText(metric.getCode(), normalized)
                || containsText(metric.getName(), normalized)
                || containsText(metric.getShortName(), normalized)
                || containsText(metric.getDescription(), normalized)
                || containsText(metric.getWhatMeasures(), normalized)
                || jsonService.toStringList(metric.getTags()).stream()
                .anyMatch(tag -> containsText(tag, normalized));
    }

    private boolean matchesGroup(
            AgentOpsMetricDefinition metric,
            Map<UUID, AgentOpsMetricGroup> groups,
            UUID groupId,
            String groupCode
    ) {
        if (groupId != null && !Objects.equals(metric.getGroupId(), groupId)) {
            return false;
        }
        if (groupCode == null || groupCode.isBlank() || "all".equalsIgnoreCase(groupCode)) {
            return true;
        }
        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
        return group != null && groupCode.equalsIgnoreCase(group.getCode());
    }

    private boolean matchesStatus(AgentOpsMetricDefinition metric, String status) {
        String normalized = status == null || status.isBlank() ? "active" : status.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(normalized)) {
            return true;
        }
        return statusOf(metric).equalsIgnoreCase(normalized);
    }

    private boolean contains(List<String> values, String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value)) {
            return true;
        }
        return values.stream().anyMatch(item -> value.equalsIgnoreCase(item));
    }

    private boolean containsDomain(List<String> values, String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value)) {
            return true;
        }
        String normalized = MetricDomainCodes.normalize(value);
        return MetricDomainCodes.normalizeAll(values).stream()
                .anyMatch(item -> item.equalsIgnoreCase(normalized));
    }

    private boolean containsText(String value, String normalizedQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    private Comparator<AgentOpsMetricDefinition> metricComparator(String sort, Map<UUID, AgentOpsMetricGroup> groups) {
        String normalized = sort == null ? "code" : sort.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "name" -> Comparator.comparing(AgentOpsMetricDefinition::getName, Comparator.nullsLast(String::compareToIgnoreCase));
            case "group" -> Comparator.comparingInt((AgentOpsMetricDefinition metric) -> groupSortOrder(metric, groups))
                    .thenComparing(AgentOpsMetricDefinition::getName, Comparator.nullsLast(String::compareToIgnoreCase));
            case "status" -> Comparator.comparing(this::statusOf, Comparator.nullsLast(String::compareToIgnoreCase))
                    .thenComparing(AgentOpsMetricDefinition::getName, Comparator.nullsLast(String::compareToIgnoreCase));
            case "updated" -> Comparator.comparing(AgentOpsMetricDefinition::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()));
            default -> Comparator.comparing(AgentOpsMetricDefinition::getCode, Comparator.nullsLast(String::compareToIgnoreCase));
        };
    }

    private int groupSortOrder(AgentOpsMetricDefinition metric, Map<UUID, AgentOpsMetricGroup> groups) {
        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
        return group == null ? Integer.MAX_VALUE : group.getSortOrder();
    }

    private MetricGroupResponse mapGroup(AgentOpsMetricGroup group, Long metricCount) {
        if (group == null) {
            return null;
        }
        Integer resolvedMetricCount = group.getMetricCountCache();
        if (metricCount != null) {
            resolvedMetricCount = Math.toIntExact(metricCount);
        }
        return MetricGroupResponse.builder()
                .id(group.getId())
                .code(group.getCode())
                .name(group.getName())
                .displayNameRu(group.getDisplayNameRu())
                .displayNameEn(group.getDisplayNameEn())
                .description(group.getDescription())
                .parentGroupId(group.getParentGroupId())
                .sortOrder(group.getSortOrder())
                .color(group.getColor())
                .icon(group.getIcon())
                .active(group.isActive())
                .metricCount(resolvedMetricCount)
                .riskWeight(group.getRiskWeight())
                .build();
    }

    private MetricDefinitionResponse mapMetric(AgentOpsMetricDefinition metric, Map<UUID, AgentOpsMetricGroup> groups) {
        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
        return MetricDefinitionResponse.builder()
                .id(metric.getId())
                .code(metric.getCode())
                .name(metric.getName())
                .shortName(metric.getShortName())
                .description(metric.getDescription())
                .whatMeasures(metric.getWhatMeasures())
                .groupId(metric.getGroupId())
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : displayGroupName(group))
                .unit(metric.getUnit())
                .valueType(metric.getValueType())
                .direction(metric.getDirection())
                .defaultAggregation(metric.getDefaultAggregation())
                .sourceType(metric.getSourceType())
                .signalSource(metric.getSignalSource())
                .formula(metric.getFormula())
                .formulaConfig(jsonService.toMap(metric.getFormulaConfig()))
                .normalization(metric.getNormalization())
                .passThreshold(metric.getPassThreshold())
                .warnThreshold(metric.getWarnThreshold())
                .failThreshold(metric.getFailThreshold())
                .defaultHardGate(metric.isDefaultHardGate())
                .status(statusOf(metric))
                .owner(metric.getOwner())
                .tags(jsonService.toStringList(metric.getTags()))
                .domains(MetricDomainCodes.normalizeAll(jsonService.toStringList(metric.getDomains())))
                .profiles(jsonService.toStringList(metric.getProfiles()))
                .examples(metricExamples(metric))
                .sourceConfidence(metric.getSourceConfidence())
                .lastMeasuredAt(metric.getLastMeasuredAt())
                .changedBy(metric.getChangedBy())
                .active(metric.isActive())
                .createdAt(metric.getCreatedAt())
                .updatedAt(metric.getUpdatedAt())
                .build();
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        return group.getName();
    }

    private String statusOf(AgentOpsMetricDefinition metric) {
        if (metric.getStatus() != null && !metric.getStatus().isBlank()) {
            return metric.getStatus().trim().toLowerCase(Locale.ROOT);
        }
        return metric.isActive() ? "active" : "archived";
    }

    private List<Map<String, Object>> metricExamples(AgentOpsMetricDefinition metric) {
        return jsonService.read(metric.getExamples(), EXAMPLES_TYPE, List.<Map<String, Object>>of()).stream()
                .filter(example -> !isSeedPlaceholderExample(metric, example))
                .toList();
    }

    private boolean isSeedPlaceholderExample(AgentOpsMetricDefinition metric, Map<String, Object> example) {
        if (example == null || example.isEmpty()) {
            return false;
        }
        boolean markerMatch = example.values().stream()
                .filter(Objects::nonNull)
                .map(value -> value.toString().toLowerCase(Locale.ROOT))
                .anyMatch(text -> SEED_EXAMPLE_MARKERS.stream().anyMatch(text::contains));
        if (markerMatch) {
            return true;
        }
        boolean generatedSeedMatch = isSeedChangedBy(metric == null ? null : metric.getChangedBy())
                && looksGeneratedSeedExample(example)
                && !looksCuratedRuntimeExample(example);
        if (generatedSeedMatch) {
            return true;
        }
        return looksGeneratedSeedExample(example) && example.values().stream()
                .filter(Objects::nonNull)
                .map(value -> value.toString().toLowerCase(Locale.ROOT))
                .anyMatch(text -> text.contains("sample") || text.contains("example") || text.contains("пример"));
    }

    private boolean isSeedChangedBy(String changedBy) {
        if (changedBy == null) {
            return false;
        }
        String normalized = changedBy.trim().toLowerCase(Locale.ROOT);
        return SEED_EXAMPLE_CHANGED_BY.contains(normalized)
                || (normalized.startsWith("agentops-") && normalized.contains("seed"));
    }

    private boolean looksGeneratedSeedExample(Map<String, Object> example) {
        return example.keySet().stream()
                .filter(Objects::nonNull)
                .map(key -> key.toString().replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT))
                .allMatch(GENERATED_EXAMPLE_KEYS::contains);
    }

    private boolean looksCuratedRuntimeExample(Map<String, Object> example) {
        return example.values().stream()
                .filter(Objects::nonNull)
                .map(value -> value.toString().toLowerCase(Locale.ROOT))
                .anyMatch(text -> text.contains("run-")
                        || text.contains("trace")
                        || text.contains("production")
                        || text.contains("реальный прогон")
                        || text.contains("фактический запуск"));
    }

    private List<MetricDetailResponse.MetricScenarioDto> mapScenarios(
            List<AgentOpsMetricScenario> scenarios,
            List<AgentOpsMetricResult> recentResults,
            AgentOpsMetricDefinition metric
    ) {
        if (scenarios == null || scenarios.isEmpty()) {
            return mapRuntimeScenarios(recentResults, metric);
        }
        return scenarios.stream()
                .sorted(Comparator.comparingInt(AgentOpsMetricScenario::getSortOrder)
                        .thenComparing(AgentOpsMetricScenario::getCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .map(scenario -> {
                    return MetricDetailResponse.MetricScenarioDto.builder()
                            .id(scenario.getId())
                            .code(scenario.getCode())
                            .name(scenario.getName())
                            .description(scenario.getDescription())
                            .inputExample(jsonService.toMap(scenario.getInputExample()))
                            .expectedOutput(jsonService.toMap(scenario.getExpectedOutput()))
                            .sampleScore(scenario.getSampleScore())
                            .source("curated")
                            .sortOrder(scenario.getSortOrder())
                            .build();
                })
                .toList();
    }

    private List<MetricDetailResponse.MetricScenarioDto> mapRuntimeScenarios(List<AgentOpsMetricResult> recentResults, AgentOpsMetricDefinition metric) {
        if (recentResults == null || recentResults.isEmpty()) {
            return List.of();
        }
        return recentResults.stream()
                .filter(result -> result.getId() != null)
                .sorted(Comparator.comparing(AgentOpsMetricResult::getCalculatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(10)
                .map(result -> {
                    Map<String, Object> input = new LinkedHashMap<>();
                    input.put("scorecardId", result.getScorecardId());
                    input.put("modelVersionId", result.getModelVersionId());
                    input.put("projectId", result.getProjectId());
                    input.put("agentName", result.getAgentName());
                    input.put("collectorType", result.getCollectorType());
                    input.put("periodStart", result.getPeriodStart());
                    input.put("periodEnd", result.getPeriodEnd());
                    input.put("provenance", jsonService.toMap(result.getProvenance()));

                    Map<String, Object> output = new LinkedHashMap<>();
                    output.put("metricCode", result.getMetricCode());
                    output.put("metricName", result.getMetricName());
                    output.put("groupCode", result.getGroupCode());
                    output.put("rawValue", result.getRawValue());
                    output.put("normalizedScore", result.getNormalizedScore());
                    output.put("contribution", result.getContribution());
                    output.put("status", result.getStatus());
                    output.put("hardGate", result.isHardGate());
                    output.put("missingDataReason", result.getMissingDataReason());

                    String metricName = defaultString(result.getMetricName(), defaultString(metric.getName(), metric.getCode()));
                    return MetricDetailResponse.MetricScenarioDto.builder()
                            .id(result.getId())
                            .code("metric_result_" + result.getId())
                            .name("Расчет по сохраненному результату: " + metricName)
                            .description("Сценарий построен из сохраненного результата расчета метрики.")
                            .inputExample(input)
                            .expectedOutput(output)
                            .sampleScore(result.getNormalizedScore())
                            .observedScore(result.getNormalizedScore())
                            .source("agentops_metric_results")
                            .observedAt(result.getCalculatedAt())
                            .sortOrder(0)
                            .build();
                })
                .toList();
    }

    private List<MetricDetailResponse.MetricExampleDto> mapExamples(
            AgentOpsMetricDefinition metric,
            List<AgentOpsMetricResult> recentResults
    ) {
        List<MetricDetailResponse.MetricExampleDto> examples = new ArrayList<>();
        metricExamples(metric).stream()
                .map(this::mapCuratedExample)
                .forEach(examples::add);
        if (recentResults != null) {
            recentResults.stream()
                    .filter(result -> result.getId() != null)
                    .sorted(Comparator.comparing(AgentOpsMetricResult::getCalculatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(5)
                    .map(this::mapRuntimeExample)
                    .forEach(examples::add);
        }
        return examples;
    }

    private MetricDetailResponse.MetricExampleDto mapCuratedExample(Map<String, Object> example) {
        Object score = firstPresent(example, "score", "sampleScore", "evaluation");
        return MetricDetailResponse.MetricExampleDto.builder()
                .id(defaultString(stringValue(example.get("id")), "example_" + Math.abs(example.hashCode())))
                .name(defaultString(stringValue(firstPresent(example, "name", "title")), "Пользовательский пример"))
                .request(firstPresent(example, "request", "query", "input"))
                .expectedAnswer(firstPresent(example, "expectedAnswer", "expected", "expectedOutput"))
                .agentAnswer(firstPresent(example, "agentAnswer", "actual", "output"))
                .score(toBigDecimal(score))
                .status(defaultString(stringValue(example.get("status")), "curated"))
                .source("curated")
                .metadata(example)
                .build();
    }

    private MetricDetailResponse.MetricExampleDto mapRuntimeExample(AgentOpsMetricResult result) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("scorecardId", result.getScorecardId());
        metadata.put("modelVersionId", result.getModelVersionId());
        metadata.put("projectId", result.getProjectId());
        metadata.put("collectorType", result.getCollectorType());
        metadata.put("provenance", jsonService.toMap(result.getProvenance()));
        return MetricDetailResponse.MetricExampleDto.builder()
                .id("metric_result_" + result.getId())
                .name(defaultString(result.getMetricName(), result.getMetricCode()))
                .request(metadata)
                .expectedAnswer(result.getStatus())
                .agentAnswer(result.getRawValue())
                .score(result.getNormalizedScore())
                .status(result.getStatus())
                .source("agentops_metric_results")
                .observedAt(result.getCalculatedAt())
                .metadata(metadata)
                .build();
    }

    private List<MetricDetailResponse.MetricEffectiveThresholdDto> mapEffectiveThresholds(
            AgentOpsMetricDefinition metric,
            List<MetricDetailResponse.MetricThresholdProfileDto> thresholdProfiles
    ) {
        List<MetricDetailResponse.MetricEffectiveThresholdDto> effective = new ArrayList<>();
        effective.add(MetricDetailResponse.MetricEffectiveThresholdDto.builder()
                .profileCode("default")
                .passThreshold(metric.getPassThreshold())
                .warnThreshold(metric.getWarnThreshold())
                .failThreshold(metric.getFailThreshold())
                .hardGate(metric.isDefaultHardGate())
                .normalization(metric.getNormalization())
                .source("metric_default")
                .build());
        if (thresholdProfiles != null) {
            thresholdProfiles.stream()
                    .map(profile -> MetricDetailResponse.MetricEffectiveThresholdDto.builder()
                            .profileCode(profile.profileCode())
                            .passThreshold(firstNonNull(profile.passThreshold(), metric.getPassThreshold()))
                            .warnThreshold(firstNonNull(profile.warnThreshold(), metric.getWarnThreshold()))
                            .failThreshold(firstNonNull(profile.failThreshold(), metric.getFailThreshold()))
                            .hardGate(profile.hardGate())
                            .normalization(defaultString(profile.normalization(), metric.getNormalization()))
                            .source("profile_threshold")
                            .build())
                    .forEach(effective::add);
        }
        return effective;
    }

    private Mono<List<MetricDetailResponse.MetricRelatedRunDto>> buildRelatedRuns(List<AgentOpsMetricResult> recentResults) {
        if (recentResults == null || recentResults.isEmpty()) {
            return Mono.just(List.of());
        }
        List<UUID> scorecardIds = recentResults.stream()
                .map(AgentOpsMetricResult::getScorecardId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return scorecardRepository.findAllById(scorecardIds)
                .collectMap(AgentOpsScorecard::getId)
                .flatMap(scorecards -> Flux.fromIterable(recentResults.stream().limit(20).toList())
                        .flatMap(result -> mapRelatedRun(result, scorecards.get(result.getScorecardId())))
                        .collectList());
    }

    private Mono<MetricDetailResponse.MetricRelatedRunDto> mapRelatedRun(AgentOpsMetricResult result, AgentOpsScorecard scorecard) {
        UUID runId = scorecard == null ? null : scorecard.getRunId();
        if (runId == null) {
            return Mono.just(buildRelatedRun(result, scorecard, null));
        }
        return runReadModelRepository.findRunById(runId, firstNonNull(scorecard.getProjectId(), result.getProjectId()))
                .map(run -> buildRelatedRun(result, scorecard, run))
                .switchIfEmpty(Mono.fromSupplier(() -> buildRelatedRun(result, scorecard, null)));
    }

    private MetricDetailResponse.MetricRelatedRunDto buildRelatedRun(
            AgentOpsMetricResult result,
            AgentOpsScorecard scorecard,
            AgentRunReadModel run
    ) {
        UUID runId = scorecard == null ? null : scorecard.getRunId();
        return MetricDetailResponse.MetricRelatedRunDto.builder()
                .runId(runId)
                .scorecardId(result.getScorecardId())
                .metricResultId(result.getId())
                .modelVersionId(firstNonNull(result.getModelVersionId(), scorecard == null ? null : scorecard.getModelVersionId()))
                .projectId(firstNonNull(result.getProjectId(), scorecard == null ? null : scorecard.getProjectId()))
                .agentName(firstNonBlank(result.getAgentName(), scorecard == null ? null : scorecard.getAgentName(), run == null ? null : run.agentName()))
                .agentLevel(firstNonBlank(scorecard == null ? null : scorecard.getAgentLevel(), run == null ? null : run.agentLevel()))
                .profile(null)
                .modelName(run == null ? null : run.modelName())
                .metricValue(result.getRawValue())
                .normalizedScore(result.getNormalizedScore())
                .status(result.getStatus())
                .verdict(firstNonBlank(scorecard == null ? null : scorecard.getVerdict(), run == null ? null : run.verdict()))
                .durationMs(run == null ? null : run.durationMs())
                .costUsd(run == null || run.costUsd() == null ? null : BigDecimal.valueOf(run.costUsd()))
                .totalTokens(run == null ? null : run.totalTokens())
                .calculatedAt(result.getCalculatedAt())
                .build();
    }

    private Mono<MetricDetailResponse.MetricUsageDto> buildUsage(
            AgentOpsMetricDefinition metric,
            List<MetricDetailResponse.MetricSourceLinkDto> sources,
            List<MetricDetailResponse.MetricDomainLinkDto> domains,
            List<MetricDetailResponse.MetricProfileLinkDto> profiles,
            List<MetricDetailResponse.MetricThresholdProfileDto> thresholdProfiles,
            List<AgentOpsMetricScenario> scenarios,
            List<AgentOpsMetricResult> recentResults
    ) {
        Mono<List<AgentOpsEvaluationModelMetricRule>> rulesMono = metricRuleRepository.findByMetricId(metric.getId()).collectList();
        Mono<Long> resultCountMono = metricResultRepository.countByMetricCode(metric.getCode()).defaultIfEmpty(0L);
        Mono<Long> scorecardCountMono = metricResultRepository.countDistinctScorecardsByMetricCode(metric.getCode()).defaultIfEmpty(0L);
        return rulesMono.flatMap(rules -> {
            List<UUID> versionIds = rules.stream()
                    .filter(AgentOpsEvaluationModelMetricRule::isIncluded)
                    .map(AgentOpsEvaluationModelMetricRule::getModelVersionId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            Mono<List<AgentOpsEvaluationModelVersion>> versionsMono = modelVersionRepository.findAllById(versionIds).collectList();
            return Mono.zip(versionsMono, resultCountMono, scorecardCountMono)
                    .map(tuple -> {
                        List<AgentOpsEvaluationModelVersion> versions = tuple.getT1();
                        long publishedVersions = versions.stream()
                                .filter(version -> "published".equalsIgnoreCase(version.getStatus()))
                                .count();
                        long modelCount = versions.stream()
                                .map(AgentOpsEvaluationModelVersion::getModelId)
                                .filter(Objects::nonNull)
                                .distinct()
                                .count();
                        boolean hasRecentFailures = recentResults != null && recentResults.stream()
                                .anyMatch(result -> "fail".equalsIgnoreCase(result.getStatus()));
                        return MetricDetailResponse.MetricUsageDto.builder()
                                .evaluationModelCount(modelCount)
                                .modelVersionCount(versions.size())
                                .publishedModelVersionCount(publishedVersions)
                                .scorecardCount(tuple.getT3())
                                .metricResultCount(tuple.getT2())
                                .sourceCount(sources == null ? 0 : sources.size())
                                .domainCount(domains == null ? 0 : domains.size())
                                .profileCount(profiles == null ? 0 : profiles.size())
                                .thresholdProfileCount(thresholdProfiles == null ? 0 : thresholdProfiles.size())
                                .scenarioCount(scenarios == null ? 0 : scenarios.size())
                                .usedInPublishedModel(publishedVersions > 0)
                                .hasHardGate(metric.isDefaultHardGate() || (thresholdProfiles != null && thresholdProfiles.stream().anyMatch(MetricDetailResponse.MetricThresholdProfileDto::hardGate)))
                                .hasRecentFailures(hasRecentFailures)
                                .build();
                    });
        });
    }

    private List<MetricDetailResponse.MetricChangeHistoryDto> mapChangeHistory(List<AgentOpsAuditEventResponse> events) {
        if (events == null) {
            return List.of();
        }
        return events.stream()
                .map(event -> MetricDetailResponse.MetricChangeHistoryDto.builder()
                        .id(event.id())
                        .action(event.action())
                        .actor(event.actor())
                        .changedFields(extractChangedFields(event.details()))
                        .details(event.details())
                        .createdAt(event.createdAt())
                        .build())
                .toList();
    }

    private List<String> extractChangedFields(Map<String, Object> details) {
        if (details == null) {
            return List.of();
        }
        Object changedFields = details.get("changedFields");
        if (changedFields instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        Object changedSections = details.get("changedSections");
        if (changedSections instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return details.keySet().stream().toList();
    }

    private Map<String, Object> snapshotMetric(AgentOpsMetricDefinition metric) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("code", metric.getCode());
        snapshot.put("name", metric.getName());
        snapshot.put("formula", metric.getFormula());
        snapshot.put("normalization", metric.getNormalization());
        snapshot.put("passThreshold", metric.getPassThreshold());
        snapshot.put("warnThreshold", metric.getWarnThreshold());
        snapshot.put("failThreshold", metric.getFailThreshold());
        snapshot.put("defaultHardGate", metric.isDefaultHardGate());
        snapshot.put("status", statusOf(metric));
        snapshot.put("domains", jsonService.toStringList(metric.getDomains()));
        snapshot.put("profiles", jsonService.toStringList(metric.getProfiles()));
        return snapshot;
    }

    private Map<String, Object> buildDetailAudit(
            Map<String, Object> before,
            AgentOpsMetricDefinition after,
            MetricDetailUpsertRequest request
    ) {
        Map<String, Object> afterSnapshot = snapshotMetric(after);
        List<String> changedFields = afterSnapshot.entrySet().stream()
                .filter(entry -> !Objects.equals(before.get(entry.getKey()), entry.getValue()))
                .map(Map.Entry::getKey)
                .toList();
        List<String> changedSections = new ArrayList<>(changedFields);
        if (request.sources() != null) {
            changedSections.add("sources");
        }
        if (request.domains() != null) {
            changedSections.add("domains");
        }
        if (request.profiles() != null) {
            changedSections.add("profiles");
        }
        if (request.thresholdProfiles() != null) {
            changedSections.add("thresholdProfiles");
        }
        if (request.scenarios() != null) {
            changedSections.add("scenarios");
        }
        return Map.of(
                "changedFields", changedFields,
                "changedSections", changedSections.stream().distinct().toList(),
                "before", before,
                "after", afterSnapshot
        );
    }

    private Object firstPresent(Map<String, Object> map, String... keys) {
        if (map == null) {
            return null;
        }
        for (String key : keys) {
            if (map.containsKey(key) && map.get(key) != null) {
                return map.get(key);
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private <T> T firstNonNull(T first, T second) {
        return first != null ? first : second;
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

    private Mono<List<MetricDetailResponse.MetricSourceLinkDto>> mapSourceLinks(List<AgentOpsMetricSourceLink> links) {
        if (links == null || links.isEmpty()) {
            return Mono.just(List.of());
        }
        List<UUID> sourceIds = links.stream()
                .map(AgentOpsMetricSourceLink::getSourceId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return signalSourceRepository.findAllById(sourceIds)
                .collectMap(AgentOpsSignalSource::getId)
                .map(sources -> links.stream()
                        .sorted(Comparator.comparing(AgentOpsMetricSourceLink::getRole, Comparator.nullsLast(String::compareToIgnoreCase)))
                        .map(link -> {
                            AgentOpsSignalSource source = sources.get(link.getSourceId());
                            return MetricDetailResponse.MetricSourceLinkDto.builder()
                                    .role(defaultString(link.getRole(), "primary"))
                                    .confidence(link.getConfidence())
                                    .sourceCode(source == null ? null : source.getCode())
                                    .sourceName(source == null ? null : source.getName())
                                    .sourceType(source == null ? null : source.getSourceType())
                                    .owner(source == null ? null : source.getOwner())
                                    .build();
                        })
                        .toList());
    }

    private List<MetricDetailResponse.MetricDomainLinkDto> mapDomainLinks(
            List<AgentOpsMetricDomainLink> links,
            Map<String, AgentOpsEvaluationDomain> domainsByCode
    ) {
        if (links == null) {
            return List.of();
        }
        Map<String, String> namesByCode = links.stream()
                .filter(link -> link.getDomainCode() != null && !link.getDomainCode().isBlank())
                .collect(Collectors.toMap(
                        link -> MetricDomainCodes.normalize(link.getDomainCode()),
                        link -> {
                            String code = MetricDomainCodes.normalize(link.getDomainCode());
                            AgentOpsEvaluationDomain domain = domainsByCode.get(code);
                            return MetricDomainCodes.displayName(code, domain == null ? link.getDomainName() : domain.getName());
                        },
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        return namesByCode.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(String::compareToIgnoreCase))
                .map(entry -> MetricDetailResponse.MetricDomainLinkDto.builder()
                        .code(entry.getKey())
                        .name(entry.getValue())
                        .build())
                .toList();
    }

    private List<MetricDetailResponse.MetricProfileLinkDto> mapProfileLinks(List<AgentOpsMetricProfileLink> links) {
        if (links == null) {
            return List.of();
        }
        return links.stream()
                .sorted(Comparator.comparing(AgentOpsMetricProfileLink::getProfileCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .map(link -> MetricDetailResponse.MetricProfileLinkDto.builder()
                        .code(link.getProfileCode())
                        .name(link.getProfileName())
                        .weightHint(link.getWeightHint())
                        .hardGateHint(link.isHardGateHint())
                        .build())
                .toList();
    }

    private List<MetricDetailResponse.MetricThresholdProfileDto> mapThresholdProfiles(List<AgentOpsMetricThresholdProfile> profiles) {
        if (profiles == null) {
            return List.of();
        }
        return profiles.stream()
                .sorted(Comparator.comparing(AgentOpsMetricThresholdProfile::getProfileCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .map(profile -> MetricDetailResponse.MetricThresholdProfileDto.builder()
                        .profileCode(profile.getProfileCode())
                        .passThreshold(profile.getPassThreshold())
                        .warnThreshold(profile.getWarnThreshold())
                        .failThreshold(profile.getFailThreshold())
                        .hardGate(profile.isHardGate())
                        .normalization(profile.getNormalization())
                        .build())
                .toList();
    }

    private MetricDetailResponse.MetricLatestResultDto mapLatest(AgentOpsMetricResult result) {
        if (result == null) {
            return null;
        }
        return MetricDetailResponse.MetricLatestResultDto.builder()
                .rawValue(result.getRawValue())
                .normalizedScore(result.getNormalizedScore())
                .contribution(result.getContribution())
                .status(result.getStatus())
                .hardGate(result.isHardGate())
                .collectorType(result.getCollectorType())
                .sourceConfidence(result.getSourceConfidence())
                .missingDataReason(result.getMissingDataReason())
                .provenance(jsonService.toMap(result.getProvenance()))
                .calculatedAt(result.getCalculatedAt())
                .build();
    }

    private MetricDetailResponse.MetricTrendPointDto mapTrend(AgentOpsMetricResult result) {
        return MetricDetailResponse.MetricTrendPointDto.builder()
                .calculatedAt(result.getCalculatedAt())
                .rawValue(result.getRawValue())
                .normalizedScore(result.getNormalizedScore())
                .status(result.getStatus())
                .build();
    }
}
