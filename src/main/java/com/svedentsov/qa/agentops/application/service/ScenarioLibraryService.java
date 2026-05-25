package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageCopyRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioLibrarySavedViewRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageBulkActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioQualityPolicyUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageBulkActionResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioLibraryResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioLibrarySavedView;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageApprovalEvent;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageDataset;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageMetadata;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageVersion;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageApprovalEventRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioLibrarySavedViewRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageDatasetRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageMetadataRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageVersionRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.ScenarioLibraryReadRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ScenarioLibraryService {

    private static final TypeReference<List<Map<String, Object>>> DATASET_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, Object>> OBJECT_MAP_TYPE = new TypeReference<>() {
    };
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final ScenarioLibraryReadRepository readRepository;
    private final AgentOpsScenarioPackageRepository packageRepository;
    private final AgentOpsPackageScenarioRepository scenarioRepository;
    private final AgentOpsScenarioPackageMetadataRepository metadataRepository;
    private final AgentOpsScenarioPackageApprovalEventRepository approvalEventRepository;
    private final AgentOpsScenarioPackageDatasetRepository datasetRepository;
    private final AgentOpsScenarioLibrarySavedViewRepository savedViewRepository;
    private final AgentOpsScenarioPackageVersionRepository versionRepository;
    private final SupportQualityService supportQualityService;
    private final AgentOpsRecommendationService recommendationService;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsAuditService auditService;
    private final ScenarioLibraryQualityPolicyProperties qualityPolicyProperties;

    public Mono<ScenarioLibraryResponse> getLibrary(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String queryText,
            String agentLevel,
            String agentType,
            String domain,
            String checkType,
            String status,
            String owner,
            Boolean attentionRequired,
            UUID selectedPackageId,
            String sort,
            String direction,
            Integer page,
            Integer pageSize
    ) {
        int safePage = Math.max(1, page == null ? 1 : page);
        int safePageSize = Math.max(5, Math.min(pageSize == null ? 20 : pageSize, 50));
        ScenarioLibraryReadRepository.Query query = new ScenarioLibraryReadRepository.Query(
                projectId,
                modelVersionId,
                environment,
                queryText,
                agentLevel,
                agentType,
                domain,
                checkType,
                status,
                owner,
                normalizeSort(sort),
                normalizeDirection(direction),
                200,
                0
        );
        return readRepository.findPackages(query)
                .collectList()
                .flatMap(rows -> {
                    List<ScenarioLibraryReadRepository.PackageRow> filteredRows = Boolean.TRUE.equals(attentionRequired)
                            ? rows.stream().filter(this::attentionRequired).toList()
                            : rows;
                    UUID resolvedSelectedId = resolveSelectedPackageId(filteredRows, selectedPackageId);
                    List<ScenarioLibraryReadRepository.PackageRow> pageRows = pageRows(filteredRows, safePage, safePageSize);
                    Mono<ScenarioLibraryResponse.PackageDetailDto> detailMono = resolvedSelectedId == null
                            ? Mono.empty()
                            : getPackageDetail(resolvedSelectedId, projectId)
                                    .map(ScenarioLibraryResponse.PackageDetailDto.class::cast);
                    Mono<List<ScenarioLibraryResponse.SavedViewDto>> savedViewsMono = actorResolver.resolve(null)
                            .flatMapMany(savedViewRepository::findVisibleForOwner)
                            .map(this::mapSavedView)
                            .collectList();
                    return Mono.zip(
                                    detailMono.map(Optional::of).defaultIfEmpty(Optional.empty()),
                                    savedViewsMono
                            )
                            .map(tuple -> buildLibraryResponse(
                                    projectId,
                                    modelVersionId,
                                    environment,
                                    queryText,
                                    agentLevel,
                                    agentType,
                                    domain,
                                    checkType,
                                    status,
                                    owner,
                                    attentionRequired,
                                    resolvedSelectedId,
                                    normalizeSort(sort),
                                    normalizeDirection(direction),
                                    safePage,
                                    safePageSize,
                                    filteredRows,
                                    pageRows,
                                    tuple.getT1().orElse(null),
                                    tuple.getT2()
                            ));
                });
    }

    public Mono<ScenarioLibraryResponse.PackageDetailDto> getPackageDetail(UUID packageId, UUID projectId) {
        if (packageId == null) {
            return Mono.error(new IllegalArgumentException("packageId is required"));
        }
        return readRepository.findPackage(packageId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario package not found: " + packageId)))
                .flatMap(row -> {
                    Mono<List<ScenarioLibraryResponse.ScenarioDto>> scenariosMono = readRepository.findScenarios(packageId)
                            .map(this::mapScenario)
                            .collectList();
                    Mono<List<AgentOpsScenarioPackageDataset>> datasetsMono = datasetRepository
                            .findByPackageIdOrderByRoleAscCodeAsc(packageId)
                            .collectList();
                    Mono<List<ScenarioLibraryResponse.TrendPointDto>> trendMono = readRepository.findTrend(packageId, 30)
                            .map(point -> ScenarioLibraryResponse.TrendPointDto.builder()
                                    .date(point.date())
                                    .averageScore(round(point.averageScore(), 1))
                                    .passRate(round(point.passRate(), 1))
                                    .runCount(point.runCount())
                                    .build())
                            .collectList();
                    Mono<ScenarioLibraryResponse.ScoreDistributionDto> distributionMono = readRepository
                            .findScoreDistribution(packageId, 30)
                            .collectList()
                            .map(this::mapDistribution);
                    Mono<List<ScenarioLibraryResponse.RecentFailureDto>> failuresMono = readRepository
                            .findRecentFailures(packageId, 7)
                            .map(this::mapFailure)
                            .collectList();
                    Mono<List<RecommendationResponse>> recommendationsMono = recommendationService
                            .getRecommendations(projectId, row.lastAgentName(), "open", 5)
                            .collectList();
                    Mono<List<ScenarioLibraryResponse.ApprovalEventDto>> eventsMono = approvalEventRepository
                            .findByPackageIdOrderByCreatedAtDesc(packageId)
                            .take(6)
                            .map(this::mapApprovalEvent)
                            .collectList();
                    Mono<Optional<ScenarioLibraryReadRepository.BaselineSnapshot>> baselineMono = readRepository
                            .findBaseline(packageId, row.baselineRunId(), row.baselineScorecardId())
                            .map(Optional::of)
                            .defaultIfEmpty(Optional.empty());
                    Mono<List<ScenarioLibraryResponse.PackageComparisonDto>> comparisonsMono = readRepository
                            .findComparablePackages(packageId, 4)
                            .map(this::mapComparison)
                            .collectList();
                    Mono<List<ScenarioLibraryResponse.PackageVersionDto>> versionsMono = versionRepository
                            .findByPackageIdOrderByCreatedAtDesc(packageId)
                            .take(8)
                            .map(this::mapVersion)
                            .collectList();

                    return Mono.zip(
                                    scenariosMono,
                                    datasetsMono,
                                    trendMono,
                                    distributionMono,
                                    failuresMono,
                                    recommendationsMono,
                                    eventsMono,
                                    baselineMono
                            )
                            .zipWith(comparisonsMono)
                            .zipWith(versionsMono)
                            .map(tuple -> {
                                var detailTuple = tuple.getT1().getT1();
                                return buildDetail(
                                        row,
                                        detailTuple.getT1(),
                                        detailTuple.getT2(),
                                        detailTuple.getT3(),
                                        detailTuple.getT4(),
                                        detailTuple.getT5(),
                                        detailTuple.getT6(),
                                        detailTuple.getT7(),
                                        detailTuple.getT8().orElse(null),
                                        tuple.getT1().getT2(),
                                        tuple.getT2()
                                );
                            });
                });
    }

    public Mono<SupportQualityRunStartResponse> runPackage(UUID packageId, ScenarioPackageRunRequest request) {
        if (packageId == null) {
            return Mono.error(new IllegalArgumentException("packageId is required"));
        }
        ScenarioPackageRunRequest safeRequest = request == null ? ScenarioPackageRunRequest.builder().build() : request;
        return packageRepository.findById(packageId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario package not found: " + packageId)))
                .flatMap(packageEntity -> supportQualityService.startRun(SupportQualityRunRequest.builder()
                        .projectId(safeRequest.projectId())
                        .packageCode(packageEntity.getCode())
                        .modelVersionId(safeRequest.modelVersionId())
                        .environment(blankToDefault(safeRequest.environment(), "prod"))
                        .agentName(requireText(safeRequest.agentName(), "agentName"))
                        .agentLevel(blankToNull(safeRequest.agentLevel()))
                        .language(safeRequest.language())
                        .modelName(requireText(safeRequest.modelName(), "modelName"))
                        .temperature(safeRequest.temperature())
                        .maxTokens(safeRequest.maxTokens())
                        .timeoutSeconds(safeRequest.timeoutSeconds())
                        .parallelism(safeRequest.parallelism())
                        .retryCount(safeRequest.retryCount())
                        .stopOnCriticalFailure(safeRequest.stopOnCriticalFailure())
                        .runMode(safeRequest.runMode())
                        .periodStart(safeRequest.periodStart())
                        .periodEnd(safeRequest.periodEnd())
                        .metricValues(safeRequest.metricValues())
                        .createdBy(safeRequest.createdBy())
                        .build()));
    }

    public Mono<ScenarioLibraryResponse.PackageDetailDto> copyPackage(UUID packageId, ScenarioPackageCopyRequest request) {
        if (packageId == null) {
            return Mono.error(new IllegalArgumentException("packageId is required"));
        }
        ScenarioPackageCopyRequest safeRequest = request == null ? ScenarioPackageCopyRequest.builder().build() : request;
        return packageRepository.findById(packageId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario package not found: " + packageId)))
                .flatMap(sourcePackage -> actorResolver.resolve(safeRequest.actor())
                        .flatMap(actor -> metadataRepository.findByPackageId(packageId)
                                .map(Optional::of)
                                .defaultIfEmpty(Optional.empty())
                                .flatMap(sourceMetadata -> createPackageCopy(sourcePackage, sourceMetadata.orElse(null), safeRequest, actor))));
    }

    public Mono<ScenarioLibraryResponse.PackageDetailDto> updateStatus(
            UUID packageId,
            ScenarioPackageStatusUpdateRequest request
    ) {
        if (packageId == null) {
            return Mono.error(new IllegalArgumentException("packageId is required"));
        }
        ScenarioPackageStatusUpdateRequest safeRequest = request == null
                ? ScenarioPackageStatusUpdateRequest.builder().build()
                : request;
        return packageRepository.findById(packageId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario package not found: " + packageId)))
                .flatMap(packageEntity -> actorResolver.resolve(safeRequest.actor())
                        .flatMap(actor -> metadataRepository.findByPackageId(packageId)
                                .switchIfEmpty(Mono.defer(() -> metadataRepository.save(defaultMetadata(packageEntity, actor))))
                                .flatMap(metadata -> {
                                    String fromApproval = metadata.getApprovalStatus();
                                    applyStatus(metadata, safeRequest, actor);
                                    AgentOpsScenarioPackageApprovalEvent event = AgentOpsScenarioPackageApprovalEvent.builder()
                                            .packageId(packageId)
                                            .fromApprovalStatus(fromApproval)
                                            .toApprovalStatus(metadata.getApprovalStatus())
                                            .lifecycleStatus(metadata.getLifecycleStatus())
                                            .actor(actor)
                                            .comment(blankToNull(safeRequest.comment()))
                                            .reasonCode(blankToNull(safeRequest.reasonCode()))
                                            .slaDueAt(metadata.getApprovalRequestedAt() == null
                                                    ? null
                                                    : metadata.getApprovalRequestedAt().plusHours(safeReviewSlaHours(metadata)))
                                            .metadata(jsonService.toJson(Map.of(
                                                    "source", "scenario-library",
                                                    "packageCode", packageEntity.getCode()
                                            )))
                                            .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                                            .build();
                                    return metadataRepository.save(metadata)
                                            .then(approvalEventRepository.save(event))
                                            .then(auditService.record(
                                                    null,
                                                    "agentops_scenario_package",
                                                    packageId,
                                                    "scenario_package_status_updated",
                                                    actor,
                                                    Map.of(
                                                            "approvalStatus", metadata.getApprovalStatus(),
                                                            "lifecycleStatus", metadata.getLifecycleStatus(),
                                                            "reasonCode", blankToDefault(safeRequest.reasonCode(), "not_specified")
                                                    )
                                            ))
                                            .then(recordVersion(packageId, metadata.getVersion(), "status", actor, blankToDefault(safeRequest.comment(), "Статус пакета обновлен")))
                                            .then(getPackageDetail(packageId, null));
                                })));
    }

    public Mono<ScenarioLibraryResponse.PackageDetailDto> requestApproval(UUID packageId, ScenarioPackageStatusUpdateRequest request) {
        ScenarioPackageStatusUpdateRequest source = request == null
                ? ScenarioPackageStatusUpdateRequest.builder().build()
                : request;
        return updateStatus(packageId, ScenarioPackageStatusUpdateRequest.builder()
                .approvalStatus("qa_review")
                .lifecycleStatus(blankToDefault(source.lifecycleStatus(), "review"))
                .reasonCode(blankToDefault(source.reasonCode(), "qa_review_requested"))
                .comment(source.comment())
                .actor(source.actor())
                .build());
    }

    public Mono<ScenarioLibraryResponse.PackageDetailDto> approve(UUID packageId, ScenarioPackageStatusUpdateRequest request) {
        ScenarioPackageStatusUpdateRequest source = request == null
                ? ScenarioPackageStatusUpdateRequest.builder().build()
                : request;
        return updateStatus(packageId, ScenarioPackageStatusUpdateRequest.builder()
                .approvalStatus("approved")
                .lifecycleStatus(blankToDefault(source.lifecycleStatus(), "approved"))
                .reasonCode(blankToDefault(source.reasonCode(), "qa_approved"))
                .comment(source.comment())
                .actor(source.actor())
                .build());
    }

    public Mono<ScenarioLibraryResponse.PackageDetailDto> updateQualityPolicy(
            UUID packageId,
            ScenarioQualityPolicyUpdateRequest request
    ) {
        if (packageId == null) {
            return Mono.error(new IllegalArgumentException("packageId is required"));
        }
        ScenarioQualityPolicyUpdateRequest safeRequest = request == null
                ? ScenarioQualityPolicyUpdateRequest.builder().build()
                : request;
        return packageRepository.findById(packageId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario package not found: " + packageId)))
                .flatMap(packageEntity -> actorResolver.resolve(safeRequest.actor())
                        .flatMap(actor -> metadataRepository.findByPackageId(packageId)
                                .switchIfEmpty(Mono.defer(() -> metadataRepository.save(defaultMetadata(packageEntity, actor))))
                                .flatMap(metadata -> {
                                    ScenarioPackagePolicy base = defaultScenarioPackagePolicy(metadata.getCheckType(), safeRequest.profileCode());
                                    ScenarioPackagePolicy updated = normalizePolicy(new ScenarioPackagePolicy(
                                            firstNonNull(safeRequest.scoreMin(), base.scoreMin()),
                                            firstNonNull(safeRequest.scoreCriticalMin(), base.scoreCriticalMin()),
                                            firstNonNull(safeRequest.coverageMin(), base.coverageMin()),
                                            safeRequest.maxFailed30d() == null ? base.maxFailed30d() : safeRequest.maxFailed30d(),
                                            safeRequest.failedWarningMin() == null ? base.failedWarningMin() : safeRequest.failedWarningMin(),
                                            safeRequest.failedCriticalMin() == null ? base.failedCriticalMin() : safeRequest.failedCriticalMin(),
                                            safeRequest.requireApproval() == null ? base.requireApproval() : safeRequest.requireApproval(),
                                            safeRequest.staleAfterDays() == null ? base.staleAfterDays() : safeRequest.staleAfterDays(),
                                            safeRequest.reviewSlaHours() == null ? base.reviewSlaHours() : safeRequest.reviewSlaHours()
                                    ));
                                    metadata.setQualityGateProfileCode(policyProfileCode(metadata.getCheckType(), safeRequest.profileCode()));
                                    metadata.setAttentionPolicy(jsonService.toJson(policyPayload(updated)));
                                    metadata.setStaleAfterDays(updated.staleAfterDays());
                                    metadata.setReviewSlaHours(updated.reviewSlaHours());
                                    metadata.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                                    return metadataRepository.save(metadata)
                                            .then(recordVersion(
                                                    packageId,
                                                    metadata.getVersion(),
                                                    "quality_policy",
                                                    actor,
                                                    blankToDefault(safeRequest.comment(), "Обновлены пороги качества")
                                            ))
                                            .then(auditService.record(
                                                    null,
                                                    "agentops_scenario_package",
                                                    packageId,
                                                    "scenario_package_quality_policy_updated",
                                                    actor,
                                                    policyPayload(updated)
                                            ))
                                            .then(getPackageDetail(packageId, null));
                                })));
    }

    public Mono<ScenarioLibraryResponse.SavedViewDto> saveView(ScenarioLibrarySavedViewRequest request) {
        ScenarioLibrarySavedViewRequest safeRequest = request == null
                ? ScenarioLibrarySavedViewRequest.builder().build()
                : request;
        String name = requireText(safeRequest.name(), "name");
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> savedViewRepository.findByOwnerAndName(actor, name)
                        .defaultIfEmpty(AgentOpsScenarioLibrarySavedView.builder()
                                .id(UUID.randomUUID())
                                .owner(actor)
                                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                                .build())
                        .flatMap(view -> {
                            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                            view.setName(name);
                            view.setDescription(blankToNull(safeRequest.description()));
                            view.setFilters(jsonService.toJson(safeRequest.filters() == null ? Map.of() : safeRequest.filters()));
                            view.setShared(Boolean.TRUE.equals(safeRequest.shared()));
                            view.setUpdatedAt(now);
                            if (view.getCreatedAt() == null) {
                                view.setCreatedAt(now);
                            }
                            return savedViewRepository.save(view);
                        }))
                .map(this::mapSavedView);
    }

    public Mono<Void> deleteView(UUID viewId, String actor) {
        if (viewId == null) {
            return Mono.error(new IllegalArgumentException("viewId is required"));
        }
        return actorResolver.resolve(actor)
                .flatMap(resolvedActor -> savedViewRepository.findById(viewId)
                        .filter(view -> view.getOwner() == null || view.getOwner().equals(resolvedActor))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Saved view not found: " + viewId)))
                        .flatMap(savedViewRepository::delete));
    }

    public Mono<ScenarioPackageBulkActionResponse> applyBulkAction(ScenarioPackageBulkActionRequest request) {
        ScenarioPackageBulkActionRequest safeRequest = request == null
                ? ScenarioPackageBulkActionRequest.builder().build()
                : request;
        List<UUID> ids = safeRequest.packageIds() == null
                ? List.of()
                : safeRequest.packageIds().stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Mono.error(new IllegalArgumentException("packageIds are required"));
        }
        String action = normalizeStatus(blankToDefault(safeRequest.action(), "request_approval"));
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> Flux.fromIterable(ids)
                        .flatMap(packageId -> applyBulkActionToPackage(packageId, action, safeRequest, actor))
                        .collectList()
                        .map(updatedIds -> ScenarioPackageBulkActionResponse.builder()
                                .requested(ids.size())
                                .updated(updatedIds.size())
                                .packageIds(updatedIds)
                                .action(action)
                                .build()));
    }

    private Mono<UUID> applyBulkActionToPackage(
            UUID packageId,
            String action,
            ScenarioPackageBulkActionRequest request,
            String actor
    ) {
        return packageRepository.findById(packageId)
                .flatMap(packageEntity -> metadataRepository.findByPackageId(packageId)
                        .switchIfEmpty(Mono.defer(() -> metadataRepository.save(defaultMetadata(packageEntity, actor))))
                        .flatMap(metadata -> {
                            String fromApproval = metadata.getApprovalStatus();
                            switch (action) {
                                case "request_approval" -> {
                                    metadata.setApprovalStatus("qa_review");
                                    metadata.setLifecycleStatus("review");
                                    metadata.setApprovalRequestedBy(actor);
                                    metadata.setApprovalRequestedAt(OffsetDateTime.now(ZoneOffset.UTC));
                                    metadata.setApprovalReasonCode(blankToDefault(request.reasonCode(), "bulk_qa_review"));
                                }
                                case "draft" -> {
                                    metadata.setApprovalStatus("draft");
                                    metadata.setLifecycleStatus("draft");
                                    metadata.setApprovalReasonCode(blankToDefault(request.reasonCode(), "bulk_draft"));
                                }
                                case "deprecated", "archive" -> {
                                    metadata.setLifecycleStatus("deprecated");
                                    metadata.setApprovalReasonCode(blankToDefault(request.reasonCode(), "bulk_deprecated"));
                                }
                                case "owner", "change_owner" -> metadata.setOwner(requireText(request.owner(), "owner"));
                                case "approve" -> {
                                    metadata.setApprovalStatus("approved");
                                    metadata.setLifecycleStatus("approved");
                                    metadata.setApprovedBy(actor);
                                    metadata.setApprovedAt(OffsetDateTime.now(ZoneOffset.UTC));
                                    metadata.setApprovalReasonCode(blankToDefault(request.reasonCode(), "bulk_approved"));
                                }
                                default -> throw new IllegalArgumentException("Unsupported bulk action: " + action);
                            }
                            metadata.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                            AgentOpsScenarioPackageApprovalEvent event = AgentOpsScenarioPackageApprovalEvent.builder()
                                    .packageId(packageId)
                                    .fromApprovalStatus(fromApproval)
                                    .toApprovalStatus(metadata.getApprovalStatus())
                                    .lifecycleStatus(metadata.getLifecycleStatus())
                                    .actor(actor)
                                    .comment(blankToDefault(request.comment(), "Массовое действие: " + action))
                                    .reasonCode(blankToNull(metadata.getApprovalReasonCode()))
                                    .slaDueAt(metadata.getApprovalRequestedAt() == null
                                            ? null
                                            : metadata.getApprovalRequestedAt().plusHours(safeReviewSlaHours(metadata)))
                                    .metadata(jsonService.toJson(Map.of(
                                            "source", "scenario-library-bulk",
                                            "action", action,
                                            "packageCode", packageEntity.getCode()
                                    )))
                                    .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                                    .build();
                            return metadataRepository.save(metadata)
                                    .then(approvalEventRepository.save(event))
                                    .then(recordVersion(
                                            packageId,
                                            metadata.getVersion(),
                                            "bulk_" + action,
                                            actor,
                                            blankToDefault(request.comment(), "Массовое действие: " + action)
                                    ))
                                    .thenReturn(packageId);
                        }));
    }

    private Mono<AgentOpsScenarioPackageVersion> recordVersion(
            UUID packageId,
            String version,
            String changeType,
            String actor,
            String summary
    ) {
        return versionRepository.save(AgentOpsScenarioPackageVersion.builder()
                .id(UUID.randomUUID())
                .packageId(packageId)
                .version(blankToDefault(version, "v1.0.0"))
                .changeType(blankToDefault(changeType, "update"))
                .actor(actor)
                .summary(blankToDefault(summary, "Пакет обновлен"))
                .metadata(jsonService.toJson(Map.of("source", "scenario-library")))
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build());
    }

    private Mono<ScenarioLibraryResponse.PackageDetailDto> createPackageCopy(
            AgentOpsScenarioPackage sourcePackage,
            AgentOpsScenarioPackageMetadata sourceMetadata,
            ScenarioPackageCopyRequest request,
            String actor
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String copyCode = slug(blankToDefault(request.code(), sourcePackage.getCode() + "-copy"));
        String copyName = blankToDefault(request.name(), sourcePackage.getName() + " копия");
        AgentOpsScenarioPackage targetPackage = AgentOpsScenarioPackage.builder()
                .id(UUID.randomUUID())
                .code(copyCode)
                .name(copyName)
                .domainCode(sourcePackage.getDomainCode())
                .description(sourcePackage.getDescription())
                .icon(sourcePackage.getIcon())
                .color(sourcePackage.getColor())
                .scenarioCountCache(sourcePackage.getScenarioCountCache())
                .active(true)
                .sortOrder(sourcePackage.getSortOrder() + 1)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return packageRepository.findByCode(copyCode)
                .flatMap(existing -> Mono.<AgentOpsScenarioPackage>error(new IllegalArgumentException("Scenario package code already exists: " + copyCode)))
                .switchIfEmpty(packageRepository.save(targetPackage))
                .cast(AgentOpsScenarioPackage.class)
                .flatMap(savedPackage -> scenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(sourcePackage.getId())
                        .map(sourceScenario -> copyScenario(sourceScenario, savedPackage.getId(), now))
                        .concatMap(scenarioRepository::save)
                        .then(metadataRepository.save(copyMetadata(savedPackage, sourceMetadata, request, actor, now)))
                        .then(auditService.record(
                                null,
                                "agentops_scenario_package",
                                savedPackage.getId(),
                                "scenario_package_copied",
                                actor,
                                Map.of(
                                        "sourcePackageId", sourcePackage.getId(),
                                        "sourcePackageCode", sourcePackage.getCode(),
                                                "targetPackageCode", savedPackage.getCode()
                                        )
                        ))
                        .then(recordVersion(
                                savedPackage.getId(),
                                nextDraftVersion(sourceMetadata == null ? null : sourceMetadata.getVersion()),
                                "copy",
                                actor,
                                "Создана копия пакета " + sourcePackage.getCode()
                        ))
                        .then(getPackageDetail(savedPackage.getId(), null)));
    }

    private AgentOpsPackageScenario copyScenario(AgentOpsPackageScenario source, UUID packageId, OffsetDateTime now) {
        return AgentOpsPackageScenario.builder()
                .id(UUID.randomUUID())
                .packageId(packageId)
                .code(source.getCode())
                .name(source.getName())
                .description(source.getDescription())
                .locale(source.getLocale())
                .inputPayload(source.getInputPayload())
                .expectedOutcome(source.getExpectedOutcome())
                .riskTags(source.getRiskTags())
                .active(source.isActive())
                .sortOrder(source.getSortOrder())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private AgentOpsScenarioPackageMetadata copyMetadata(
            AgentOpsScenarioPackage savedPackage,
            AgentOpsScenarioPackageMetadata sourceMetadata,
            ScenarioPackageCopyRequest request,
            String actor,
            OffsetDateTime now
    ) {
        return AgentOpsScenarioPackageMetadata.builder()
                .id(UUID.randomUUID())
                .packageId(savedPackage.getId())
                .checkType(sourceMetadata == null ? "functional" : blankToDefault(sourceMetadata.getCheckType(), "functional"))
                .agentType(sourceMetadata == null ? null : blankToNull(sourceMetadata.getAgentType()))
                .owner(blankToDefault(request.owner(), sourceMetadata == null ? actor : blankToDefault(sourceMetadata.getOwner(), actor)))
                .lifecycleStatus("draft")
                .approvalStatus("draft")
                .version(nextDraftVersion(sourceMetadata == null ? null : sourceMetadata.getVersion()))
                .datasetRefs(sourceMetadata == null ? jsonService.toJson(List.of()) : sourceMetadata.getDatasetRefs())
                .tags(sourceMetadata == null ? jsonService.toJson(List.of("draft")) : sourceMetadata.getTags())
                .agentLevels(sourceMetadata == null ? jsonService.toJson(List.of()) : sourceMetadata.getAgentLevels())
                .qualityGateProfileCode(sourceMetadata == null
                        ? policyProfileCode("functional", null)
                        : blankToDefault(sourceMetadata.getQualityGateProfileCode(), policyProfileCode(sourceMetadata.getCheckType(), null)))
                .attentionPolicy(sourceMetadata == null || sourceMetadata.getAttentionPolicy() == null
                        ? defaultAttentionPolicy(sourceMetadata == null ? "functional" : sourceMetadata.getCheckType(), sourceMetadata == null ? null : sourceMetadata.getQualityGateProfileCode())
                        : sourceMetadata.getAttentionPolicy())
                .reviewSlaHours(sourceMetadata == null || sourceMetadata.getReviewSlaHours() == null ? 72 : sourceMetadata.getReviewSlaHours())
                .staleAfterDays(sourceMetadata == null || sourceMetadata.getStaleAfterDays() == null ? 14 : sourceMetadata.getStaleAfterDays())
                .approvalReasonCode(null)
                .qualityGateProposal(jsonService.toJson(Map.of()))
                .approvalRequestedBy(null)
                .approvalRequestedAt(null)
                .approvedBy(null)
                .approvedAt(null)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private AgentOpsScenarioPackageMetadata defaultMetadata(AgentOpsScenarioPackage packageEntity, String actor) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return AgentOpsScenarioPackageMetadata.builder()
                .id(UUID.randomUUID())
                .packageId(packageEntity.getId())
                .checkType("functional")
                .agentType(null)
                .owner(blankToDefault(actor, "AgentOps"))
                .lifecycleStatus("draft")
                .approvalStatus("draft")
                .version("v1.0.0")
                .datasetRefs(jsonService.toJson(List.of()))
                .tags(jsonService.toJson(List.of(packageEntity.getDomainCode(), packageEntity.getCode())))
                .agentLevels(jsonService.toJson(List.of()))
                .qualityGateProfileCode(policyProfileCode(packageEntity.getDomainCode(), null))
                .attentionPolicy(defaultAttentionPolicy(packageEntity.getDomainCode(), null))
                .reviewSlaHours(72)
                .staleAfterDays(14)
                .approvalReasonCode(null)
                .qualityGateProposal(jsonService.toJson(Map.of()))
                .approvedBy(null)
                .approvedAt(null)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private void applyStatus(
            AgentOpsScenarioPackageMetadata metadata,
            ScenarioPackageStatusUpdateRequest request,
            String actor
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String lifecycleStatus = blankToNull(request.lifecycleStatus());
        String approvalStatus = blankToNull(request.approvalStatus());
        if (lifecycleStatus != null) {
            metadata.setLifecycleStatus(normalizeStatus(lifecycleStatus));
        }
        if (approvalStatus != null) {
            metadata.setApprovalStatus(normalizeStatus(approvalStatus));
        }
        String reasonCode = blankToNull(request.reasonCode());
        if (reasonCode != null) {
            metadata.setApprovalReasonCode(normalizeStatus(reasonCode));
        }
        if ("qa_review".equalsIgnoreCase(metadata.getApprovalStatus()) || "review".equalsIgnoreCase(metadata.getApprovalStatus())) {
            metadata.setApprovalRequestedBy(actor);
            metadata.setApprovalRequestedAt(now);
        }
        if ("approved".equalsIgnoreCase(metadata.getApprovalStatus())) {
            metadata.setApprovedBy(actor);
            metadata.setApprovedAt(now);
        }
        metadata.setUpdatedAt(now);
    }

    private ScenarioLibraryResponse buildLibraryResponse(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String queryText,
            String agentLevel,
            String agentType,
            String domain,
            String checkType,
            String status,
            String owner,
            Boolean attentionRequired,
            UUID selectedPackageId,
            String sort,
            String direction,
            int page,
            int pageSize,
            List<ScenarioLibraryReadRepository.PackageRow> allRows,
            List<ScenarioLibraryReadRepository.PackageRow> visibleRows,
            ScenarioLibraryResponse.PackageDetailDto selectedPackage,
            List<ScenarioLibraryResponse.SavedViewDto> savedViews
    ) {
        int totalPages = allRows.isEmpty() ? 1 : BigDecimal.valueOf(allRows.size())
                .divide(BigDecimal.valueOf(pageSize), 0, RoundingMode.CEILING)
                .intValue();
        return ScenarioLibraryResponse.builder()
                .header(ScenarioLibraryResponse.HeaderDto.builder()
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .environment(blankToDefault(environment, "prod"))
                        .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .title("Пакеты сценариев")
                        .subtitle("Каталог пакетов проверок AI-агентов с уровнями L2-L6")
                        .build())
                .filters(ScenarioLibraryResponse.FilterStateDto.builder()
                        .query(blankToNull(queryText))
                        .agentLevel(blankToNull(agentLevel))
                        .agentType(blankToNull(agentType))
                        .domain(blankToNull(domain))
                        .checkType(blankToNull(checkType))
                        .status(blankToNull(status))
                        .owner(blankToNull(owner))
                        .attentionRequired(Boolean.TRUE.equals(attentionRequired))
                        .selectedPackageId(selectedPackageId)
                        .sort(sort)
                        .direction(direction)
                        .page(page)
                        .pageSize(pageSize)
                        .build())
                .levelOptions(multiOptions(allRows, this::agentLevels))
                .checkTypeOptions(options(allRows, ScenarioLibraryReadRepository.PackageRow::checkType))
                .domainOptions(options(allRows, ScenarioLibraryReadRepository.PackageRow::domainCode))
                .agentTypeOptions(options(allRows, ScenarioLibraryReadRepository.PackageRow::agentType))
                .statusOptions(statusOptions(allRows))
                .ownerOptions(options(allRows, ScenarioLibraryReadRepository.PackageRow::owner))
                .savedViews(savedViews)
                .qualityProfiles(qualityProfiles())
                .kpis(buildKpis(allRows))
                .packages(visibleRows.stream().map(this::mapPackageRow).toList())
                .selectedPackage(selectedPackage)
                .page(ScenarioLibraryResponse.PageDto.builder()
                        .page(page)
                        .pageSize(pageSize)
                        .totalItems(allRows.size())
                        .totalPages(totalPages)
                        .build())
                .build();
    }

    private ScenarioLibraryResponse.PackageDetailDto buildDetail(
            ScenarioLibraryReadRepository.PackageRow row,
            List<ScenarioLibraryResponse.ScenarioDto> scenarios,
            List<AgentOpsScenarioPackageDataset> normalizedDatasets,
            List<ScenarioLibraryResponse.TrendPointDto> trend,
            ScenarioLibraryResponse.ScoreDistributionDto distribution,
            List<ScenarioLibraryResponse.RecentFailureDto> failures,
            List<RecommendationResponse> recommendations,
            List<ScenarioLibraryResponse.ApprovalEventDto> approvalEvents,
            ScenarioLibraryReadRepository.BaselineSnapshot baseline,
            List<ScenarioLibraryResponse.PackageComparisonDto> comparisons,
            List<ScenarioLibraryResponse.PackageVersionDto> versions
    ) {
        List<ScenarioLibraryResponse.DatasetDto> packageDatasets = datasets(row, normalizedDatasets);
        List<ScenarioLibraryResponse.AttentionReasonDto> attentionReasons = attentionReasons(row, scenarios, baseline);
        List<RecommendationResponse> mergedRecommendations = mergeMetricRecommendations(row, scenarios, recommendations, attentionReasons);
        ScenarioLibraryResponse.PackageAnalyticsDto analytics = analytics(row, scenarios, baseline, mergedRecommendations);
        ScenarioLibraryResponse.SummaryDto summary = ScenarioLibraryResponse.SummaryDto.builder()
                .scenarioCount(row.scenarioCount())
                .coverage(coverage(row))
                .averageScore(round(row.averageScore30d(), 1))
                .lastScore(round(row.lastScore(), 1))
                .lastVerdict(row.lastVerdict())
                .lastRunAt(row.lastRunAt())
                .runs30d(row.runs30d())
                .passed30d(row.passed30d())
                .failed30d(row.failed30d())
                .build();
        return ScenarioLibraryResponse.PackageDetailDto.builder()
                .id(row.id())
                .code(row.code())
                .name(row.name())
                .description(row.description())
                .domainCode(row.domainCode())
                .checkType(row.checkType())
                .agentType(row.agentType())
                .agentLevels(agentLevels(row))
                .owner(row.owner())
                .version(row.version())
                .lifecycleStatus(row.lifecycleStatus())
                .approvalStatus(row.approvalStatus())
                .runStatus(runStatus(row))
                .healthStatus(healthStatus(row))
                .attentionRequired(attentionRequired(row))
                .stale(stale(row, baseline))
                .staleReason(staleReason(row, baseline))
                .lastRunId(row.lastRunId())
                .lastScorecardId(row.lastScorecardId())
                .summary(summary)
                .trend(trend)
                .scoreDistribution(distribution)
                .scenarios(scenarios)
                .datasets(packageDatasets)
                .baseline(mapBaseline(row, baseline))
                .qualityGates(qualityGates(row))
                .qualityPolicy(qualityPolicy(row))
                .attentionReasons(attentionReasons)
                .analytics(analytics)
                .comparisons(comparisons)
                .versions(versions)
                .approval(ScenarioLibraryResponse.ApprovalDto.builder()
                        .status(row.approvalStatus())
                        .lifecycleStatus(row.lifecycleStatus())
                        .reasonCode(row.approvalReasonCode())
                        .requestedBy(row.approvalRequestedBy())
                        .requestedAt(row.approvalRequestedAt())
                        .approvedBy(row.approvedBy())
                        .approvedAt(row.approvedAt())
                        .slaDueAt(approvalSlaDueAt(row))
                        .overdue(approvalOverdue(row))
                        .events(approvalEvents)
                        .build())
                .recentFailures(failures)
                .recommendations(mergedRecommendations)
                .quickActions(quickActions(row))
                .tabs(List.of(
                        tab("metrics", "Метрики", row.runs30d()),
                        tab("overview", "Обзор", 0),
                        tab("scenarios", "Сценарии", scenarios.size()),
                        tab("datasets", "Датасеты", packageDatasets.size()),
                        tab("baseline", "Эталон", row.baselineRunId() == null && row.baselineScorecardId() == null ? 0 : 1),
                        tab("history", "История", approvalEvents.size())
                ))
                .build();
    }

    private ScenarioLibraryResponse.PackageRowDto mapPackageRow(ScenarioLibraryReadRepository.PackageRow row) {
        return ScenarioLibraryResponse.PackageRowDto.builder()
                .id(row.id())
                .code(row.code())
                .name(row.name())
                .description(row.description())
                .domainCode(row.domainCode())
                .checkType(row.checkType())
                .agentType(row.agentType())
                .agentLevels(agentLevels(row))
                .scenarioCount(row.scenarioCount())
                .coverage(coverage(row))
                .averageScore(round(row.averageScore30d(), 1))
                .lastScore(round(row.lastScore(), 1))
                .lastVerdict(row.lastVerdict())
                .lastRunStatus(row.lastRunStatus())
                .runStatus(runStatus(row))
                .lastRunId(row.lastRunId())
                .lastScorecardId(row.lastScorecardId())
                .lastRunAt(row.lastRunAt())
                .runs30d(row.runs30d())
                .passed30d(row.passed30d())
                .failed30d(row.failed30d())
                .lifecycleStatus(row.lifecycleStatus())
                .approvalStatus(row.approvalStatus())
                .version(row.version())
                .owner(row.owner())
                .tags(jsonService.toStringList(row.tags()))
                .icon(row.icon())
                .color(row.color())
                .healthStatus(healthStatus(row))
                .attentionRequired(attentionRequired(row))
                .stale(stale(row, null))
                .staleReason(staleReason(row, null))
                .attentionReasonCount(attentionReasons(row, List.of(), null).size())
                .build();
    }

    private ScenarioLibraryResponse.KpiStripDto buildKpis(List<ScenarioLibraryReadRepository.PackageRow> rows) {
        int totalScenarios = rows.stream().mapToInt(ScenarioLibraryReadRepository.PackageRow::scenarioCount).sum();
        int runs30d = rows.stream().mapToInt(ScenarioLibraryReadRepository.PackageRow::runs30d).sum();
        int failed30d = rows.stream().mapToInt(ScenarioLibraryReadRepository.PackageRow::failed30d).sum();
        int previousRuns30d = rows.stream().mapToInt(ScenarioLibraryReadRepository.PackageRow::previousRuns30d).sum();
        int previousFailed30d = rows.stream().mapToInt(ScenarioLibraryReadRepository.PackageRow::previousFailed30d).sum();
        BigDecimal averageCoverage = average(rows.stream().map(this::coverage).toList());
        boolean hasPreviousRuns = rows.stream().anyMatch(row -> row.previousRuns30d() > 0);
        BigDecimal previousAverageCoverage = hasPreviousRuns
                ? average(rows.stream()
                        .filter(row -> row.previousRuns30d() > 0)
                        .map(this::previousCoverage)
                        .toList())
                : null;
        BigDecimal averageScore = average(rows.stream()
                .map(this::effectiveScore)
                .filter(Objects::nonNull)
                .toList());
        List<BigDecimal> previousScores = rows.stream()
                .map(ScenarioLibraryReadRepository.PackageRow::previousAverageScore30d)
                .filter(Objects::nonNull)
                .toList();
        BigDecimal previousAverageScore = previousScores.isEmpty() ? null : average(previousScores);
        BigDecimal failedDelta = percentDelta(failed30d, previousFailed30d);
        int approved = (int) rows.stream().filter(row -> "approved".equalsIgnoreCase(row.approvalStatus())).count();
        int review = (int) rows.stream().filter(row -> {
            String status = normalizeStatus(row.approvalStatus());
            return status.contains("review") || status.contains("qa");
        }).count();
        return ScenarioLibraryResponse.KpiStripDto.builder()
                .totalPackages(rows.size())
                .totalScenarios(totalScenarios)
                .averageCoverage(averageCoverage)
                .averageScore(averageScore)
                .runs30d(runs30d)
                .failed30d(failed30d)
                .approvedPackages(approved)
                .reviewPackages(review)
                .totalPackagesDeltaPercent(BigDecimal.ZERO)
                .totalScenariosDeltaPercent(BigDecimal.ZERO)
                .averageCoverageDelta(difference(averageCoverage, previousAverageCoverage))
                .averageScoreDelta(difference(averageScore, previousAverageScore))
                .runs30dDeltaPercent(percentDelta(runs30d, previousRuns30d))
                .failed30dDeltaPercent(failedDelta)
                .failed30dDeltaIsPositive(failedDelta == null || failedDelta.compareTo(BigDecimal.ZERO) <= 0)
                .build();
    }

    private ScenarioLibraryResponse.ScenarioDto mapScenario(ScenarioLibraryReadRepository.ScenarioRow row) {
        return ScenarioLibraryResponse.ScenarioDto.builder()
                .id(row.id())
                .code(row.code())
                .name(row.name())
                .description(row.description())
                .locale(row.locale())
                .riskTags(jsonService.toStringList(row.riskTags()))
                .lastStatus(row.lastStatus())
                .lastScore(round(row.lastScore(), 1))
                .lastVerdict(row.lastVerdict())
                .riskLevel(row.riskLevel())
                .lastRunAt(row.lastRunAt())
                .runCount30d(row.runCount30d())
                .failedCount30d(row.failedCount30d())
                .failureRate30d(round(row.failureRate30d(), 1))
                .flaky(flaky(row))
                .inspectorUrl(row.lastRunId() == null ? null : "/agentops/run-inspector?runId=" + row.lastRunId())
                .failureDiagnosticsUrl(row.lastRunId() == null ? null : "/agentops/runs/" + row.lastRunId() + "/failure-diagnostics")
                .build();
    }

    private ScenarioLibraryResponse.ScoreDistributionDto mapDistribution(List<ScenarioLibraryReadRepository.ScoreBucket> buckets) {
        int total = buckets.stream().mapToInt(ScenarioLibraryReadRepository.ScoreBucket::count).sum();
        List<ScenarioLibraryResponse.ScoreBucketDto> mapped = buckets.stream()
                .map(bucket -> ScenarioLibraryResponse.ScoreBucketDto.builder()
                        .code(bucket.code())
                        .label(bucket.label())
                        .color(bucket.color())
                        .count(bucket.count())
                        .percent(total == 0 ? BigDecimal.ZERO : round(BigDecimal.valueOf(bucket.count())
                                .multiply(ONE_HUNDRED)
                                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP), 1))
                        .build())
                .toList();
        return ScenarioLibraryResponse.ScoreDistributionDto.builder()
                .total(total)
                .buckets(mapped)
                .build();
    }

    private ScenarioLibraryResponse.RecentFailureDto mapFailure(ScenarioLibraryReadRepository.RecentFailure failure) {
        return ScenarioLibraryResponse.RecentFailureDto.builder()
                .runScenarioId(failure.runScenarioId())
                .runId(failure.runId())
                .scenarioCode(failure.scenarioCode())
                .scenarioName(failure.scenarioName())
                .score(round(failure.score(), 1))
                .verdict(failure.verdict())
                .riskLevel(failure.riskLevel())
                .message(failure.message())
                .occurredAt(failure.occurredAt())
                .build();
    }

    private ScenarioLibraryResponse.ApprovalEventDto mapApprovalEvent(AgentOpsScenarioPackageApprovalEvent event) {
        return ScenarioLibraryResponse.ApprovalEventDto.builder()
                .id(event.getId())
                .fromStatus(event.getFromApprovalStatus())
                .toStatus(event.getToApprovalStatus())
                .lifecycleStatus(event.getLifecycleStatus())
                .actor(event.getActor())
                .comment(event.getComment())
                .reasonCode(event.getReasonCode())
                .slaDueAt(event.getSlaDueAt())
                .createdAt(event.getCreatedAt())
                .build();
    }

    private List<ScenarioLibraryResponse.DatasetDto> datasets(
            ScenarioLibraryReadRepository.PackageRow row,
            List<AgentOpsScenarioPackageDataset> normalizedDatasets
    ) {
        if (normalizedDatasets != null && !normalizedDatasets.isEmpty()) {
            return normalizedDatasets.stream()
                    .map(dataset -> ScenarioLibraryResponse.DatasetDto.builder()
                            .code(dataset.getCode())
                            .name(dataset.getName())
                            .kind(dataset.getKind())
                            .role(dataset.getRole())
                            .version(dataset.getVersion())
                            .status(dataset.getStatus())
                            .records(dataset.getRecords())
                            .source(dataset.getSource())
                            .updatedAt(dataset.getUpdatedAt())
                            .metadata(jsonService.toMap(dataset.getMetadata()))
                            .build())
                    .toList();
        }
        List<Map<String, Object>> refs = jsonService.read(row.datasetRefs(), DATASET_LIST_TYPE, List.of());
        if (refs.isEmpty()) {
            return List.of();
        }
        return refs.stream().map(ref -> ScenarioLibraryResponse.DatasetDto.builder()
                        .code(text(ref.get("code")))
                        .name(text(ref.get("name")))
                        .kind(text(ref.get("kind")))
                        .role(text(ref.get("role")))
                        .version(text(ref.get("version")))
                        .status(text(ref.get("status")))
                        .records(integer(ref.get("records")))
                        .source("metadata")
                        .updatedAt(null)
                        .metadata(ref)
                        .build())
                .toList();
    }

    private ScenarioLibraryResponse.BaselineDto mapBaseline(
            ScenarioLibraryReadRepository.PackageRow row,
            ScenarioLibraryReadRepository.BaselineSnapshot baseline
    ) {
        if (baseline != null) {
            return ScenarioLibraryResponse.BaselineDto.builder()
                    .runId(baseline.runId())
                    .scorecardId(baseline.scorecardId())
                    .version(baseline.version())
                    .score(round(baseline.score(), 1))
                    .verdict(baseline.verdict())
                    .createdAt(baseline.createdAt())
                    .configured(true)
                    .build();
        }
        return ScenarioLibraryResponse.BaselineDto.builder()
                .runId(row.lastRunId())
                .scorecardId(row.lastScorecardId())
                .version(row.version())
                .score(round(row.lastScore(), 1))
                .verdict(row.lastVerdict())
                .createdAt(row.lastRunAt())
                .configured(row.baselineRunId() != null || row.baselineScorecardId() != null)
                .build();
    }

    private List<ScenarioLibraryResponse.QualityGateDto> qualityGates(ScenarioLibraryReadRepository.PackageRow row) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        List<ScenarioLibraryResponse.QualityGateDto> gates = new ArrayList<>();
        gates.add(gate(
                "average_score",
                "Средняя оценка",
                atLeast(policy.scoreMin()),
                value(row.averageScore30d()),
                compare(row.averageScore30d(), policy.scoreMin(), true),
                "high"
        ));
        gates.add(gate(
                "coverage",
                "Покрытие сценариев",
                atLeastPercent(policy.coverageMin()),
                percent(coverage(row)),
                compare(coverage(row), policy.coverageMin(), true),
                "medium"
        ));
        gates.add(gate(
                "failed_30d",
                "Падения за 30 дней",
                atMost(policy.maxFailed30d()),
                String.valueOf(row.failed30d()),
                row.failed30d() <= policy.maxFailed30d() ? "passed" : "failed",
                "medium"
        ));
        if (policy.requireApproval()) {
            gates.add(gate(
                    "approval",
                    "Утверждение",
                    label("approved"),
                    label(row.approvalStatus()),
                    "approved".equalsIgnoreCase(row.approvalStatus()) ? "passed" : "warning",
                    "low"
            ));
        }
        return gates.stream()
                .sorted(Comparator.comparingInt(gate -> qualityGateOrder(gate.status())))
                .toList();
    }

    private ScenarioLibraryResponse.QualityGateDto gate(
            String code,
            String label,
            String threshold,
            String actual,
            String status,
            String severity
    ) {
        return ScenarioLibraryResponse.QualityGateDto.builder()
                .code(code)
                .label(label)
                .threshold(threshold)
                .actual(actual)
                .status(status)
                .severity(severity)
                .build();
    }

    private ScenarioLibraryResponse.QuickActionsDto quickActions(ScenarioLibraryReadRepository.PackageRow row) {
        String runId = row.lastRunId() == null ? null : row.lastRunId().toString();
        return ScenarioLibraryResponse.QuickActionsDto.builder()
                .canRun(true)
                .canCopy(true)
                .canRequestApproval(!"approved".equalsIgnoreCase(row.approvalStatus()))
                .canApprove(!"approved".equalsIgnoreCase(row.approvalStatus()))
                .canCompareBaseline(row.lastScorecardId() != null || row.baselineScorecardId() != null)
                .runUrl(runId == null ? null : "/agentops/runs/" + runId + "/monitoring")
                .monitoringUrl(runId == null ? null : "/agentops/runs/" + runId + "/monitoring")
                .inspectorUrl(runId == null ? null : "/agentops/run-inspector?runId=" + runId)
                .failureDiagnosticsUrl(runId == null ? null : "/agentops/runs/" + runId + "/failure-diagnostics")
                .baselineUrl(row.lastScorecardId() == null ? null : "/agentops/metrics?scorecardId=" + row.lastScorecardId())
                .build();
    }

    private ScenarioLibraryResponse.QualityPolicyDto qualityPolicy(ScenarioLibraryReadRepository.PackageRow row) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        return ScenarioLibraryResponse.QualityPolicyDto.builder()
                .profileCode(policyProfileCode(row.checkType(), row.qualityGateProfileCode()))
                .scoreMin(policy.scoreMin())
                .scoreCriticalMin(policy.scoreCriticalMin())
                .coverageMin(policy.coverageMin())
                .maxFailed30d(policy.maxFailed30d())
                .failedWarningMin(policy.failedWarningMin())
                .failedCriticalMin(policy.failedCriticalMin())
                .requireApproval(policy.requireApproval())
                .staleAfterDays(policy.staleAfterDays())
                .reviewSlaHours(policy.reviewSlaHours())
                .build();
    }

    private List<ScenarioLibraryResponse.AttentionReasonDto> attentionReasons(
            ScenarioLibraryReadRepository.PackageRow row,
            List<ScenarioLibraryResponse.ScenarioDto> scenarios,
            ScenarioLibraryReadRepository.BaselineSnapshot baseline
    ) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        List<ScenarioLibraryResponse.AttentionReasonDto> reasons = new ArrayList<>();
        BigDecimal score = effectiveScore(row);
        if (score != null && score.compareTo(policy.scoreMin()) < 0) {
            reasons.add(attentionReason(
                    "score_below_gate",
                    "Средняя оценка ниже порога",
                    score.compareTo(policy.scoreCriticalMin()) < 0 ? "critical" : "warning",
                    value(score),
                    atLeast(policy.scoreMin()),
                    "Добавить сценарии на провальные ветки и пересчитать baseline"
            ));
        }
        BigDecimal coverage = coverage(row);
        if (coverage.compareTo(policy.coverageMin()) < 0) {
            reasons.add(attentionReason(
                    "coverage_below_gate",
                    "Покрытие сценариев ниже порога",
                    "warning",
                    percent(coverage),
                    atLeastPercent(policy.coverageMin()),
                    "Добавить сценарии для непокрытых требований и датасетов"
            ));
        }
        if (row.failed30d() > policy.maxFailed30d()) {
            reasons.add(attentionReason(
                    "failed_30d_above_gate",
                    "Слишком много падений за 30 дней",
                    row.failed30d() >= policy.failedCriticalMin() ? "critical" : "warning",
                    String.valueOf(row.failed30d()),
                    atMost(policy.maxFailed30d()),
                    "Разобрать последние сбои и отделить нестабильные сценарии от реальных дефектов"
            ));
        }
        if (policy.requireApproval() && !"approved".equalsIgnoreCase(row.approvalStatus())) {
            reasons.add(attentionReason(
                    "approval_required",
                    "Пакет ожидает утверждения",
                    approvalOverdue(row) ? "critical" : "warning",
                    label(row.approvalStatus()),
                    label("approved"),
                    "Завершить QA review или обновить комментарий с причиной отклонения"
            ));
        }
        if (stale(row, baseline)) {
            reasons.add(attentionReason(
                    "stale_data",
                    "Данные пакета устарели",
                    "warning",
                    staleReason(row, baseline),
                    "≤ " + policy.staleAfterDays() + " дней",
                    "Запустить свежий прогон или обновить baseline"
            ));
        }
        long flakyCount = scenarios.stream().filter(ScenarioLibraryResponse.ScenarioDto::flaky).count();
        if (flakyCount > 0) {
            reasons.add(attentionReason(
                    "flaky_scenarios",
                    "Обнаружены нестабильные сценарии",
                    "warning",
                    String.valueOf(flakyCount),
                    "0",
                    "Изолировать нестабильные сценарии и проверить тестовые данные"
            ));
        }
        return reasons;
    }

    private ScenarioLibraryResponse.AttentionReasonDto attentionReason(
            String code,
            String label,
            String severity,
            String actual,
            String threshold,
            String recommendation
    ) {
        return ScenarioLibraryResponse.AttentionReasonDto.builder()
                .code(code)
                .label(label)
                .severity(severity)
                .actual(actual)
                .threshold(threshold)
                .recommendation(recommendation)
                .build();
    }

    private ScenarioLibraryResponse.PackageAnalyticsDto analytics(
            ScenarioLibraryReadRepository.PackageRow row,
            List<ScenarioLibraryResponse.ScenarioDto> scenarios,
            ScenarioLibraryReadRepository.BaselineSnapshot baseline,
            List<RecommendationResponse> recommendations
    ) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        long flaky = scenarios.stream().filter(ScenarioLibraryResponse.ScenarioDto::flaky).count();
        BigDecimal proposedScore = proposeScoreMin(row, policy);
        BigDecimal proposedCoverage = proposeCoverageMin(row, policy);
        return ScenarioLibraryResponse.PackageAnalyticsDto.builder()
                .flakyScenarioCount((int) flaky)
                .recommendedScenarioCount(recommendedScenarioCount(row, scenarios))
                .baselineOutdated(baselineOutdated(row, baseline))
                .stale(stale(row, baseline))
                .staleReason(staleReason(row, baseline))
                .qualityGateProposal(qualityGateProposalText(row, policy, proposedScore, proposedCoverage))
                .qualityGateProposalScoreMin(proposedScore)
                .qualityGateProposalCoverageMin(proposedCoverage)
                .build();
    }

    private ScenarioLibraryResponse.PackageComparisonDto mapComparison(ScenarioLibraryReadRepository.ComparablePackageRow row) {
        BigDecimal coverage = comparisonCoverage(row);
        String health = comparisonHealth(row, coverage);
        return ScenarioLibraryResponse.PackageComparisonDto.builder()
                .packageId(row.id())
                .packageName(row.name())
                .domainCode(row.domainCode())
                .averageScore(round(row.averageScore30d(), 1))
                .coverage(coverage)
                .failed30d(row.failed30d())
                .healthStatus(health)
                .build();
    }

    private ScenarioLibraryResponse.PackageVersionDto mapVersion(AgentOpsScenarioPackageVersion version) {
        return ScenarioLibraryResponse.PackageVersionDto.builder()
                .id(version.getId())
                .version(version.getVersion())
                .changeType(version.getChangeType())
                .actor(version.getActor())
                .summary(version.getSummary())
                .createdAt(version.getCreatedAt())
                .build();
    }

    private ScenarioLibraryResponse.SavedViewDto mapSavedView(AgentOpsScenarioLibrarySavedView view) {
        return ScenarioLibraryResponse.SavedViewDto.builder()
                .id(view.getId())
                .name(view.getName())
                .description(view.getDescription())
                .filters(jsonService.toMap(view.getFilters()))
                .shared(view.isShared())
                .owner(view.getOwner())
                .updatedAt(view.getUpdatedAt())
                .build();
    }

    private List<ScenarioLibraryResponse.QualityProfileDto> qualityProfiles() {
        return List.of(
                qualityProfile("standard", "Стандартный", qualityPolicyProperties.getStandard()),
                qualityProfile("strict", "Строгий", qualityPolicyProperties.getStrict()),
                qualityProfile("exploratory", "Исследовательский", qualityPolicyProperties.getExploratory())
        );
    }

    private ScenarioLibraryResponse.QualityProfileDto qualityProfile(
            String code,
            String label,
            ScenarioLibraryQualityPolicyProperties.PolicyProperties policy
    ) {
        return ScenarioLibraryResponse.QualityProfileDto.builder()
                .code(code)
                .label(label)
                .scoreMin(policy.getScoreMin())
                .scoreCriticalMin(policy.getScoreCriticalMin())
                .coverageMin(policy.getCoverageMin())
                .maxFailed30d(policy.getMaxFailed30d())
                .failedWarningMin(policy.getFailedWarningMin())
                .failedCriticalMin(policy.getFailedCriticalMin())
                .requireApproval(policy.isRequireApproval())
                .build();
    }

    private List<ScenarioLibraryResponse.FilterOptionDto> options(
            List<ScenarioLibraryReadRepository.PackageRow> rows,
            Function<ScenarioLibraryReadRepository.PackageRow, String> extractor
    ) {
        Map<String, Long> counts = rows.stream()
                .map(extractor)
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.groupingBy(value -> value, LinkedHashMap::new, Collectors.counting()));
        return counts.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                .map(entry -> ScenarioLibraryResponse.FilterOptionDto.builder()
                        .value(entry.getKey())
                        .label(label(entry.getKey()))
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private boolean stale(ScenarioLibraryReadRepository.PackageRow row, ScenarioLibraryReadRepository.BaselineSnapshot baseline) {
        return staleReason(row, baseline) != null;
    }

    private String staleReason(ScenarioLibraryReadRepository.PackageRow row, ScenarioLibraryReadRepository.BaselineSnapshot baseline) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (row.lastRunAt() == null) {
            return "Нет прогонов";
        }
        long ageDays = ChronoUnit.DAYS.between(row.lastRunAt(), now);
        if (ageDays > policy.staleAfterDays()) {
            return "Последний прогон старше " + policy.staleAfterDays() + " дней";
        }
        if (baselineOutdated(row, baseline)) {
            return "Baseline старее последнего прогона";
        }
        return null;
    }

    private boolean baselineOutdated(ScenarioLibraryReadRepository.PackageRow row, ScenarioLibraryReadRepository.BaselineSnapshot baseline) {
        if (row.lastRunAt() == null) {
            return false;
        }
        OffsetDateTime baselineCreatedAt = baseline == null ? null : baseline.createdAt();
        return baselineCreatedAt != null && baselineCreatedAt.isBefore(row.lastRunAt());
    }

    private OffsetDateTime approvalSlaDueAt(ScenarioLibraryReadRepository.PackageRow row) {
        if (row.approvalRequestedAt() == null) {
            return null;
        }
        int hours = scenarioPackagePolicy(row).reviewSlaHours();
        return row.approvalRequestedAt().plusHours(hours);
    }

    private boolean approvalOverdue(ScenarioLibraryReadRepository.PackageRow row) {
        OffsetDateTime dueAt = approvalSlaDueAt(row);
        return dueAt != null
                && !"approved".equalsIgnoreCase(row.approvalStatus())
                && dueAt.isBefore(OffsetDateTime.now(ZoneOffset.UTC));
    }

    private boolean flaky(ScenarioLibraryReadRepository.ScenarioRow row) {
        return row.runCount30d() >= 3
                && row.failedCount30d() > 0
                && row.failedCount30d() < row.runCount30d();
    }

    private int recommendedScenarioCount(
            ScenarioLibraryReadRepository.PackageRow row,
            List<ScenarioLibraryResponse.ScenarioDto> scenarios
    ) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        int coverageGap = coverage(row).compareTo(policy.coverageMin()) < 0
                ? Math.max(1, row.scenarioCount() / 5)
                : 0;
        int failureGap = row.failed30d() > policy.maxFailed30d()
                ? Math.max(1, row.failed30d() - policy.maxFailed30d())
                : 0;
        int flakyGap = (int) scenarios.stream().filter(ScenarioLibraryResponse.ScenarioDto::flaky).count();
        return coverageGap + failureGap + flakyGap;
    }

    private BigDecimal proposeScoreMin(ScenarioLibraryReadRepository.PackageRow row, ScenarioPackagePolicy policy) {
        BigDecimal score = effectiveScore(row);
        if (score == null) {
            return policy.scoreMin();
        }
        if (score.compareTo(policy.scoreMin().add(BigDecimal.valueOf(8))) >= 0 && row.failed30d() <= policy.maxFailed30d()) {
            return policy.scoreMin().add(BigDecimal.valueOf(3)).min(BigDecimal.valueOf(95));
        }
        if (score.compareTo(policy.scoreMin().subtract(BigDecimal.valueOf(10))) < 0) {
            return score.max(policy.scoreCriticalMin()).setScale(0, RoundingMode.HALF_UP);
        }
        return policy.scoreMin();
    }

    private BigDecimal proposeCoverageMin(ScenarioLibraryReadRepository.PackageRow row, ScenarioPackagePolicy policy) {
        BigDecimal coverage = coverage(row);
        if (coverage.compareTo(policy.coverageMin().add(BigDecimal.valueOf(10))) >= 0) {
            return policy.coverageMin().add(BigDecimal.valueOf(5)).min(BigDecimal.valueOf(95));
        }
        if (coverage.compareTo(policy.coverageMin()) < 0) {
            return coverage.max(BigDecimal.valueOf(40)).setScale(0, RoundingMode.HALF_UP);
        }
        return policy.coverageMin();
    }

    private String qualityGateProposalText(
            ScenarioLibraryReadRepository.PackageRow row,
            ScenarioPackagePolicy policy,
            BigDecimal proposedScore,
            BigDecimal proposedCoverage
    ) {
        if (!Objects.equals(proposedScore, policy.scoreMin()) || !Objects.equals(proposedCoverage, policy.coverageMin())) {
            return "Предложение: score >= " + plain(proposedScore) + ", покрытие >= " + plain(proposedCoverage) + "%";
        }
        if (row.runs30d() == 0) {
            return "Сначала накопить свежие прогоны, затем пересчитать пороги";
        }
        return "Текущие пороги соответствуют последним метрикам";
    }

    private BigDecimal comparisonCoverage(ScenarioLibraryReadRepository.ComparablePackageRow row) {
        if (row.scenarioCount() <= 0) {
            return BigDecimal.ZERO;
        }
        return round(BigDecimal.valueOf(row.executedScenarioCount30d())
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(row.scenarioCount()), 2, RoundingMode.HALF_UP)
                .min(ONE_HUNDRED), 1);
    }

    private String comparisonHealth(ScenarioLibraryReadRepository.ComparablePackageRow row, BigDecimal coverage) {
        ScenarioPackagePolicy policy = configuredPolicy(
                defaultScenarioPackagePolicy(row.checkType(), row.qualityGateProfileCode()),
                jsonService.read(row.attentionPolicy(), OBJECT_MAP_TYPE, Map.<String, Object>of())
        );
        BigDecimal score = row.averageScore30d();
        String runStatus = normalizeStatus(firstText(row.lastRunStatus(), row.lastVerdict()));
        if ("failed".equals(runStatus)
                || row.failed30d() >= policy.failedCriticalMin()
                || score != null && score.compareTo(policy.scoreCriticalMin()) < 0) {
            return "critical";
        }
        if (row.failed30d() >= policy.failedWarningMin()
                || coverage.compareTo(policy.coverageMin()) < 0
                || score != null && score.compareTo(policy.scoreMin()) < 0
                || policy.requireApproval() && !"approved".equalsIgnoreCase(row.approvalStatus())) {
            return "warning";
        }
        return "healthy";
    }

    private List<RecommendationResponse> mergeMetricRecommendations(
            ScenarioLibraryReadRepository.PackageRow row,
            List<ScenarioLibraryResponse.ScenarioDto> scenarios,
            List<RecommendationResponse> stored,
            List<ScenarioLibraryResponse.AttentionReasonDto> attentionReasons
    ) {
        List<RecommendationResponse> merged = new ArrayList<>(stored == null ? List.of() : stored);
        attentionReasons.stream()
                .limit(3)
                .map(reason -> metricRecommendation(row, reason))
                .forEach(merged::add);
        int missing = recommendedScenarioCount(row, scenarios);
        if (missing > 0) {
            merged.add(RecommendationResponse.builder()
                    .id(stableId(row.id() + ":coverage-recommendation"))
                    .agentName(row.lastAgentName())
                    .priority(missing > 3 ? "high" : "medium")
                    .title("Добавить сценарии: " + missing)
                    .description("Рекомендация рассчитана по покрытию, падениям и нестабильным сценариям пакета")
                    .expectedImpact(Map.of("recommendedScenarioCount", missing))
                    .status("open")
                    .assignedTo(row.owner())
                    .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                    .updatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                    .build());
        }
        Map<UUID, RecommendationResponse> unique = new LinkedHashMap<>();
        for (RecommendationResponse recommendation : merged) {
            UUID id = recommendation.id() == null
                    ? stableId(row.id() + ":" + recommendation.title() + ":" + recommendation.description())
                    : recommendation.id();
            unique.putIfAbsent(id, recommendation);
        }
        return unique.values().stream().limit(8).toList();
    }

    private RecommendationResponse metricRecommendation(
            ScenarioLibraryReadRepository.PackageRow row,
            ScenarioLibraryResponse.AttentionReasonDto reason
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return RecommendationResponse.builder()
                .id(stableId(row.id() + ":" + reason.code()))
                .agentName(row.lastAgentName())
                .priority("critical".equals(reason.severity()) ? "high" : "medium")
                .title(reason.label())
                .description(reason.recommendation())
                .expectedImpact(Map.of(
                        "reasonCode", reason.code(),
                        "actual", reason.actual(),
                        "threshold", reason.threshold()
                ))
                .status("open")
                .assignedTo(row.owner())
                .dueAt(now.plusDays("critical".equals(reason.severity()) ? 1 : 3))
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private UUID stableId(String source) {
        return UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8));
    }

    private List<ScenarioLibraryResponse.FilterOptionDto> multiOptions(
            List<ScenarioLibraryReadRepository.PackageRow> rows,
            Function<ScenarioLibraryReadRepository.PackageRow, List<String>> extractor
    ) {
        Map<String, Long> counts = rows.stream()
                .flatMap(row -> extractor.apply(row).stream())
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.groupingBy(value -> value, LinkedHashMap::new, Collectors.counting()));
        return counts.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                .map(entry -> ScenarioLibraryResponse.FilterOptionDto.builder()
                        .value(entry.getKey())
                        .label(label(entry.getKey()))
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private List<ScenarioLibraryResponse.FilterOptionDto> statusOptions(List<ScenarioLibraryReadRepository.PackageRow> rows) {
        Map<String, Long> counts = new LinkedHashMap<>();
        rows.forEach(row -> {
            counts.merge(row.lifecycleStatus(), 1L, Long::sum);
            counts.merge(row.approvalStatus(), 1L, Long::sum);
        });
        return counts.entrySet().stream()
                .filter(entry -> entry.getKey() != null && !entry.getKey().isBlank())
                .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                .map(entry -> ScenarioLibraryResponse.FilterOptionDto.builder()
                        .value(entry.getKey())
                        .label(label(entry.getKey()))
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private ScenarioLibraryResponse.TabDto tab(String code, String label, int count) {
        return ScenarioLibraryResponse.TabDto.builder()
                .code(code)
                .label(label)
                .count(count)
                .build();
    }

    private UUID resolveSelectedPackageId(List<ScenarioLibraryReadRepository.PackageRow> rows, UUID requestedPackageId) {
        if (requestedPackageId != null && rows.stream().anyMatch(row -> requestedPackageId.equals(row.id()))) {
            return requestedPackageId;
        }
        return rows.stream().findFirst().map(ScenarioLibraryReadRepository.PackageRow::id).orElse(null);
    }

    private List<ScenarioLibraryReadRepository.PackageRow> pageRows(
            List<ScenarioLibraryReadRepository.PackageRow> rows,
            int page,
            int pageSize
    ) {
        int start = Math.min((page - 1) * pageSize, rows.size());
        int end = Math.min(start + pageSize, rows.size());
        return rows.subList(start, end);
    }

    private BigDecimal coverage(ScenarioLibraryReadRepository.PackageRow row) {
        if (row.scenarioCount() <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(row.executedScenarioCount30d())
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(row.scenarioCount()), 2, RoundingMode.HALF_UP)
                .min(ONE_HUNDRED);
    }

    private BigDecimal previousCoverage(ScenarioLibraryReadRepository.PackageRow row) {
        if (row.scenarioCount() <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(row.previousExecutedScenarioCount30d())
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(row.scenarioCount()), 2, RoundingMode.HALF_UP)
                .min(ONE_HUNDRED);
    }

    private BigDecimal effectiveScore(ScenarioLibraryReadRepository.PackageRow row) {
        return firstNonNull(row.averageScore30d(), row.lastScore());
    }

    private BigDecimal difference(BigDecimal current, BigDecimal previous) {
        if (current == null || previous == null) {
            return null;
        }
        return round(current.subtract(previous), 1);
    }

    private BigDecimal percentDelta(int current, int previous) {
        if (previous <= 0) {
            return null;
        }
        return round(BigDecimal.valueOf(current - previous)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(previous), 2, RoundingMode.HALF_UP), 1);
    }

    private List<String> agentLevels(ScenarioLibraryReadRepository.PackageRow row) {
        LinkedHashSet<String> levels = new LinkedHashSet<>();
        jsonService.toStringList(row.agentLevels()).stream()
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .forEach(levels::add);
        if (row.lastAgentLevel() != null && !row.lastAgentLevel().isBlank()) {
            levels.add(row.lastAgentLevel().trim());
        }
        return List.copyOf(levels);
    }

    private String runStatus(ScenarioLibraryReadRepository.PackageRow row) {
        String status = normalizeStatus(firstText(row.lastRunStatus(), row.lastVerdict()));
        if (status.isBlank()) {
            return row.runs30d() > 0 ? "completed" : "not_run";
        }
        return switch (status) {
            case "pass", "passed", "success", "succeeded", "approved" -> "passed";
            case "fail", "failed", "error" -> "failed";
            case "run", "running", "in_progress", "processing" -> "running";
            case "warn", "warning", "partial" -> "warning";
            default -> status;
        };
    }

    private String healthStatus(ScenarioLibraryReadRepository.PackageRow row) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        BigDecimal score = effectiveScore(row);
        BigDecimal coverage = coverage(row);
        if (row.runs30d() == 0 && row.lastRunAt() == null) {
            return "unknown";
        }
        if ("failed".equals(runStatus(row))
                || row.failed30d() >= policy.failedCriticalMin()
                || score != null && score.compareTo(policy.scoreCriticalMin()) < 0) {
            return "critical";
        }
        if (row.failed30d() >= policy.failedWarningMin()
                || coverage.compareTo(policy.coverageMin()) < 0
                || score != null && score.compareTo(policy.scoreMin()) < 0
                || policy.requireApproval() && !"approved".equalsIgnoreCase(row.approvalStatus())) {
            return "warning";
        }
        return "healthy";
    }

    private boolean attentionRequired(ScenarioLibraryReadRepository.PackageRow row) {
        ScenarioPackagePolicy policy = scenarioPackagePolicy(row);
        String health = healthStatus(row);
        return "critical".equals(health)
                || "warning".equals(health)
                || policy.requireApproval() && !"approved".equalsIgnoreCase(row.approvalStatus());
    }

    private Json defaultAttentionPolicy(String checkType, String profileCode) {
        return jsonService.toJson(policyPayload(defaultScenarioPackagePolicy(checkType, profileCode)));
    }

    private ScenarioPackagePolicy scenarioPackagePolicy(ScenarioLibraryReadRepository.PackageRow row) {
        Map<String, Object> config = jsonService.read(row.attentionPolicy(), OBJECT_MAP_TYPE, Map.<String, Object>of());
        ScenarioPackagePolicy configured = configuredPolicy(defaultScenarioPackagePolicy(row.checkType(), row.qualityGateProfileCode()), config);
        return normalizePolicy(new ScenarioPackagePolicy(
                configured.scoreMin(),
                configured.scoreCriticalMin(),
                configured.coverageMin(),
                configured.maxFailed30d(),
                configured.failedWarningMin(),
                configured.failedCriticalMin(),
                configured.requireApproval(),
                row.staleAfterDays() > 0 ? row.staleAfterDays() : configured.staleAfterDays(),
                row.reviewSlaHours() > 0 ? row.reviewSlaHours() : configured.reviewSlaHours()
        ));
    }

    private ScenarioPackagePolicy defaultScenarioPackagePolicy(String checkType, String profileCode) {
        return switch (policyProfileCode(checkType, profileCode)) {
            case "strict" -> policyFrom(qualityPolicyProperties.getStrict());
            case "exploratory" -> policyFrom(qualityPolicyProperties.getExploratory());
            default -> policyFrom(qualityPolicyProperties.getStandard());
        };
    }

    private String policyProfileCode(String checkType, String profileCode) {
        String profile = normalizeStatus(firstText(profileCode, checkType));
        return switch (profile) {
            case "regulatory", "security", "compliance", "strict" -> "strict";
            case "experimental", "exploratory", "draft" -> "exploratory";
            default -> "standard";
        };
    }

    private ScenarioPackagePolicy policyFrom(ScenarioLibraryQualityPolicyProperties.PolicyProperties policy) {
        return new ScenarioPackagePolicy(
                policy.getScoreMin(),
                policy.getScoreCriticalMin(),
                policy.getCoverageMin(),
                policy.getMaxFailed30d(),
                policy.getFailedWarningMin(),
                policy.getFailedCriticalMin(),
                policy.isRequireApproval(),
                14,
                72
        );
    }

    private ScenarioPackagePolicy configuredPolicy(ScenarioPackagePolicy defaults, Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return normalizePolicy(defaults);
        }
        return normalizePolicy(new ScenarioPackagePolicy(
                policyDecimal(config, defaults.scoreMin(), "scoreMin", "averageScoreMin", "scoreWarning"),
                policyDecimal(config, defaults.scoreCriticalMin(), "scoreCriticalMin", "scoreCritical"),
                policyDecimal(config, defaults.coverageMin(), "coverageMin", "coverageWarning"),
                policyInteger(config, defaults.maxFailed30d(), "maxFailed30d", "failed30dMax"),
                policyInteger(config, defaults.failedWarningMin(), "failedWarningMin", "failedWarning"),
                policyInteger(config, defaults.failedCriticalMin(), "failedCriticalMin", "failedCritical"),
                policyBoolean(config, defaults.requireApproval(), "requireApproval", "approvalRequired"),
                policyInteger(config, defaults.staleAfterDays(), "staleAfterDays", "maxAgeDays"),
                policyInteger(config, defaults.reviewSlaHours(), "reviewSlaHours", "approvalSlaHours")
        ));
    }

    private ScenarioPackagePolicy normalizePolicy(ScenarioPackagePolicy policy) {
        BigDecimal scoreMin = clampPercent(policy.scoreMin());
        BigDecimal scoreCriticalMin = clampPercent(policy.scoreCriticalMin()).min(scoreMin);
        BigDecimal coverageMin = clampPercent(policy.coverageMin());
        int maxFailed30d = Math.max(0, policy.maxFailed30d());
        int failedWarningMin = Math.max(1, policy.failedWarningMin());
        int failedCriticalMin = Math.max(failedWarningMin, policy.failedCriticalMin());
        int staleAfterDays = Math.max(1, policy.staleAfterDays());
        int reviewSlaHours = Math.max(1, policy.reviewSlaHours());
        return new ScenarioPackagePolicy(
                scoreMin,
                scoreCriticalMin,
                coverageMin,
                maxFailed30d,
                failedWarningMin,
                failedCriticalMin,
                policy.requireApproval(),
                staleAfterDays,
                reviewSlaHours
        );
    }

    private Map<String, Object> policyPayload(ScenarioPackagePolicy policy) {
        ScenarioPackagePolicy normalized = normalizePolicy(policy);
        return Map.of(
                "scoreMin", normalized.scoreMin(),
                "scoreCriticalMin", normalized.scoreCriticalMin(),
                "coverageMin", normalized.coverageMin(),
                "maxFailed30d", normalized.maxFailed30d(),
                "failedWarningMin", normalized.failedWarningMin(),
                "failedCriticalMin", normalized.failedCriticalMin(),
                "requireApproval", normalized.requireApproval(),
                "staleAfterDays", normalized.staleAfterDays(),
                "reviewSlaHours", normalized.reviewSlaHours()
        );
    }

    private BigDecimal policyDecimal(Map<String, Object> config, BigDecimal fallback, String... keys) {
        BigDecimal value = decimal(policyValue(config, keys));
        return value == null ? fallback : value;
    }

    private int policyInteger(Map<String, Object> config, int fallback, String... keys) {
        Integer value = integer(policyValue(config, keys));
        return value == null ? fallback : value;
    }

    private boolean policyBoolean(Map<String, Object> config, boolean fallback, String... keys) {
        Object value = policyValue(config, keys);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return fallback;
    }

    private Object policyValue(Map<String, Object> config, String... keys) {
        for (String key : keys) {
            if (config.containsKey(key) && config.get(key) != null) {
                return config.get(key);
            }
        }
        return null;
    }

    private BigDecimal clampPercent(BigDecimal value) {
        BigDecimal safeValue = value == null ? BigDecimal.ZERO : value;
        return safeValue.max(BigDecimal.ZERO).min(ONE_HUNDRED);
    }

    private record ScenarioPackagePolicy(
            BigDecimal scoreMin,
            BigDecimal scoreCriticalMin,
            BigDecimal coverageMin,
            int maxFailed30d,
            int failedWarningMin,
            int failedCriticalMin,
            boolean requireApproval,
            int staleAfterDays,
            int reviewSlaHours
    ) {
    }

    private int qualityGateOrder(String status) {
        return switch (normalizeStatus(status)) {
            case "failed" -> 0;
            case "warning", "unknown" -> 1;
            case "passed" -> 2;
            default -> 3;
        };
    }

    private BigDecimal average(List<BigDecimal> values) {
        List<BigDecimal> safeValues = values.stream().filter(Objects::nonNull).toList();
        if (safeValues.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal sum = safeValues.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return round(sum.divide(BigDecimal.valueOf(safeValues.size()), 2, RoundingMode.HALF_UP), 1);
    }

    private BigDecimal round(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal firstNonNull(BigDecimal left, BigDecimal right) {
        return left == null ? right : left;
    }

    private String firstText(String left, String right) {
        String normalizedLeft = blankToNull(left);
        return normalizedLeft == null ? blankToNull(right) : normalizedLeft;
    }

    private String compare(BigDecimal actual, BigDecimal threshold, boolean higherIsBetter) {
        if (actual == null) {
            return "unknown";
        }
        int comparison = actual.compareTo(threshold);
        boolean passed = higherIsBetter ? comparison >= 0 : comparison <= 0;
        return passed ? "passed" : "failed";
    }

    private String atLeast(BigDecimal value) {
        return ">= " + plain(value);
    }

    private String atLeastPercent(BigDecimal value) {
        return atLeast(value) + "%";
    }

    private String atMost(int value) {
        return "<= " + value;
    }

    private String plain(BigDecimal value) {
        return value == null ? "0" : round(value, 1).toPlainString();
    }

    private String value(BigDecimal value) {
        return value == null ? "Нет данных" : round(value, 1).toPlainString();
    }

    private String percent(BigDecimal value) {
        return value == null ? "Нет данных" : round(value, 1).toPlainString() + "%";
    }

    private String label(String value) {
        if (value == null || value.isBlank()) {
            return "Не задано";
        }
        return switch (normalizeStatus(value)) {
            case "approved" -> "Утвержден";
            case "qa_review", "review" -> "Ревью QA";
            case "draft" -> "Черновик";
            case "deprecated" -> "Устарел";
            case "functional" -> "Функциональная";
            case "regulatory" -> "Регуляторная";
            case "non_functional" -> "Нефункциональная";
            case "support_agent" -> "Агент поддержки";
            default -> value;
        };
    }

    private String normalizeStatus(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String normalizeSort(String value) {
        if (value == null || value.isBlank()) {
            return "latestRunAt";
        }
        return switch (value.trim()) {
            case "name", "scenarioCount", "coverage", "score", "latestRunAt", "status" -> value.trim();
            default -> "latestRunAt";
        };
    }

    private String normalizeDirection(String value) {
        return "asc".equalsIgnoreCase(value) ? "asc" : "desc";
    }

    private String slug(String value) {
        String slug = blankToDefault(value, "scenario-package")
                .trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9а-яё_-]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-|-$", "");
        return slug.isBlank() ? "scenario-package-copy" : slug;
    }

    private String nextDraftVersion(String version) {
        if (version == null || version.isBlank()) {
            return "v1.0.0-draft";
        }
        return version.endsWith("-draft") ? version : version + "-draft";
    }

    private String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private int safeReviewSlaHours(AgentOpsScenarioPackageMetadata metadata) {
        return metadata.getReviewSlaHours() == null || metadata.getReviewSlaHours() <= 0
                ? 72
                : metadata.getReviewSlaHours();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String text(Object value) {
        return value == null ? null : value.toString();
    }

    private Integer integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
