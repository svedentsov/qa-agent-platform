package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.EvidenceLinkBulkReviewRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvidenceLinkReviewRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvidenceTraceResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EvidenceTraceService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final RunReviewDetailsService reviewDetailsService;
    private final RunLineageService runLineageService;
    private final RunInspectorService runInspectorService;
    private final AgentOpsEvaluationRunRepository evaluationRunRepository;
    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;
    private final EvidenceTraceObjectResolver objectResolver;

    @Value("${agentops.evidence-trace.traceability.supports-weight:1.00}")
    private String supportsWeight;

    @Value("${agentops.evidence-trace.traceability.partial-weight:0.50}")
    private String partialWeight;

    @Value("${agentops.evidence-trace.traceability.ambiguous-weight:0.25}")
    private String ambiguousWeight;

    @Value("${agentops.evidence-trace.traceability.unverified-weight:0.25}")
    private String unverifiedWeight;

    public Mono<EvidenceTraceResponse> getEvidenceTrace(
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            String selectedMetricCode,
            String selectedEvidenceId,
            String relationStatus,
            String objectType,
            String query,
            int offset,
            int limit
    ) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        String normalizedRelationStatus = defaultString(relationStatus, "all");
        String normalizedObjectType = defaultString(objectType, "all");
        int normalizedOffset = Math.max(0, offset);
        int normalizedLimit = Math.min(Math.max(1, limit), 100);

        Mono<RunReviewDetailsResponse> reviewMono = reviewDetailsService.getRunReviewDetails(
                runId,
                modelVersionId,
                projectId,
                selectedMetricCode,
                null,
                false
        );
        Mono<RunLineageResponse> lineageMono = runLineageService.getRunLineage(
                runId,
                modelVersionId,
                projectId,
                null,
                selectedMetricCode
        );
        Mono<RunInspectorResponse> inspectorMono = runInspectorService.getRunInspector(
                runId,
                modelVersionId,
                projectId,
                null,
                selectedMetricCode,
                false
        );
        Mono<List<AgentOpsEvidenceLink>> linksMono = evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(runId)
                .collectList();
        Mono<Optional<AgentOpsEvaluationRun>> runMono = evaluationRunRepository.findById(runId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<List<AgentOpsAuditEventResponse>> historyMono = auditService.getEvidenceLinkReviewEvents(runId, 50)
                .collectList();

        return Mono.zip(reviewMono, lineageMono, inspectorMono, linksMono, runMono, historyMono)
                .flatMap(tuple -> objectResolver.resolve(tuple.getT4())
                        .map(resolvedObjects -> buildResponse(
                                tuple.getT1(),
                                tuple.getT2(),
                                tuple.getT3(),
                                tuple.getT4(),
                                resolvedObjects,
                                tuple.getT5(),
                                tuple.getT6(),
                                selectedMetricCode,
                                selectedEvidenceId,
                                normalizedRelationStatus,
                                normalizedObjectType,
                                query,
                                normalizedOffset,
                                normalizedLimit
                        )));
    }

    public Mono<EvidenceTraceResponse.RelatedObjectDto> reviewEvidenceLink(
            UUID runId,
            UUID linkId,
            EvidenceLinkReviewRequest request
    ) {
        if (runId == null || linkId == null) {
            return Mono.error(new IllegalArgumentException("runId и linkId обязательны"));
        }
        EvidenceLinkReviewRequest safe = request == null ? EvidenceLinkReviewRequest.builder().build() : request;
        return evidenceLinkRepository.findById(linkId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Связь доказательства не найдена: " + linkId)))
                .filter(link -> runId.equals(link.getRunId()))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Связь доказательства не относится к запуску: " + runId)))
                .flatMap(link -> applyReviewToLink(link, safe)
                        .map(this::mapPersistedLink));
    }

    public Mono<List<EvidenceTraceResponse.RelatedObjectDto>> bulkReviewEvidenceLinks(
            UUID runId,
            EvidenceLinkBulkReviewRequest request
    ) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        EvidenceLinkBulkReviewRequest safe = request == null ? EvidenceLinkBulkReviewRequest.builder().build() : request;
        Set<UUID> requestedIds = safe.linkIds() == null ? Set.of() : new LinkedHashSet<>(safe.linkIds());
        if (requestedIds.isEmpty()) {
            return Mono.error(new IllegalArgumentException("Нужно передать хотя бы одну связь доказательства"));
        }
        EvidenceLinkReviewRequest singleRequest = EvidenceLinkReviewRequest.builder()
                .relationStatus(safe.relationStatus())
                .verified(safe.verified())
                .coveragePercent(safe.coveragePercent())
                .reviewerId(safe.reviewerId())
                .reviewerNote(safe.reviewerNote())
                .reviewerReason(safe.reviewerReason())
                .owner(safe.owner())
                .metadata(safe.metadata())
                .build();
        return evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(runId)
                .filter(link -> requestedIds.contains(link.getId()))
                .collectList()
                .flatMap(links -> {
                    if (links.size() != requestedIds.size()) {
                        return Mono.error(new IllegalArgumentException("Не все связи доказательств найдены для запуска: " + runId));
                    }
                    return Flux.fromIterable(links)
                            .flatMap(link -> applyReviewToLink(link, singleRequest))
                            .map(this::mapPersistedLink)
                            .collectList();
                });
    }

    private EvidenceTraceResponse buildResponse(
            RunReviewDetailsResponse review,
            RunLineageResponse lineage,
            RunInspectorResponse inspector,
            List<AgentOpsEvidenceLink> persistedLinks,
            Map<String, EvidenceTraceObjectResolver.ResolvedEvidenceObject> resolvedObjects,
            Optional<AgentOpsEvaluationRun> evaluationRun,
            List<AgentOpsAuditEventResponse> reviewHistory,
            String requestedMetricCode,
            String selectedEvidenceId,
            String relationStatus,
            String objectType,
            String query,
            int offset,
            int limit
    ) {
        List<RunReviewDetailsResponse.MetricRowDto> metrics = safeList(review.metrics());
        RunReviewDetailsResponse.MetricRowDto selectedMetric = selectMetric(metrics, requestedMetricCode);
        String selectedMetricCode = selectedMetric == null ? requestedMetricCode : selectedMetric.metricCode();
        List<EvidenceTraceResponse.RelatedObjectDto> allObjects = buildRelatedObjects(
                review,
                lineage,
                persistedLinks,
                resolvedObjects,
                selectedMetricCode
        );
        List<EvidenceTraceResponse.RelatedObjectDto> selectedMetricObjects = filterByMetric(allObjects, selectedMetricCode);
        EvidenceTraceResponse.SelectedMetricDto selectedMetricDto = buildSelectedMetric(selectedMetric, selectedMetricObjects);
        List<EvidenceTraceResponse.RelatedObjectDto> graphObjects = selectedMetricObjects.isEmpty() ? allObjects : selectedMetricObjects;
        List<EvidenceTraceResponse.RelatedObjectDto> filtered = applyFilters(
                allObjects,
                selectedMetricCode,
                selectedEvidenceId,
                relationStatus,
                objectType,
                query
        );
        List<EvidenceTraceResponse.RelatedObjectDto> page = filtered.stream()
                .skip(offset)
                .limit(limit)
                .toList();
        EvidenceTraceResponse.ObjectGraphDto objectGraph = buildObjectGraph(
                review,
                lineage,
                graphObjects,
                selectedMetricDto,
                selectedEvidenceId
        );

        return EvidenceTraceResponse.builder()
                .header(buildHeader(review, lineage, evaluationRun))
                .tabs(buildTabs(review, lineage))
                .graph(buildGraph(lineage, review))
                .objectGraph(objectGraph)
                .selectedMetric(selectedMetricDto)
                .relatedObjects(page)
                .inspector(buildInspector(selectedMetricDto))
                .auditStatus(buildAuditStatus(review, allObjects))
                .qualityMetrics(buildQualityMetrics(allObjects))
                .reviewHistory(mapReviewHistory(reviewHistory))
                .deepLinks(buildDeepLinks(runIdFromReview(review, lineage, evaluationRun), selectedMetricCode, selectedEvidenceId))
                .dataHealth(buildDataHealth(allObjects, persistedLinks, objectGraph))
                .pageMeta(buildPageMeta(
                        selectedMetricCode,
                        selectedEvidenceId,
                        relationStatus,
                        objectType,
                        query,
                        offset,
                        limit,
                        page.size(),
                        filtered.size(),
                        allObjects,
                        review,
                        inspector,
                        persistedLinks
                ))
                .build();
    }

    private EvidenceTraceResponse.HeaderDto buildHeader(
            RunReviewDetailsResponse review,
            RunLineageResponse lineage,
            Optional<AgentOpsEvaluationRun> evaluationRun
    ) {
        RunReviewDetailsResponse.HeaderDto header = review.header();
        RunLineageResponse.RunHeaderDto lineageHeader = lineage.runHeader();
        AgentOpsEvaluationRun run = evaluationRun == null ? null : evaluationRun.orElse(null);
        UUID runId = firstNonNull(header == null ? null : header.runId(), lineageHeader == null ? null : lineageHeader.runId());
        UUID scorecardId = firstNonNull(header == null ? null : header.scorecardId(), lineageHeader == null ? null : lineageHeader.scorecardId(), run == null ? null : run.getScorecardId());
        OffsetDateTime startedAt = firstNonNull(header == null ? null : header.startedAt(), lineageHeader == null ? null : lineageHeader.startedAt());
        BigDecimal score = firstNonNull(header == null ? null : header.score(), lineageHeader == null ? null : scoreRatio(lineageHeader.totalScore()));
        return EvidenceTraceResponse.HeaderDto.builder()
                .runId(runId)
                .displayEvaluationId(displayEvaluationId(scorecardId, runId))
                .displayRunId(firstNonBlank(header == null ? null : header.displayRunId(), displayRunId(runId)))
                .scorecardId(scorecardId)
                .modelVersionId(firstNonNull(header == null ? null : header.modelVersionId(), lineageHeader == null ? null : lineageHeader.modelVersionId(), run == null ? null : run.getModelVersionId()))
                .projectId(firstNonNull(header == null ? null : header.projectId(), lineageHeader == null ? null : lineageHeader.projectId(), run == null ? null : run.getProjectId()))
                .agentName(firstNonBlank(header == null ? null : header.agentName(), lineageHeader == null ? null : lineageHeader.agentName(), run == null ? null : run.getAgentName()))
                .agentLevel(firstNonBlank(header == null ? null : header.agentLevel(), lineageHeader == null ? null : lineageHeader.agentLevel(), run == null ? null : run.getAgentLevel()))
                .scenario(firstNonBlank(header == null ? null : header.scenario(), lineageHeader == null ? null : lineageHeader.scenario()))
                .scenarioVersion(null)
                .modelName(firstNonBlank(header == null ? null : header.modelName(), lineageHeader == null ? null : lineageHeader.modelName(), run == null ? null : run.getModelName()))
                .environment(firstNonBlank(header == null ? null : header.environment(), run == null ? null : run.getEnvironment()))
                .status(firstNonBlank(header == null ? null : header.status(), lineageHeader == null ? null : lineageHeader.status(), run == null ? null : run.getStatus()))
                .verdict(firstNonBlank(header == null ? null : header.verdict(), lineageHeader == null ? null : lineageHeader.verdict(), run == null ? null : run.getVerdict()))
                .score(score)
                .scorePercent(percent(score))
                .confidence(header == null ? null : header.confidence())
                .startedAt(startedAt)
                .calculatedAt(firstNonNull(header == null ? null : null, lineageHeader == null ? null : lineageHeader.calculatedAt()))
                .durationMs(firstNonNull(header == null ? null : header.durationMs(), lineageHeader == null ? null : lineageHeader.durationMs()))
                .initiator(run == null ? null : run.getCreatedBy())
                .build();
    }

    private List<EvidenceTraceResponse.NavigationTabDto> buildTabs(
            RunReviewDetailsResponse review,
            RunLineageResponse lineage
    ) {
        int metrics = safeList(review.metrics()).size();
        int evidence = safeList(review.evidence()).size();
        int trace = safeList(review.trace()).size();
        return List.of(
                tab("overview", "Обзор", 1, false),
                tab("metrics", "Метрики", metrics, false),
                tab("evidence_trace", "Доказательства и трассировка", evidence, true),
                tab("scenarios", "Сценарии", 0, false),
                tab("traces", "Трейсы", trace, false),
                tab("security", "Безопасность", countSecurityEvidence(review), false),
                tab("history", "История", lineage.summary() == null ? 0 : lineage.summary().runEvents(), false)
        );
    }

    private EvidenceTraceResponse.NavigationTabDto tab(String code, String label, int count, boolean active) {
        return EvidenceTraceResponse.NavigationTabDto.builder()
                .code(code)
                .label(label)
                .count(count)
                .active(active)
                .build();
    }

    private EvidenceTraceResponse.GraphDto buildGraph(RunLineageResponse lineage, RunReviewDetailsResponse review) {
        RunLineageResponse.LineageSummaryDto summary = lineage.summary();
        int runEvents = summary == null ? safeList(lineage.eventRows()).size() : summary.runEvents();
        int rawSignals = summary == null ? uniqueCount(safeList(lineage.eventRows()).stream().map(RunLineageResponse.LineageEventRowDto::rawSignalCode).toList()) : summary.rawSignals();
        int derivedSignals = summary == null ? uniqueCount(safeList(lineage.eventRows()).stream().map(RunLineageResponse.LineageEventRowDto::derivedSignalCode).toList()) : summary.derivedSignals();
        int metrics = summary == null ? safeList(review.metrics()).size() : summary.metrics();
        int artifacts = summary == null ? safeList(review.evidence()).size() : Math.max(summary.artifacts(), safeList(review.evidence()).size());
        List<EvidenceTraceResponse.GraphStageDto> stages = List.of(
                stage("run", "Запуск", "Запуск оценки", Math.max(1, Math.min(1, runEvents)), "run", "play", examples(review.header() == null ? null : review.header().displayRunId())),
                stage("signals", "Сигналы", "Сырые сигналы", rawSignals, "signals", "activity", examplesFromRows(lineage, "raw")),
                stage("derived_signals", "Производные сигналы", "Нормализованные и извлеченные сигналы", derivedSignals, "derived", "workflow", examplesFromRows(lineage, "derived")),
                stage("metrics", "Метрики", "Метрики оценки", metrics, "metrics", "gauge", safeList(review.metrics()).stream().map(RunReviewDetailsResponse.MetricRowDto::metricCode).filter(this::hasText).limit(3).toList()),
                stage("verdicts", "Вердикты", "Итоговые решения", hasText(review.header() == null ? null : review.header().verdict()) ? 1 : 0, "verdict", "shield", examples(review.header() == null ? null : review.header().verdict())),
                stage("source_evidence", "Исходные доказательства", "Первичные документы, ссылки и события", artifacts, "evidence", "file-text", safeList(review.evidence()).stream().map(RunReviewDetailsResponse.EvidenceDto::name).filter(this::hasText).limit(3).toList())
        );
        List<EvidenceTraceResponse.GraphEdgeDto> edges = new ArrayList<>();
        for (int index = 0; index < stages.size() - 1; index++) {
            EvidenceTraceResponse.GraphStageDto from = stages.get(index);
            EvidenceTraceResponse.GraphStageDto to = stages.get(index + 1);
            edges.add(EvidenceTraceResponse.GraphEdgeDto.builder()
                    .from(from.code())
                    .to(to.code())
                    .label(from.label() + " -> " + to.label())
                    .count(Math.max(from.count(), to.count()))
                    .build());
        }
        return EvidenceTraceResponse.GraphDto.builder()
                .stages(stages)
                .edges(edges)
                .detailLevel("standard")
                .linkedOnly(false)
                .build();
    }

    private EvidenceTraceResponse.ObjectGraphDto buildObjectGraph(
            RunReviewDetailsResponse review,
            RunLineageResponse lineage,
            List<EvidenceTraceResponse.RelatedObjectDto> relatedObjects,
            EvidenceTraceResponse.SelectedMetricDto selectedMetric,
            String selectedEvidenceId
    ) {
        Map<String, EvidenceTraceResponse.ObjectGraphNodeDto> nodes = new LinkedHashMap<>();
        Map<String, EvidenceTraceResponse.ObjectGraphEdgeDto> edges = new LinkedHashMap<>();
        UUID runId = runIdFromReview(review, lineage, Optional.empty());
        String runRef = firstNonBlank(
                review.header() == null ? null : review.header().displayRunId(),
                displayRunId(runId),
                runId == null ? null : runId.toString(),
                "run"
        );
        String runNodeId = objectNodeId("run", runRef);
        putGraphNode(nodes, EvidenceTraceResponse.ObjectGraphNodeDto.builder()
                .id(runNodeId)
                .objectRef(runRef)
                .objectType("run")
                .label(runRef)
                .subtitle(firstNonBlank(review.header() == null ? null : review.header().scenario(), review.header() == null ? null : review.header().agentName()))
                .column("run")
                .status(normalizeStatus(review.header() == null ? null : review.header().status(), null))
                .coveragePercent(percent(review.header() == null ? null : review.header().score()))
                .confidence(review.header() == null ? null : normalizeConfidence(review.header().confidence()))
                .synthetic(false)
                .metadata(Map.of())
                .build());

        String metricNodeId = null;
        if (selectedMetric != null && hasText(selectedMetric.metricCode())) {
            metricNodeId = objectNodeId("metric", selectedMetric.metricCode());
            putGraphNode(nodes, EvidenceTraceResponse.ObjectGraphNodeDto.builder()
                    .id(metricNodeId)
                    .objectRef(selectedMetric.metricCode())
                    .objectType("metric_result")
                    .label(metricDisplayName(selectedMetric.metricCode(), selectedMetric.metricName()))
                    .subtitle(firstNonBlank(selectedMetric.formula(), "Формула метрики"))
                    .column("metric")
                    .status(selectedMetric.status())
                    .coveragePercent(selectedMetric.scorePercent())
                    .confidence(selectedMetric.confidence())
                    .synthetic(false)
                    .metadata(Map.of("metricCode", selectedMetric.metricCode()))
                    .build());
        }

        for (EvidenceTraceResponse.RelatedObjectDto item : safeList(relatedObjects)) {
            Map<String, Object> metadata = item.metadata() == null ? Map.of() : item.metadata();
            String targetRef = firstNonBlank(
                    textFrom(metadata, "targetRef", "targetObjectRef", "toRef", "toObjectRef"),
                    item.objectId(),
                    item.objectLabel()
            );
            String targetType = normalizeObjectType(firstNonBlank(
                    textFrom(metadata, "targetType", "targetObjectType", "toType", "toObjectType"),
                    item.objectType()
            ));
            String targetColumn = objectGraphColumn(targetType);
            String targetNodeId = objectNodeId(targetColumn, targetRef);
            putGraphNode(nodes, EvidenceTraceResponse.ObjectGraphNodeDto.builder()
                    .id(targetNodeId)
                    .objectRef(targetRef)
                    .objectType(targetType)
                    .label(firstNonBlank(item.objectLabel(), targetRef))
                    .subtitle(firstNonBlank(item.objectSubtitle(), item.source(), item.signalCode()))
                    .column(targetColumn)
                    .status(item.relationStatus())
                    .coveragePercent(item.coveragePercent())
                    .confidence(confidenceScore(item))
                    .synthetic(false)
                    .metadata(graphMetadata(item))
                    .build());

            String sourceRef = firstNonBlank(
                    textFrom(metadata, "sourceRef", "sourceObjectRef", "fromRef", "fromObjectRef", "parentRef", "requirementRef", "testCaseRef", "documentRef", "toolCallRef", "reviewRef"),
                    null
            );
            if (hasText(sourceRef)) {
                String sourceType = normalizeObjectType(firstNonBlank(
                        textFrom(metadata, "sourceType", "sourceObjectType", "fromType", "fromObjectType", "parentType"),
                        inferSourceType(item.relationType(), targetType)
                ));
                String sourceColumn = objectGraphColumn(sourceType);
                String sourceNodeId = objectNodeId(sourceColumn, sourceRef);
                putGraphNode(nodes, EvidenceTraceResponse.ObjectGraphNodeDto.builder()
                        .id(sourceNodeId)
                        .objectRef(sourceRef)
                        .objectType(sourceType)
                        .label(firstNonBlank(textFrom(metadata, "sourceLabel", "fromLabel", "parentLabel"), sourceRef))
                        .subtitle(typeLabel(sourceType))
                        .column(sourceColumn)
                        .status(item.relationStatus())
                        .coveragePercent(item.coveragePercent())
                        .confidence(confidenceScore(item))
                        .synthetic(false)
                        .metadata(Map.of("source", "metadata"))
                        .build());
                putGraphEdge(edges, sourceNodeId, targetNodeId, item, item.relationType(), item.relationStatus());
            } else if (!"run".equals(targetColumn)) {
                putGraphEdge(edges, runNodeId, targetNodeId, item, "initiates", item.relationStatus());
            }

            if (hasText(item.metricCode())) {
                String itemMetricNodeId = objectNodeId("metric", item.metricCode());
                if (!nodes.containsKey(itemMetricNodeId)) {
                    putGraphNode(nodes, EvidenceTraceResponse.ObjectGraphNodeDto.builder()
                            .id(itemMetricNodeId)
                            .objectRef(item.metricCode())
                            .objectType("metric_result")
                            .label(metricDisplayName(item.metricCode(), item.metricName()))
                            .subtitle("Метрика оценки")
                            .column("metric")
                            .status(item.relationStatus())
                            .coveragePercent(item.coveragePercent())
                            .confidence(confidenceScore(item))
                            .synthetic(false)
                            .metadata(Map.of("metricCode", item.metricCode()))
                            .build());
                }
                if (!targetNodeId.equals(itemMetricNodeId)) {
                    putGraphEdge(edges, targetNodeId, itemMetricNodeId, item, "evidences_metric", item.relationStatus());
                }
            } else if (metricNodeId != null && !targetNodeId.equals(metricNodeId)) {
                putGraphEdge(edges, targetNodeId, metricNodeId, item, "evidences_metric", item.relationStatus());
            }
        }

        for (RunLineageResponse.LineageEventRowDto row : safeList(lineage.eventRows())) {
            if (selectedMetric != null && hasText(selectedMetric.metricCode()) && hasText(row.metricCode()) && !equalsNormalized(row.metricCode(), selectedMetric.metricCode())) {
                continue;
            }
            String traceRef = firstNonBlank(row.eventId() == null ? null : row.eventId().toString(), row.eventType() + ":" + row.index());
            String traceNodeId = objectNodeId("tool_call", traceRef);
            String status = normalizeRelationStatus(row.eventStatus());
            putGraphNode(nodes, EvidenceTraceResponse.ObjectGraphNodeDto.builder()
                    .id(traceNodeId)
                    .objectRef(traceRef)
                    .objectType("trace_event")
                    .label(firstNonBlank(row.eventType(), row.rawSignalCode(), "trace_event"))
                    .subtitle(firstNonBlank(row.derivedSignalCode(), row.rawSignalCode(), row.metricCode()))
                    .column("tool_call")
                    .status(status)
                    .coveragePercent(defaultCoverage(status))
                    .confidence(confidenceScore(status, null, false))
                    .synthetic(false)
                    .metadata(row.payload() == null ? Map.of() : row.payload())
                    .build());
            putGraphEdge(edges, runNodeId, traceNodeId, null, "emits_trace", status);
            String rowMetricCode = firstNonBlank(row.metricCode(), selectedMetric == null ? null : selectedMetric.metricCode());
            if (hasText(rowMetricCode)) {
                String rowMetricNodeId = objectNodeId("metric", rowMetricCode);
                if (nodes.containsKey(rowMetricNodeId)) {
                    putGraphEdge(edges, traceNodeId, rowMetricNodeId, null, "feeds_metric", status);
                }
            }
        }

        List<EvidenceTraceResponse.ObjectGraphColumnDto> columns = objectGraphColumns(nodes);
        SelectedGraphPath selectedPath = selectedGraphPath(nodes, edges, selectedEvidenceId);
        return EvidenceTraceResponse.ObjectGraphDto.builder()
                .columns(columns)
                .nodes(new ArrayList<>(nodes.values()))
                .edges(new ArrayList<>(edges.values()))
                .selectedPathNodeIds(selectedPath.nodeIds())
                .selectedPathEdgeIds(selectedPath.edgeIds())
                .viewport(EvidenceTraceResponse.ObjectGraphViewportDto.builder()
                        .layout("columns")
                        .maxVisiblePerColumn(8)
                        .truncated(columns.stream().anyMatch(column -> column.count() > column.visibleCount()))
                        .build())
                .build();
    }

    private EvidenceTraceResponse.GraphStageDto stage(
            String code,
            String label,
            String description,
            int count,
            String tone,
            String icon,
            List<String> examples
    ) {
        return EvidenceTraceResponse.GraphStageDto.builder()
                .code(code)
                .label(label)
                .description(description)
                .count(Math.max(0, count))
                .tone(tone)
                .icon(icon)
                .filterRelationStatus(stageRelationFilter(code))
                .filterObjectType(stageObjectTypeFilter(code))
                .examples(examples == null ? List.of() : examples)
                .build();
    }

    private String stageRelationFilter(String code) {
        return switch (normalize(code)) {
            case "source_evidence" -> "supports";
            case "verdicts" -> "missing";
            default -> "all";
        };
    }

    private String stageObjectTypeFilter(String code) {
        return switch (normalize(code)) {
            case "source_evidence" -> "document";
            case "metrics" -> "metric_result";
            case "signals", "derived_signals" -> "trace_event";
            default -> "all";
        };
    }

    private void putGraphNode(
            Map<String, EvidenceTraceResponse.ObjectGraphNodeDto> nodes,
            EvidenceTraceResponse.ObjectGraphNodeDto node
    ) {
        if (node == null || !hasText(node.id())) {
            return;
        }
        EvidenceTraceResponse.ObjectGraphNodeDto existing = nodes.get(node.id());
        if (existing == null
                || statusRank(node.status()) < statusRank(existing.status())
                || (existing.synthetic() && !node.synthetic())) {
            nodes.put(node.id(), node);
        }
    }

    private void putGraphEdge(
            Map<String, EvidenceTraceResponse.ObjectGraphEdgeDto> edges,
            String sourceNodeId,
            String targetNodeId,
            EvidenceTraceResponse.RelatedObjectDto item,
            String relationType,
            String relationStatus
    ) {
        if (!hasText(sourceNodeId) || !hasText(targetNodeId) || sourceNodeId.equals(targetNodeId)) {
            return;
        }
        String normalizedType = firstNonBlank(relationType, "relates_to");
        String edgeId = sourceNodeId + "->" + targetNodeId + ":" + normalize(normalizedType)
                + (item == null || item.linkId() == null ? "" : ":" + item.linkId());
        if (edges.containsKey(edgeId)) {
            return;
        }
        BigDecimal coverage = item == null ? defaultCoverage(relationStatus) : item.coveragePercent();
        String status = item == null ? normalizeRelationStatus(relationStatus) : item.relationStatus();
        edges.put(edgeId, EvidenceTraceResponse.ObjectGraphEdgeDto.builder()
                .id(edgeId)
                .sourceNodeId(sourceNodeId)
                .targetNodeId(targetNodeId)
                .linkId(item == null ? null : item.linkId())
                .relationType(normalizedType)
                .relationStatus(status)
                .label(relationTypeLabel(normalizedType))
                .coveragePercent(coverage)
                .required(item == null || item.required())
                .verified(item != null && item.verified())
                .impact(problemImpact(status, item == null ? null : item.coveragePercent(), item == null || item.required()))
                .metadata(item == null ? Map.of() : graphMetadata(item))
                .build());
    }

    private List<EvidenceTraceResponse.ObjectGraphColumnDto> objectGraphColumns(Map<String, EvidenceTraceResponse.ObjectGraphNodeDto> nodes) {
        List<String> order = List.of("run", "requirement", "test_case", "source", "tool_call", "review", "metric");
        return order.stream()
                .map(code -> {
                    int count = (int) nodes.values().stream().filter(node -> equalsNormalized(node.column(), code)).count();
                    return EvidenceTraceResponse.ObjectGraphColumnDto.builder()
                            .code(code)
                            .label(objectGraphColumnLabel(code))
                            .count(count)
                            .visibleCount(Math.min(count, 8))
                            .build();
                })
                .toList();
    }

    private SelectedGraphPath selectedGraphPath(
            Map<String, EvidenceTraceResponse.ObjectGraphNodeDto> nodes,
            Map<String, EvidenceTraceResponse.ObjectGraphEdgeDto> edges,
            String selectedEvidenceId
    ) {
        if (!hasText(selectedEvidenceId) || nodes.isEmpty()) {
            return new SelectedGraphPath(List.of(), List.of());
        }
        String normalizedSelection = normalize(selectedEvidenceId);
        Set<String> seedNodeIds = new LinkedHashSet<>();
        Set<String> selectedEdgeIds = new LinkedHashSet<>();
        edges.values().forEach(edge -> {
            if (equalsNormalized(edge.id(), normalizedSelection)
                    || (edge.linkId() != null && equalsNormalized(edge.linkId().toString(), normalizedSelection))) {
                selectedEdgeIds.add(edge.id());
                seedNodeIds.add(edge.sourceNodeId());
                seedNodeIds.add(edge.targetNodeId());
            }
        });
        nodes.values().forEach(node -> {
            if (equalsNormalized(node.id(), normalizedSelection) || equalsNormalized(node.objectRef(), normalizedSelection)) {
                seedNodeIds.add(node.id());
            }
        });
        if (seedNodeIds.isEmpty()) {
            return new SelectedGraphPath(List.of(), List.of());
        }

        Set<String> pathNodeIds = new LinkedHashSet<>(seedNodeIds);
        Set<String> pathEdgeIds = new LinkedHashSet<>(selectedEdgeIds);
        boolean changed;
        int guard = 0;
        do {
            changed = false;
            for (EvidenceTraceResponse.ObjectGraphEdgeDto edge : edges.values()) {
                boolean touchesPath = pathNodeIds.contains(edge.sourceNodeId()) || pathNodeIds.contains(edge.targetNodeId());
                if (touchesPath && pathEdgeIds.add(edge.id())) {
                    changed = true;
                }
                if (touchesPath) {
                    changed = pathNodeIds.add(edge.sourceNodeId()) || changed;
                    changed = pathNodeIds.add(edge.targetNodeId()) || changed;
                }
            }
            guard++;
        } while (changed && guard < 8 && pathNodeIds.size() < 80);
        return new SelectedGraphPath(new ArrayList<>(pathNodeIds), new ArrayList<>(pathEdgeIds));
    }

    private String objectGraphColumn(String objectType) {
        String normalized = normalize(objectType);
        if (normalized.contains("run")) {
            return "run";
        }
        if (normalized.contains("requirement") || normalized.startsWith("req")) {
            return "requirement";
        }
        if (normalized.contains("test_case") || normalized.contains("testcase") || normalized.contains("test case") || normalized.startsWith("tc")) {
            return "test_case";
        }
        if (normalized.contains("tool") || normalized.contains("trace")) {
            return "tool_call";
        }
        if (normalized.contains("review") || normalized.contains("approval")) {
            return "review";
        }
        if (normalized.contains("metric")) {
            return "metric";
        }
        return "source";
    }

    private String objectGraphColumnLabel(String column) {
        return switch (normalize(column)) {
            case "run" -> "Запуск";
            case "requirement" -> "Требования";
            case "test_case" -> "Тест-кейсы";
            case "source" -> "Источники";
            case "tool_call" -> "Инструменты";
            case "review" -> "Ревью";
            case "metric" -> "Метрики";
            default -> hasText(column) ? column : "Объекты";
        };
    }

    private String objectNodeId(String column, String objectRef) {
        String normalizedColumn = hasText(column) ? normalize(column) : "object";
        String normalizedRef = normalize(firstNonBlank(objectRef, "unknown"))
                .replaceAll("[^a-z0-9а-яё_-]+", "_")
                .replaceAll("_+", "_");
        return normalizedColumn + ":" + normalizedRef;
    }

    private Map<String, Object> graphMetadata(EvidenceTraceResponse.RelatedObjectDto item) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (item == null) {
            return metadata;
        }
        if (item.metadata() != null) {
            metadata.putAll(item.metadata());
        }
        putIfPresent(metadata, "objectId", item.objectId());
        putIfPresent(metadata, "objectType", item.objectType());
        putIfPresent(metadata, "metricCode", item.metricCode());
        putIfPresent(metadata, "signalCode", item.signalCode());
        putIfPresent(metadata, "evidenceSource", item.evidenceSource());
        putIfPresent(metadata, "owner", item.owner());
        return metadata;
    }

    private void mergeResolvedMetadata(
            Map<String, Object> metadata,
            String prefix,
            EvidenceTraceObjectResolver.ResolvedEvidenceObject resolved
    ) {
        if (metadata == null || resolved == null) {
            return;
        }
        putIfAbsent(metadata, prefix + "Ref", resolved.objectRef());
        putIfAbsent(metadata, prefix + "Type", resolved.objectType());
        putIfAbsent(metadata, prefix + "Label", resolved.label());
        putIfAbsent(metadata, prefix + "Subtitle", resolved.subtitle());
        putIfAbsent(metadata, prefix + "Status", resolved.status());
        putIfAbsent(metadata, prefix + "Owner", resolved.owner());
        putIfAbsent(metadata, prefix + "Confidence", resolved.confidence());
        putIfAbsent(metadata, prefix + "UpdatedAt", resolved.updatedAt());
        if (resolved.metadata() != null) {
            resolved.metadata().forEach((key, value) -> putIfAbsent(metadata, prefix + capitalize(key), value));
        }
    }

    private void putIfPresent(Map<String, Object> values, String key, Object value) {
        if (value != null && (!(value instanceof String text) || hasText(text))) {
            values.put(key, value);
        }
    }

    private void putIfAbsent(Map<String, Object> values, String key, Object value) {
        if (values != null && !values.containsKey(key) && value != null && (!(value instanceof String text) || hasText(text))) {
            values.put(key, value);
        }
    }

    private String inferSourceType(String relationType, String targetType) {
        String relation = normalize(relationType);
        if (relation.contains("require")) {
            return "requirement";
        }
        if (relation.contains("review") || relation.contains("approve")) {
            return "review_comment";
        }
        if (relation.contains("tool") || relation.contains("generate")) {
            return "tool_trace";
        }
        String target = normalize(targetType);
        if (target.contains("test")) {
            return "requirement";
        }
        if (target.contains("document") || target.contains("citation")) {
            return "test_case";
        }
        if (target.contains("metric")) {
            return "review_comment";
        }
        return "document";
    }

    private String normalizeRelationType(String relationType, String sourceType, String targetType) {
        String relation = normalize(firstNonBlank(relationType, "supports"))
                .replace('-', '_')
                .replace(' ', '_');
        if (List.of(
                "requirement_to_test_case",
                "test_case_to_source",
                "requirement_to_source",
                "test_case_to_tool_call",
                "tool_call_to_source",
                "review_to_test_case",
                "evidences_metric",
                "feeds_metric",
                "emits_trace",
                "initiates",
                "derived_from",
                "generated_by",
                "generated_from",
                "validated_by",
                "reviewed_by"
        ).contains(relation)) {
            return relation;
        }
        String sourceColumn = objectGraphColumn(sourceType);
        String targetColumn = objectGraphColumn(targetType);
        if ("requirement".equals(sourceColumn) && "test_case".equals(targetColumn)) {
            return "requirement_to_test_case";
        }
        if ("test_case".equals(sourceColumn) && "source".equals(targetColumn)) {
            return "test_case_to_source";
        }
        if ("requirement".equals(sourceColumn) && "source".equals(targetColumn)) {
            return "requirement_to_source";
        }
        if ("test_case".equals(sourceColumn) && "tool_call".equals(targetColumn)) {
            return "test_case_to_tool_call";
        }
        if ("tool_call".equals(sourceColumn) && "source".equals(targetColumn)) {
            return "tool_call_to_source";
        }
        if ("review".equals(sourceColumn) && "test_case".equals(targetColumn)) {
            return "review_to_test_case";
        }
        if (relation.contains("generate")) {
            return "generated_by";
        }
        if (relation.contains("validate")) {
            return "validated_by";
        }
        if (relation.contains("derive")) {
            return "derived_from";
        }
        return relation;
    }

    private String typeLabel(String objectType) {
        return switch (normalizeObjectType(objectType)) {
            case "run" -> "Запуск";
            case "requirement" -> "Требование";
            case "test_case" -> "Тест-кейс";
            case "document" -> "Источник";
            case "citation" -> "Цитата";
            case "tool_trace", "trace_event" -> "Инструмент";
            case "review_comment", "approval_action" -> "Ревью";
            case "metric_result" -> "Метрика";
            default -> hasText(objectType) ? objectType : "Объект";
        };
    }

    private String relationTypeLabel(String relationType) {
        return switch (normalize(relationType)) {
            case "requirement_to_test_case" -> "Требование -> тест-кейс";
            case "test_case_to_source" -> "Тест-кейс -> источник";
            case "requirement_to_source" -> "Требование -> источник";
            case "test_case_to_tool_call" -> "Тест-кейс -> вызов инструмента";
            case "tool_call_to_source" -> "Вызов инструмента -> источник";
            case "review_to_test_case" -> "Ревью -> тест-кейс";
            case "generated_by" -> "Сгенерировано инструментом";
            case "validated_by" -> "Проверено инструментом";
            case "derived_from" -> "Получено из";
            case "requires" -> "Требует";
            case "supports" -> "Поддерживает";
            case "covers" -> "Покрывает";
            case "validates" -> "Валидирует";
            case "cites" -> "Цитирует";
            case "generated_from" -> "Сгенерировано из";
            case "reviewed_by" -> "Проверено ревью";
            case "evidences_metric" -> "Доказательство метрики";
            case "feeds_metric" -> "Передает данные метрике";
            case "emits_trace" -> "Создает трейс";
            case "initiates" -> "Инициирует";
            default -> hasText(relationType) ? relationType.replace('_', ' ') : "Связь";
        };
    }

    private BigDecimal confidenceScore(EvidenceTraceResponse.RelatedObjectDto item) {
        if (item == null) {
            return null;
        }
        Map<String, Object> metadata = item.metadata() == null ? Map.of() : item.metadata();
        BigDecimal explicit = normalizeConfidence(decimal(firstObject(metadata, "confidence", "confidenceScore", "confidence_score", "reviewConfidence")));
        if (explicit != null) {
            return explicit;
        }
        return confidenceScore(item.relationStatus(), item.coveragePercent(), item.verified());
    }

    private BigDecimal confidenceScore(String status, BigDecimal coveragePercent, boolean verified) {
        BigDecimal coverage = firstNonNull(coveragePercent, defaultCoverage(status), BigDecimal.valueOf(50));
        BigDecimal confidence = coverage.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP);
        if (!verified) {
            confidence = confidence.multiply(BigDecimal.valueOf(0.85));
        }
        if ("ambiguous".equals(normalizeRelationStatus(status))) {
            confidence = confidence.min(BigDecimal.valueOf(0.65));
        }
        return clampRatio(confidence);
    }

    private BigDecimal normalizeConfidence(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.compareTo(BigDecimal.ONE) > 0
                ? value.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP)
                : value;
        return clampRatio(normalized);
    }

    private BigDecimal clampRatio(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private List<EvidenceTraceResponse.RelatedObjectDto> buildRelatedObjects(
            RunReviewDetailsResponse review,
            RunLineageResponse lineage,
            List<AgentOpsEvidenceLink> persistedLinks,
            Map<String, EvidenceTraceObjectResolver.ResolvedEvidenceObject> resolvedObjects,
            String selectedMetricCode
    ) {
        Map<UUID, RunReviewDetailsResponse.EvidenceDto> evidenceById = safeList(review.evidence()).stream()
                .filter(evidence -> evidence.id() != null)
                .collect(Collectors.toMap(
                        RunReviewDetailsResponse.EvidenceDto::id,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        return safeList(persistedLinks).stream()
                .map(link -> mapPersistedLink(
                        link,
                        link.getEvidenceArtifactId() == null ? null : evidenceById.get(link.getEvidenceArtifactId()),
                        resolvedObjects
                ))
                .sorted(Comparator
                        .comparing((EvidenceTraceResponse.RelatedObjectDto item) -> statusRank(item.relationStatus()))
                        .thenComparing(EvidenceTraceResponse.RelatedObjectDto::lastUpdated, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(EvidenceTraceResponse.RelatedObjectDto::objectLabel, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    private EvidenceTraceResponse.RelatedObjectDto mapPersistedLink(AgentOpsEvidenceLink link) {
        return mapPersistedLink(link, null, Map.of());
    }

    private EvidenceTraceResponse.RelatedObjectDto mapPersistedLink(
            AgentOpsEvidenceLink link,
            RunReviewDetailsResponse.EvidenceDto evidence
    ) {
        return mapPersistedLink(link, evidence, Map.of());
    }

    private EvidenceTraceResponse.RelatedObjectDto mapPersistedLink(
            AgentOpsEvidenceLink link,
            RunReviewDetailsResponse.EvidenceDto evidence,
            Map<String, EvidenceTraceObjectResolver.ResolvedEvidenceObject> resolvedObjects
    ) {
        Map<String, Object> metadata = safeMap(link.getMetadata());
        String status = normalizeRelationStatus(link.getRelationStatus());
        if (evidence != null && evidence.metadata() != null) {
            evidence.metadata().forEach(metadata::putIfAbsent);
        }
        String targetRef = firstNonBlank(
                textFrom(metadata, "targetRef", "targetObjectRef", "toRef", "toObjectRef"),
                link.getObjectRef(),
                evidence == null ? null : evidence.uri(),
                link.getId() == null ? null : link.getId().toString()
        );
        String targetType = normalizeObjectType(firstNonBlank(
                textFrom(metadata, "targetType", "targetObjectType", "toType", "toObjectType"),
                link.getObjectType(),
                evidence == null ? null : evidence.artifactType()
        ));
        String sourceRef = firstNonBlank(
                textFrom(metadata, "sourceRef", "sourceObjectRef", "fromRef", "fromObjectRef", "parentRef", "requirementRef", "testCaseRef", "documentRef", "toolCallRef", "reviewRef"),
                null
        );
        String sourceType = normalizeObjectType(firstNonBlank(
                textFrom(metadata, "sourceType", "sourceObjectType", "fromType", "fromObjectType", "parentType"),
                inferSourceType(link.getRelationType(), targetType)
        ));
        EvidenceTraceObjectResolver.ResolvedEvidenceObject target = objectResolver.find(resolvedObjects, targetType, targetRef);
        EvidenceTraceObjectResolver.ResolvedEvidenceObject source = objectResolver.find(resolvedObjects, sourceType, sourceRef);
        mergeResolvedMetadata(metadata, "target", target);
        mergeResolvedMetadata(metadata, "source", source);
        String relationType = normalizeRelationType(firstNonBlank(
                textFrom(metadata, "relationType", "linkType", "evidenceRelation"),
                link.getRelationType(),
                "supports"
        ), sourceType, targetType);
        return EvidenceTraceResponse.RelatedObjectDto.builder()
                .linkId(link.getId())
                .objectId(targetRef)
                .objectLabel(firstNonBlank(target == null ? null : target.label(), textFrom(metadata, "targetLabel", "label", "name", "title"), link.getObjectRef(), evidence == null ? null : evidence.name(), evidence == null ? null : evidence.uri(), link.getObjectType()))
                .objectSubtitle(firstNonBlank(target == null ? null : target.subtitle(), textFrom(metadata, "targetSubtitle", "subtitle", "uri", "source"), evidence == null ? null : evidence.uri(), evidence == null ? null : evidence.contentHash(), link.getSignalCode(), targetType))
                .objectType(targetType)
                .source(firstNonBlank(source == null ? null : source.label(), textFrom(metadata, "sourceLabel", "source", "sourceType"), evidence == null ? null : evidence.artifactType(), "Связь доказательства"))
                .metricCode(link.getMetricCode())
                .metricName(metricDisplayName(link.getMetricCode(), textFrom(metadata, "metricName", "metric_name")))
                .signalCode(link.getSignalCode())
                .relationType(relationType)
                .relationStatus(status)
                .relationLabel(statusLabel(status))
                .evidenceSource("stored_link")
                .evidenceSourceLabel(evidenceSourceLabel("stored_link"))
                .coveragePercent(firstNonNull(link.getCoveragePercent(), defaultCoverage(status)))
                .required(link.isRequired())
                .verified(link.isVerified())
                .reviewerId(link.getReviewerId())
                .reviewerNote(link.getReviewerNote())
                .reviewerReason(textFrom(metadata, "reviewerReason", "reason"))
                .missingReason(missingReason(status, metadata, link.getReviewerNote()))
                .owner(firstNonBlank(textFrom(metadata, "owner", "assignee"), target == null ? null : target.owner(), source == null ? null : source.owner()))
                .lastUpdated(firstNonNull(link.getUpdatedAt(), target == null ? null : target.updatedAt(), source == null ? null : source.updatedAt(), link.getCreatedAt(), evidence == null ? null : evidence.createdAt()))
                .metadata(metadata)
                .build();
    }

    private RunReviewDetailsResponse.MetricRowDto selectMetric(
            List<RunReviewDetailsResponse.MetricRowDto> metrics,
            String requestedMetricCode
    ) {
        if (hasText(requestedMetricCode)) {
            Optional<RunReviewDetailsResponse.MetricRowDto> requested = metrics.stream()
                    .filter(metric -> equalsNormalized(metric.metricCode(), requestedMetricCode))
                    .findFirst();
            if (requested.isPresent()) {
                return requested.get();
            }
        }
        return metrics.stream()
                .filter(metric -> equalsNormalized(metric.metricCode(), "traceability_completeness"))
                .findFirst()
                .or(() -> metrics.stream().filter(metric -> containsAny(metric.groupCode(), "traceability") || containsAny(metric.groupName(), "trace")).findFirst())
                .or(() -> metrics.stream().filter(metric -> isRisk(metric.status()) || Boolean.FALSE.equals(metric.thresholdPassed())).findFirst())
                .or(() -> metrics.stream().max(Comparator.comparing(metric -> valueOrZero(metric.contribution()).abs())))
                .orElse(null);
    }

    private EvidenceTraceResponse.SelectedMetricDto buildSelectedMetric(
            RunReviewDetailsResponse.MetricRowDto metric,
            List<EvidenceTraceResponse.RelatedObjectDto> relatedObjects
    ) {
        int supportedCount = (int) relatedObjects.stream()
                .filter(item -> "supports".equals(item.relationStatus()) || "partial".equals(item.relationStatus()))
                .count();
        int missingCount = (int) relatedObjects.stream()
                .filter(item -> "missing".equals(item.relationStatus()))
                .count();
        int ambiguousCount = (int) relatedObjects.stream()
                .filter(item -> "ambiguous".equals(item.relationStatus()))
                .count();
        List<EvidenceTraceResponse.EvidenceSummaryDto> supported = relatedObjects.stream()
                .filter(item -> "supports".equals(item.relationStatus()) || "partial".equals(item.relationStatus()))
                .map(this::summary)
                .limit(28)
                .toList();
        List<EvidenceTraceResponse.EvidenceSummaryDto> missing = relatedObjects.stream()
                .filter(item -> "missing".equals(item.relationStatus()))
                .map(this::summary)
                .limit(20)
                .toList();
        List<EvidenceTraceResponse.EvidenceSummaryDto> ambiguous = relatedObjects.stream()
                .filter(item -> "ambiguous".equals(item.relationStatus()))
                .map(this::summary)
                .limit(20)
                .toList();
        FormulaData formula = formulaData(metric, relatedObjects);
        List<EvidenceTraceResponse.RelationCoverageDto> relationCoverage = buildRelationCoverage(relatedObjects);
        List<EvidenceTraceResponse.ProblemLinkDto> problemLinks = buildProblemLinks(relatedObjects);
        BigDecimal confidence = metricConfidence(metric, relatedObjects);
        String status = metric == null ? "no_data" : normalizeStatus(metric.status(), metric.thresholdPassed());
        return EvidenceTraceResponse.SelectedMetricDto.builder()
                .metricCode(metric == null ? null : metric.metricCode())
                .metricName(metricDisplayName(metric == null ? null : metric.metricCode(), metric == null ? null : metric.metricName()))
                .description(metric == null ? null : metric.description())
                .groupCode(metric == null ? null : metric.groupCode())
                .groupName(metric == null ? null : metric.groupName())
                .rawValue(metric == null ? null : metric.rawValue())
                .normalizedScore(metric == null ? null : metric.normalizedScore())
                .scorePercent(firstNonNull(metric == null ? null : metric.normalizedScorePercent(), percent(metric == null ? null : metric.normalizedScore()), formula.resultPercent()))
                .weightPercent(metric == null ? null : metric.weightPercent())
                .contribution(metric == null ? null : metric.contribution())
                .confidence(confidence)
                .status(status)
                .statusLabel(metricStatusLabel(status))
                .formula(metric == null ? null : firstNonBlank(metric.provenanceSummary(), "Покрытые связи / обязательные связи"))
                .formulaBreakdown(EvidenceTraceResponse.FormulaBreakdownDto.builder()
                        .expression("Покрытые связи / обязательные связи × 100")
                        .numerator(formula.numerator())
                        .denominator(formula.denominator())
                        .resultPercent(formula.resultPercent())
                        .explanation(formula.explanation())
                        .source(formula.source())
                        .sourceLabel(evidenceSourceLabel(formula.source()))
                        .build())
                .calculationSources(calculationSources(metric, formula, relatedObjects))
                .relationCoverage(relationCoverage)
                .problemLinks(problemLinks)
                .supportedCount(supportedCount)
                .requiredCount(formula.denominator() == null ? relatedObjects.size() : formula.denominator().intValue())
                .missingCount(missingCount)
                .ambiguousCount(ambiguousCount)
                .supportedEvidence(supported)
                .missingLinks(missing)
                .ambiguities(ambiguous)
                .build();
    }

    private List<EvidenceTraceResponse.RelationCoverageDto> buildRelationCoverage(
            List<EvidenceTraceResponse.RelatedObjectDto> relatedObjects
    ) {
        Map<String, List<EvidenceTraceResponse.RelatedObjectDto>> grouped = safeList(relatedObjects).stream()
                .collect(Collectors.groupingBy(
                        item -> firstNonBlank(item.relationType(), "supports"),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        return grouped.entrySet().stream()
                .map(entry -> {
                    List<EvidenceTraceResponse.RelatedObjectDto> items = entry.getValue();
                    int total = items.size();
                    int supports = (int) items.stream().filter(item -> "supports".equals(normalizeRelationStatus(item.relationStatus()))).count();
                    int partial = (int) items.stream()
                            .filter(item -> {
                                String status = normalizeRelationStatus(item.relationStatus());
                                return "partial".equals(status) || "ambiguous".equals(status) || "unverified".equals(status);
                            })
                            .count();
                    int missing = (int) items.stream().filter(item -> "missing".equals(normalizeRelationStatus(item.relationStatus()))).count();
                    BigDecimal average = averageCoverage(items);
                    return EvidenceTraceResponse.RelationCoverageDto.builder()
                            .relationType(entry.getKey())
                            .label(relationTypeLabel(entry.getKey()))
                            .total(total)
                            .supports(supports)
                            .partial(partial)
                            .missing(missing)
                            .coveragePercent(average)
                            .status(relationCoverageStatus(average))
                            .build();
                })
                .sorted(Comparator.comparing(EvidenceTraceResponse.RelationCoverageDto::coveragePercent, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private List<EvidenceTraceResponse.ProblemLinkDto> buildProblemLinks(
            List<EvidenceTraceResponse.RelatedObjectDto> relatedObjects
    ) {
        return safeList(relatedObjects).stream()
                .filter(item -> {
                    String status = normalizeRelationStatus(item.relationStatus());
                    return "missing".equals(status)
                            || "ambiguous".equals(status)
                            || "partial".equals(status)
                            || ("unverified".equals(status) && !item.verified());
                })
                .sorted(Comparator
                        .comparing((EvidenceTraceResponse.RelatedObjectDto item) -> problemImpactRank(problemImpact(item)))
                        .thenComparing(EvidenceTraceResponse.RelatedObjectDto::coveragePercent, Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(20)
                .map(item -> {
                    Map<String, Object> metadata = item.metadata() == null ? Map.of() : item.metadata();
                    String status = normalizeRelationStatus(item.relationStatus());
                    String impact = problemImpact(item);
                    return EvidenceTraceResponse.ProblemLinkDto.builder()
                            .linkId(item.linkId())
                            .sourceRef(firstNonBlank(textFrom(metadata, "sourceRef", "sourceObjectRef", "fromRef"), item.source(), item.signalCode()))
                            .targetRef(firstNonBlank(textFrom(metadata, "targetRef", "targetObjectRef", "toRef"), item.objectLabel(), item.objectId()))
                            .relationType(firstNonBlank(item.relationType(), "supports"))
                            .relationStatus(status)
                            .impact(impact)
                            .coveragePercent(item.coveragePercent())
                            .reason(firstNonBlank(item.reviewerReason(), item.reviewerNote(), item.objectSubtitle(), statusLabel(status)))
                            .missingReason(missingReason(item))
                            .suggestedAction(suggestedAction(item, status))
                            .build();
                })
                .toList();
    }

    private BigDecimal metricConfidence(
            RunReviewDetailsResponse.MetricRowDto metric,
            List<EvidenceTraceResponse.RelatedObjectDto> relatedObjects
    ) {
        List<BigDecimal> values = safeList(relatedObjects).stream()
                .map(this::confidenceScore)
                .filter(Objects::nonNull)
                .toList();
        if (values.isEmpty()) {
            return normalizeConfidence(metric == null ? null : firstNonNull(metric.normalizedScore(), metric.normalizedScorePercent(), metric.rawValue()));
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return clampRatio(sum.divide(BigDecimal.valueOf(values.size()), 4, RoundingMode.HALF_UP));
    }

    private String relationCoverageStatus(BigDecimal coveragePercent) {
        BigDecimal coverage = firstNonNull(coveragePercent, BigDecimal.ZERO);
        if (coverage.compareTo(BigDecimal.valueOf(90)) >= 0) {
            return "pass";
        }
        if (coverage.compareTo(BigDecimal.valueOf(70)) >= 0) {
            return "warn";
        }
        return "fail";
    }

    private String problemImpact(String relationStatus, BigDecimal coveragePercent, boolean required) {
        String status = normalizeRelationStatus(relationStatus);
        BigDecimal coverage = firstNonNull(coveragePercent, defaultCoverage(status), BigDecimal.ZERO);
        if (required && ("missing".equals(status) || coverage.compareTo(BigDecimal.valueOf(25)) <= 0)) {
            return "high";
        }
        if ("ambiguous".equals(status) || "partial".equals(status) || coverage.compareTo(BigDecimal.valueOf(70)) < 0) {
            return "medium";
        }
        return "low";
    }

    private String problemImpact(EvidenceTraceResponse.RelatedObjectDto item) {
        if (item == null) {
            return "low";
        }
        Map<String, Object> metadata = item.metadata() == null ? Map.of() : item.metadata();
        String explicitImpact = normalizeImpact(textFrom(metadata, "impact", "riskImpact", "severity", "priority"));
        if (hasText(explicitImpact)) {
            return explicitImpact;
        }
        return problemImpact(item.relationStatus(), item.coveragePercent(), item.required());
    }

    private String normalizeImpact(String value) {
        String normalized = normalize(value);
        if (normalized.contains("critical") || normalized.contains("high") || normalized.contains("blocker")) {
            return "high";
        }
        if (normalized.contains("medium") || normalized.contains("warn") || normalized.contains("major")) {
            return "medium";
        }
        if (normalized.contains("low") || normalized.contains("minor") || normalized.contains("info")) {
            return "low";
        }
        return null;
    }

    private int problemImpactRank(String impact) {
        return switch (normalize(impact)) {
            case "high" -> 0;
            case "medium" -> 1;
            default -> 2;
        };
    }

    private String suggestedAction(EvidenceTraceResponse.RelatedObjectDto item, String relationStatus) {
        Map<String, Object> metadata = item == null || item.metadata() == null ? Map.of() : item.metadata();
        return firstNonBlank(
                textFrom(metadata, "suggestedAction", "suggested_action", "recommendation", "actionHint"),
                suggestedAction(relationStatus)
        );
    }

    private String suggestedAction(String relationStatus) {
        return switch (normalizeRelationStatus(relationStatus)) {
            case "missing" -> "Связать источник с объектом или отметить связь как нерелевантную.";
            case "ambiguous" -> "Уточнить раздел источника и оставить комментарий ревьюера.";
            case "partial" -> "Добавить недостающий тест-кейс, источник или вызов инструмента.";
            case "unverified" -> "Провести ручное ревью связи.";
            default -> "Проверить связь и обновить статус.";
        };
    }

    private FormulaData formulaData(
            RunReviewDetailsResponse.MetricRowDto metric,
            List<EvidenceTraceResponse.RelatedObjectDto> relatedObjects
    ) {
        int required = (int) relatedObjects.stream()
                .filter(EvidenceTraceResponse.RelatedObjectDto::required)
                .filter(item -> !"irrelevant".equals(item.relationStatus()))
                .count();
        BigDecimal numerator = relatedObjects.stream()
                .filter(EvidenceTraceResponse.RelatedObjectDto::required)
                .filter(item -> !"irrelevant".equals(item.relationStatus()))
                .map(this::relationWeight)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (required == 0 && metric != null && metric.evidenceCount() > 0) {
            required = metric.evidenceCount();
            numerator = BigDecimal.valueOf(metric.evidenceCount());
        }
        BigDecimal denominator = BigDecimal.valueOf(Math.max(required, 0));
        BigDecimal result = denominator.compareTo(BigDecimal.ZERO) == 0
                ? percent(metric == null ? null : firstNonNull(metric.normalizedScorePercent(), metric.normalizedScore(), metric.rawValue()))
                : numerator.multiply(ONE_HUNDRED).divide(denominator, 2, RoundingMode.HALF_UP);
        String source = denominator.compareTo(BigDecimal.ZERO) == 0
                ? "metric_result"
                : "related_evidence_links";
        String explanation = denominator.compareTo(BigDecimal.ZERO) == 0
                ? "Нет требуемых связей для расчета метрики."
                : "Метрика показывает долю покрытых доказательствами обязательных связей.";
        return new FormulaData(numerator, denominator, result, explanation, source);
    }

    private BigDecimal relationWeight(EvidenceTraceResponse.RelatedObjectDto item) {
        String status = normalizeRelationStatus(item == null ? null : item.relationStatus());
        return switch (status) {
            case "supports" -> configuredWeight(supportsWeight, BigDecimal.ONE);
            case "partial" -> configuredWeight(partialWeight, BigDecimal.valueOf(0.50));
            case "ambiguous" -> configuredWeight(ambiguousWeight, BigDecimal.valueOf(0.25));
            case "unverified" -> configuredWeight(unverifiedWeight, BigDecimal.valueOf(0.25));
            default -> BigDecimal.ZERO;
        };
    }

    private BigDecimal configuredWeight(String rawValue, BigDecimal fallback) {
        if (!hasText(rawValue)) {
            return fallback;
        }
        try {
            BigDecimal value = new BigDecimal(rawValue.trim());
            if (value.compareTo(BigDecimal.ZERO) < 0) {
                return BigDecimal.ZERO;
            }
            if (value.compareTo(BigDecimal.ONE) > 0) {
                return BigDecimal.ONE;
            }
            return value;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private EvidenceTraceResponse.InspectorPanelDto buildInspector(EvidenceTraceResponse.SelectedMetricDto metric) {
        List<EvidenceTraceResponse.ActionDto> actions = List.of(
                action("verified", "Проверено", "success", true),
                action("ambiguous", "Нечетко", "warning", true),
                action("missing", "Нет доказательства", "danger", true),
                action("irrelevant", "Исключить", "neutral", true),
                action("comment", "Комментарий", "neutral", true)
        );
        return EvidenceTraceResponse.InspectorPanelDto.builder()
                .selectedTab("overview")
                .evidence(metric == null ? List.of() : metric.supportedEvidence())
                .missing(metric == null ? List.of() : metric.missingLinks())
                .ambiguous(metric == null ? List.of() : metric.ambiguities())
                .actions(actions)
                .build();
    }

    private List<EvidenceTraceResponse.CalculationSourceDto> calculationSources(
            RunReviewDetailsResponse.MetricRowDto metric,
            FormulaData formula,
            List<EvidenceTraceResponse.RelatedObjectDto> relatedObjects
    ) {
        List<EvidenceTraceResponse.CalculationSourceDto> sources = new ArrayList<>();
        sources.add(calculationSource(
                "score",
                "Балл метрики",
                metric == null ? "no_metric_result" : firstNonBlank(metric.provenanceSummary()) == null ? "metric_result" : "metric_result_provenance",
                metric == null ? "Нет результата метрики" : formatDecimal(firstNonNull(metric.normalizedScorePercent(), percent(metric.normalizedScore()), metric.rawValue())),
                metric == null ? "low" : "high"
        ));
        sources.add(calculationSource(
                "formula",
                "Формула",
                formula.source(),
                formatDecimal(formula.numerator()) + " / " + formatDecimal(formula.denominator()),
                "related_evidence_links".equals(formula.source()) ? "high" : "medium"
        ));
        long stored = relatedObjects.stream().filter(item -> item.linkId() != null).count();
        sources.add(calculationSource(
                "links",
                "Связи доказательств",
                "stored_links",
                stored + " сохранено",
                stored > 0 ? "high" : "medium"
        ));
        sources.add(calculationSource(
                "traceability_weights",
                "Веса трассируемости",
                "configuration",
                "supports=" + configuredWeight(supportsWeight, BigDecimal.ONE)
                        + ", partial=" + configuredWeight(partialWeight, BigDecimal.valueOf(0.50))
                        + ", ambiguous=" + configuredWeight(ambiguousWeight, BigDecimal.valueOf(0.25))
                        + ", unverified=" + configuredWeight(unverifiedWeight, BigDecimal.valueOf(0.25)),
                "high"
        ));
        return sources;
    }

    private EvidenceTraceResponse.CalculationSourceDto calculationSource(
            String code,
            String label,
            String source,
            String value,
            String confidence
    ) {
        return EvidenceTraceResponse.CalculationSourceDto.builder()
                .code(code)
                .label(label)
                .source(source)
                .sourceLabel(evidenceSourceLabel(source))
                .value(value)
                .confidence(confidence)
                .build();
    }

    private EvidenceTraceResponse.ActionDto action(String code, String label, String tone, boolean enabled) {
        return EvidenceTraceResponse.ActionDto.builder()
                .code(code)
                .label(label)
                .tone(tone)
                .enabled(enabled)
                .build();
    }

    private BigDecimal reviewCoveragePercent(List<EvidenceTraceResponse.RelatedObjectDto> objects) {
        if (objects == null || objects.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        long reviewed = objects.stream()
                .filter(item -> item.verified() || hasText(item.reviewerId()) || hasText(item.reviewerNote()))
                .count();
        return BigDecimal.valueOf(reviewed)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(objects.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal averageCoverage(List<EvidenceTraceResponse.RelatedObjectDto> objects) {
        List<BigDecimal> values = safeList(objects).stream()
                .map(EvidenceTraceResponse.RelatedObjectDto::coveragePercent)
                .filter(Objects::nonNull)
                .toList();
        if (values.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private EvidenceTraceResponse.AuditStatusDto buildAuditStatus(
            RunReviewDetailsResponse review,
            List<EvidenceTraceResponse.RelatedObjectDto> objects
    ) {
        RunReviewDetailsResponse.ReviewerNotesDto notes = review.reviewerNotes();
        boolean reviewerAvailable = notes != null && (hasText(notes.decision()) || hasText(notes.reviewerId()) || hasText(notes.comment()));
        Optional<EvidenceTraceResponse.RelatedObjectDto> latestLinkReview = objects.stream()
                .filter(item -> hasText(item.reviewerId()) || hasText(item.reviewerNote()) || item.verified())
                .max(Comparator.comparing(EvidenceTraceResponse.RelatedObjectDto::lastUpdated, Comparator.nullsLast(Comparator.naturalOrder())));
        String status = reviewerAvailable || latestLinkReview.isPresent() ? "verified" : "needs_review";
        return EvidenceTraceResponse.AuditStatusDto.builder()
                .status(status)
                .label("verified".equals(status) ? "Проверено" : "Требует проверки")
                .lastReviewedAt(firstNonNull(notes == null ? null : notes.reviewedAt(), latestLinkReview.map(EvidenceTraceResponse.RelatedObjectDto::lastUpdated).orElse(null)))
                .reviewerId(firstNonBlank(notes == null ? null : notes.reviewerId(), latestLinkReview.map(EvidenceTraceResponse.RelatedObjectDto::reviewerId).orElse(null)))
                .reviewerName(firstNonBlank(notes == null ? null : notes.reviewerId(), latestLinkReview.map(EvidenceTraceResponse.RelatedObjectDto::reviewerId).orElse(null)))
                .comment(firstNonBlank(notes == null ? null : notes.comment(), latestLinkReview.map(EvidenceTraceResponse.RelatedObjectDto::reviewerNote).orElse(null)))
                .reviewCoveragePercent(reviewCoveragePercent(objects))
                .reviewerInputAvailable(reviewerAvailable || latestLinkReview.isPresent())
                .build();
    }

    private Mono<AgentOpsEvidenceLink> applyReviewToLink(AgentOpsEvidenceLink link, EvidenceLinkReviewRequest request) {
        return actorResolver.resolve(firstNonBlank(request.reviewerId(), link.getReviewerId(), null))
                .flatMap(actor -> {
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    Map<String, Object> previous = auditSnapshot(link);
                    if (hasText(request.relationStatus())) {
                        link.setRelationStatus(normalizeRelationStatus(request.relationStatus()));
                    }
                    if (request.verified() != null) {
                        link.setVerified(request.verified());
                    }
                    if (request.coveragePercent() != null) {
                        link.setCoveragePercent(clampPercent(request.coveragePercent()));
                    }
                    if (request.reviewerNote() != null) {
                        link.setReviewerNote(request.reviewerNote());
                    }
                    link.setReviewerId(actor);
                    link.setUpdatedAt(now);
                    Map<String, Object> metadata = new LinkedHashMap<>(safeMap(link.getMetadata()));
                    if (request.metadata() != null) {
                        metadata.putAll(request.metadata());
                    }
                    if (hasText(request.reviewerReason())) {
                        metadata.put("reviewerReason", request.reviewerReason().trim());
                    }
                    if (hasText(request.owner())) {
                        metadata.put("owner", request.owner().trim());
                    }
                    metadata.put("reviewedAt", now.toString());
                    metadata.put("reviewedBy", actor);
                    link.setMetadata(jsonService.toJson(metadata));
                    return evidenceLinkRepository.save(link)
                            .flatMap(saved -> auditService.record(
                                            null,
                                            "evidence_link",
                                            saved.getId(),
                                            "evidence_link_reviewed",
                                            actor,
                                            auditDetails(saved, previous)
                                    )
                                    .thenReturn(saved));
                });
    }

    private Map<String, Object> auditSnapshot(AgentOpsEvidenceLink link) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("relationStatus", defaultString(link.getRelationStatus(), ""));
        snapshot.put("verified", link.isVerified());
        snapshot.put("coveragePercent", link.getCoveragePercent());
        snapshot.put("reviewerId", defaultString(link.getReviewerId(), ""));
        snapshot.put("reviewerNote", defaultString(link.getReviewerNote(), ""));
        Map<String, Object> metadata = safeMap(link.getMetadata());
        snapshot.put("reviewerReason", defaultString(textFrom(metadata, "reviewerReason", "reason"), ""));
        snapshot.put("owner", defaultString(textFrom(metadata, "owner", "assignee"), ""));
        return snapshot;
    }

    private Map<String, Object> auditDetails(AgentOpsEvidenceLink saved, Map<String, Object> previous) {
        Map<String, Object> metadata = safeMap(saved.getMetadata());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("runId", saved.getRunId());
        details.put("metricCode", defaultString(saved.getMetricCode(), ""));
        details.put("objectRef", defaultString(saved.getObjectRef(), ""));
        details.put("previousStatus", previous == null ? null : previous.get("relationStatus"));
        details.put("relationStatus", defaultString(saved.getRelationStatus(), ""));
        details.put("previousVerified", previous == null ? null : previous.get("verified"));
        details.put("verified", saved.isVerified());
        details.put("previousReviewerNote", previous == null ? null : previous.get("reviewerNote"));
        details.put("reviewerNote", defaultString(saved.getReviewerNote(), ""));
        details.put("previousReviewerReason", previous == null ? null : previous.get("reviewerReason"));
        details.put("reviewerReason", defaultString(textFrom(metadata, "reviewerReason", "reason"), ""));
        details.put("owner", defaultString(textFrom(metadata, "owner", "assignee"), ""));
        return details;
    }

    private EvidenceTraceResponse.QualityMetricsDto buildQualityMetrics(List<EvidenceTraceResponse.RelatedObjectDto> allObjects) {
        int total = allObjects.size();
        int stored = (int) allObjects.stream().filter(item -> item.linkId() != null).count();
        int issues = countStatus(allObjects, "missing") + countStatus(allObjects, "ambiguous");
        int unresolved = (int) allObjects.stream()
                .filter(item -> "missing".equals(item.relationStatus()) || "ambiguous".equals(item.relationStatus()) || "unverified".equals(item.relationStatus()))
                .filter(item -> !item.verified())
                .count();
        int verified = (int) allObjects.stream().filter(EvidenceTraceResponse.RelatedObjectDto::verified).count();
        BigDecimal averageCoverage = averageCoverage(allObjects);
        return EvidenceTraceResponse.QualityMetricsDto.builder()
                .totalLinks(total)
                .storedLinkCount(stored)
                .computedLinkCount(0)
                .issueCount(issues)
                .unresolvedIssueCount(unresolved)
                .verifiedCount(verified)
                .reviewCoveragePercent(reviewCoveragePercent(allObjects))
                .averageCoveragePercent(averageCoverage)
                .missingRatePercent(total == 0 ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : BigDecimal.valueOf(countStatus(allObjects, "missing")).multiply(ONE_HUNDRED).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP))
                .lastReviewedAt(allObjects.stream()
                        .filter(item -> item.verified() || hasText(item.reviewerId()) || hasText(item.reviewerNote()))
                        .map(EvidenceTraceResponse.RelatedObjectDto::lastUpdated)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null))
                .build();
    }

    private EvidenceTraceResponse.DataHealthDto buildDataHealth(
            List<EvidenceTraceResponse.RelatedObjectDto> allObjects,
            List<AgentOpsEvidenceLink> persistedLinks,
            EvidenceTraceResponse.ObjectGraphDto objectGraph
    ) {
        int storedLinks = safeList(persistedLinks).size();
        int relatedObjectLinks = (int) safeList(allObjects).stream().filter(item -> item.linkId() != null).count();
        int orphanLinks = Math.max(0, storedLinks - relatedObjectLinks);
        int withoutMetric = (int) safeList(persistedLinks).stream().filter(link -> !hasText(link.getMetricCode())).count();
        int withoutObjectRef = (int) safeList(persistedLinks).stream().filter(link -> !hasText(link.getObjectRef())).count();
        int withoutSource = (int) safeList(persistedLinks).stream()
                .filter(link -> !hasText(textFrom(safeMap(link.getMetadata()), "sourceRef", "sourceObjectRef", "fromRef", "parentRef")))
                .count();
        int withoutTarget = (int) safeList(persistedLinks).stream()
                .filter(link -> !hasText(textFrom(safeMap(link.getMetadata()), "targetRef", "targetObjectRef", "toRef")))
                .filter(link -> !hasText(link.getObjectRef()))
                .count();
        OffsetDateTime staleThreshold = OffsetDateTime.now(ZoneOffset.UTC).minusDays(30);
        int staleLinks = (int) safeList(persistedLinks).stream()
                .filter(link -> link.getUpdatedAt() != null && link.getUpdatedAt().isBefore(staleThreshold))
                .count();
        int graphNodes = objectGraph == null ? 0 : safeList(objectGraph.nodes()).size();
        int graphEdges = objectGraph == null ? 0 : safeList(objectGraph.edges()).size();

        List<EvidenceTraceResponse.DataHealthIssueDto> issues = new ArrayList<>();
        addHealthIssue(issues, "orphan_links", "Сохраненные связи не попали в текущую выборку", "warning", orphanLinks, "Проверьте фильтры метрики и objectRef у связей.");
        addHealthIssue(issues, "links_without_metric", "Связи без metricCode", "warning", withoutMetric, "Заполните metricCode, чтобы связь участвовала в расчете выбранной метрики.");
        addHealthIssue(issues, "links_without_object_ref", "Связи без objectRef", "critical", withoutObjectRef, "Заполните objectRef или пересоздайте связь из источника выполнения.");
        addHealthIssue(issues, "links_without_source", "Связи без исходного объекта", "info", withoutSource, "Добавьте sourceRef/sourceType в metadata для точного пути доказательства.");
        addHealthIssue(issues, "links_without_target", "Связи без целевого объекта", "critical", withoutTarget, "Добавьте targetRef или objectRef.");
        addHealthIssue(issues, "stale_links", "Связи не обновлялись более 30 дней", "info", staleLinks, "Проверьте актуальность источников и ревью.");

        String status = issues.stream().anyMatch(issue -> "critical".equals(issue.severity())) ? "critical"
                : issues.stream().anyMatch(issue -> "warning".equals(issue.severity())) ? "warning"
                : "healthy";
        String label = switch (status) {
            case "critical" -> "Есть критичные проблемы данных";
            case "warning" -> "Есть предупреждения по данным";
            default -> "Данные трассировки выглядят согласованно";
        };
        return EvidenceTraceResponse.DataHealthDto.builder()
                .status(status)
                .label(label)
                .totalLinks(safeList(allObjects).size())
                .storedLinks(storedLinks)
                .graphNodeCount(graphNodes)
                .graphEdgeCount(graphEdges)
                .orphanLinkCount(orphanLinks)
                .linksWithoutMetricCount(withoutMetric)
                .linksWithoutObjectRefCount(withoutObjectRef)
                .linksWithoutSourceRefCount(withoutSource)
                .linksWithoutTargetRefCount(withoutTarget)
                .staleLinkCount(staleLinks)
                .issues(issues)
                .build();
    }

    private void addHealthIssue(
            List<EvidenceTraceResponse.DataHealthIssueDto> issues,
            String code,
            String label,
            String severity,
            int count,
            String suggestedAction
    ) {
        if (count <= 0) {
            return;
        }
        issues.add(EvidenceTraceResponse.DataHealthIssueDto.builder()
                .code(code)
                .label(label)
                .severity(severity)
                .count(count)
                .suggestedAction(suggestedAction)
                .build());
    }

    private List<EvidenceTraceResponse.ReviewHistoryDto> mapReviewHistory(List<AgentOpsAuditEventResponse> events) {
        return safeList(events).stream()
                .map(event -> {
                    Map<String, Object> details = event.details() == null ? Map.of() : event.details();
                    return EvidenceTraceResponse.ReviewHistoryDto.builder()
                            .eventId(event.id())
                            .linkId(event.entityId())
                            .objectRef(textFrom(details, "objectRef"))
                            .metricCode(textFrom(details, "metricCode"))
                            .previousStatus(textFrom(details, "previousStatus"))
                            .newStatus(textFrom(details, "relationStatus"))
                            .previousReviewerNote(textFrom(details, "previousReviewerNote"))
                            .newReviewerNote(textFrom(details, "reviewerNote"))
                            .actor(event.actor())
                            .reason(textFrom(details, "reviewerReason", "reason"))
                            .createdAt(event.createdAt())
                            .build();
                })
                .toList();
    }

    private List<EvidenceTraceResponse.DeepLinkDto> buildDeepLinks(UUID runId, String selectedMetricCode, String selectedEvidenceId) {
        if (runId == null) {
            return List.of();
        }
        String base = "?runId=" + runId;
        String metric = hasText(selectedMetricCode) ? "&selectedMetricCode=" + selectedMetricCode : "";
        String evidence = hasText(selectedEvidenceId) ? "&selectedEvidenceId=" + selectedEvidenceId : "";
        return List.of(
                deepLink("evaluation_panel", "Панель оценки", "/agentops/evaluation-panel" + base + metric, "Итоговая оценка и вклад метрик"),
                deepLink("run_inspector", "Инспектор запуска", "/agentops/run-inspector" + base + metric, "Сигналы, трейсы и артефакты запуска"),
                deepLink("run_lineage", "Происхождение", "/agentops/run-lineage" + base + metric, "События происхождения результата"),
                deepLink("review", "Ревью запуска", "/agentops/runs/" + runId + "/review", "Ручное решение ревьюера"),
                deepLink("current_evidence", "Текущая связь", "/agentops/evidence-trace" + base + metric + evidence, "Сохраненная ссылка на выбранную метрику и объект")
        );
    }

    private EvidenceTraceResponse.DeepLinkDto deepLink(String code, String label, String path, String description) {
        return EvidenceTraceResponse.DeepLinkDto.builder()
                .code(code)
                .label(label)
                .path(path)
                .description(description)
                .build();
    }

    private UUID runIdFromReview(
            RunReviewDetailsResponse review,
            RunLineageResponse lineage,
            Optional<AgentOpsEvaluationRun> evaluationRun
    ) {
        return firstNonNull(
                review.header() == null ? null : review.header().runId(),
                lineage.runHeader() == null ? null : lineage.runHeader().runId(),
                evaluationRun == null || evaluationRun.isEmpty() ? null : evaluationRun.get().getId()
        );
    }

    private EvidenceTraceResponse.PageMetaDto buildPageMeta(
            String selectedMetricCode,
            String selectedEvidenceId,
            String relationStatus,
            String objectType,
            String query,
            int offset,
            int limit,
            int returned,
            int total,
            List<EvidenceTraceResponse.RelatedObjectDto> allObjects,
            RunReviewDetailsResponse review,
            RunInspectorResponse inspector,
            List<AgentOpsEvidenceLink> persistedLinks
    ) {
        EvidenceTraceResponse.QualityMetricsDto quality = buildQualityMetrics(allObjects);
        return EvidenceTraceResponse.PageMetaDto.builder()
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .selectedMetricCode(selectedMetricCode)
                .selectedEvidenceId(selectedEvidenceId)
                .relationStatus(relationStatus)
                .objectType(objectType)
                .query(query)
                .offset(offset)
                .limit(limit)
                .returned(returned)
                .total(total)
                .supportedCount(countStatus(allObjects, "supports"))
                .partialCount(countStatus(allObjects, "partial"))
                .missingCount(countStatus(allObjects, "missing"))
                .ambiguousCount(countStatus(allObjects, "ambiguous"))
                .unverifiedCount(countStatus(allObjects, "unverified"))
                .artifactCount(safeList(review.evidence()).size())
                .metricCount(safeList(review.metrics()).size())
                .traceEventCount(inspector == null ? safeList(review.trace()).size() : safeList(inspector.traceEvents()).size())
                .storedLinkCount(safeList(persistedLinks).size())
                .computedLinkCount(quality.computedLinkCount())
                .issueCount(quality.issueCount())
                .unresolvedIssueCount(quality.unresolvedIssueCount())
                .reviewCoveragePercent(quality.reviewCoveragePercent())
                .averageCoveragePercent(quality.averageCoveragePercent())
                .serverFiltered(true)
                .build();
    }

    private List<EvidenceTraceResponse.RelatedObjectDto> applyFilters(
            List<EvidenceTraceResponse.RelatedObjectDto> objects,
            String selectedMetricCode,
            String selectedEvidenceId,
            String relationStatus,
            String objectType,
            String query
    ) {
        String normalizedStatus = normalize(relationStatus);
        String normalizedType = normalize(objectType);
        String normalizedQuery = normalize(query);
        return objects.stream()
                .filter(item -> !hasText(selectedMetricCode) || !hasText(item.metricCode()) || equalsNormalized(item.metricCode(), selectedMetricCode))
                .filter(item -> !hasText(selectedEvidenceId) || equalsNormalized(item.objectId(), selectedEvidenceId) || (item.linkId() != null && equalsNormalized(item.linkId().toString(), selectedEvidenceId)))
                .filter(item -> "all".equals(normalizedStatus) || !hasText(normalizedStatus) || equalsNormalized(item.relationStatus(), normalizedStatus))
                .filter(item -> "all".equals(normalizedType) || !hasText(normalizedType) || equalsNormalized(item.objectType(), normalizedType))
                .filter(item -> !hasText(normalizedQuery) || matchesQuery(item, normalizedQuery))
                .toList();
    }

    private boolean matchesQuery(EvidenceTraceResponse.RelatedObjectDto item, String normalizedQuery) {
        return containsNormalized(item.objectId(), normalizedQuery)
                || containsNormalized(item.objectLabel(), normalizedQuery)
                || containsNormalized(item.objectSubtitle(), normalizedQuery)
                || containsNormalized(item.metricCode(), normalizedQuery)
                || containsNormalized(item.metricName(), normalizedQuery)
                || containsNormalized(item.reviewerNote(), normalizedQuery)
                || containsNormalized(item.source(), normalizedQuery);
    }

    private List<EvidenceTraceResponse.RelatedObjectDto> filterByMetric(
            List<EvidenceTraceResponse.RelatedObjectDto> objects,
            String selectedMetricCode
    ) {
        if (!hasText(selectedMetricCode)) {
            return objects;
        }
        return objects.stream()
                .filter(item -> !hasText(item.metricCode()) || equalsNormalized(item.metricCode(), selectedMetricCode))
                .toList();
    }

    private EvidenceTraceResponse.EvidenceSummaryDto summary(EvidenceTraceResponse.RelatedObjectDto item) {
        return EvidenceTraceResponse.EvidenceSummaryDto.builder()
                .linkId(item.linkId())
                .objectId(item.objectId())
                .label(item.objectLabel())
                .subtitle(item.objectSubtitle())
                .objectType(item.objectType())
                .relationStatus(item.relationStatus())
                .relationLabel(item.relationLabel())
                .coveragePercent(item.coveragePercent())
                .verified(item.verified())
                .metricCode(item.metricCode())
                .missingReason(missingReason(item))
                .lastUpdated(item.lastUpdated())
                .build();
    }

    private String missingReason(EvidenceTraceResponse.RelatedObjectDto item) {
        if (item == null) {
            return null;
        }
        String status = normalizeRelationStatus(item.relationStatus());
        if (!"missing".equals(status) && !"ambiguous".equals(status) && !"partial".equals(status) && !"unverified".equals(status)) {
            return null;
        }
        return firstNonBlank(
                item.missingReason(),
                item.reviewerReason(),
                item.reviewerNote(),
                item.objectSubtitle(),
                statusLabel(status)
        );
    }

    private String missingReason(String relationStatus, Map<String, Object> metadata, String reviewerNote) {
        String status = normalizeRelationStatus(relationStatus);
        if (!"missing".equals(status) && !"ambiguous".equals(status) && !"partial".equals(status) && !"unverified".equals(status)) {
            return null;
        }
        return firstNonBlank(
                textFrom(metadata, "missingReason", "gapReason", "absenceReason", "weakReason", "reviewerReason", "reason"),
                reviewerNote,
                statusLabel(status)
        );
    }

    private BigDecimal defaultCoverage(String status) {
        return switch (normalizeRelationStatus(status)) {
            case "supports" -> ONE_HUNDRED.setScale(2, RoundingMode.HALF_UP);
            case "partial" -> BigDecimal.valueOf(60).setScale(2, RoundingMode.HALF_UP);
            case "ambiguous" -> BigDecimal.valueOf(40).setScale(2, RoundingMode.HALF_UP);
            case "missing" -> BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            default -> null;
        };
    }

    private String normalizeRelationStatus(String status) {
        String normalized = normalize(status);
        if (normalized.contains("support") || normalized.contains("pass") || normalized.contains("verified")) {
            return "supports";
        }
        if (normalized.contains("partial")) {
            return "partial";
        }
        if (normalized.contains("missing") || normalized.contains("absent") || normalized.contains("no_evidence")) {
            return "missing";
        }
        if (normalized.contains("ambiguous") || normalized.contains("unclear")) {
            return "ambiguous";
        }
        if (normalized.contains("irrelevant") || normalized.contains("ignored") || normalized.contains("exclude")) {
            return "irrelevant";
        }
        if (normalized.contains("unverified") || normalized.isBlank()) {
            return "unverified";
        }
        return normalized;
    }

    private String normalizeStatus(String status, Boolean thresholdPassed) {
        String normalized = normalize(status);
        if (Boolean.TRUE.equals(thresholdPassed)) {
            return "pass";
        }
        if (Boolean.FALSE.equals(thresholdPassed)) {
            return "warn";
        }
        if (normalized.contains("fail") || normalized.contains("block")) {
            return "fail";
        }
        if (normalized.contains("warn") || normalized.contains("no_data")) {
            return normalized.contains("no_data") ? "no_data" : "warn";
        }
        if (normalized.contains("pass") || normalized.contains("success")) {
            return "pass";
        }
        return hasText(normalized) ? normalized : "no_data";
    }

    private String statusLabel(String status) {
        return switch (normalizeRelationStatus(status)) {
            case "supports" -> "Поддерживает";
            case "partial" -> "Частично";
            case "missing" -> "Нет доказательства";
            case "ambiguous" -> "Нечетко";
            case "irrelevant" -> "Исключено";
            case "unverified" -> "Не проверено";
            default -> {
                String normalized = normalize(status);
                if ("pass".equals(normalized)) {
                    yield "Хорошо";
                }
                if ("warn".equals(normalized)) {
                    yield "Требует внимания";
                }
                if ("fail".equals(normalized)) {
                    yield "Высокий риск";
                }
                yield hasText(status) ? status : "Нет данных";
            }
        };
    }

    private String metricStatusLabel(String status) {
        return switch (normalizeStatus(status, null)) {
            case "pass" -> "Хорошо";
            case "warn" -> "Требует внимания";
            case "fail" -> "Высокий риск";
            case "no_data" -> "Нет данных";
            default -> statusLabel(status);
        };
    }

    private String metricDisplayName(String metricCode, String fallback) {
        String normalized = normalize(metricCode);
        if ("traceability_completeness".equals(normalized)) {
            return "Полнота трассируемости";
        }
        if ("requirement_coverage".equals(normalized)) {
            return "Покрытие требований";
        }
        if ("test_case_quality".equals(normalized)) {
            return "Качество тест-кейсов";
        }
        if ("citation_coverage".equals(normalized)) {
            return "Покрытие цитат";
        }
        if ("policy_compliance".equals(normalized)) {
            return "Соответствие политикам";
        }
        return firstNonBlank(fallback, metricCode);
    }

    private int statusRank(String status) {
        return switch (normalizeRelationStatus(status)) {
            case "missing" -> 0;
            case "ambiguous" -> 1;
            case "partial" -> 2;
            case "unverified" -> 3;
            case "supports" -> 4;
            default -> 5;
        };
    }

    private String normalizeObjectType(String objectType) {
        String normalized = normalize(objectType);
        if (normalized.contains("run")) {
            return "run";
        }
        if (normalized.contains("pdf") || normalized.contains("document") || normalized.contains("doc")) {
            return "document";
        }
        if (normalized.contains("citation")) {
            return "citation";
        }
        if (normalized.contains("requirement") || normalized.startsWith("req")) {
            return "requirement";
        }
        if (normalized.contains("test_case") || normalized.contains("testcase") || normalized.contains("test case") || normalized.startsWith("tc")) {
            return "test_case";
        }
        if (normalized.contains("assert")) {
            return "scenario_assertion";
        }
        if (normalized.contains("tool") || normalized.contains("trace")) {
            return "tool_trace";
        }
        if (normalized.contains("security")) {
            return "security_event";
        }
        if (normalized.contains("review")) {
            return "review_comment";
        }
        if (normalized.contains("approval")) {
            return "approval_action";
        }
        return hasText(normalized) ? normalized : "document";
    }

    private List<String> examples(String value) {
        return hasText(value) ? List.of(value) : List.of();
    }

    private List<String> examplesFromRows(RunLineageResponse lineage, String type) {
        return safeList(lineage.eventRows()).stream()
                .map("raw".equals(type) ? RunLineageResponse.LineageEventRowDto::rawSignalCode : RunLineageResponse.LineageEventRowDto::derivedSignalCode)
                .filter(this::hasText)
                .distinct()
                .limit(3)
                .toList();
    }

    private int countSecurityEvidence(RunReviewDetailsResponse review) {
        return (int) safeList(review.evidence()).stream()
                .filter(item -> containsAny(item.artifactType(), "security", "guardrail"))
                .count();
    }

    private int countStatus(List<EvidenceTraceResponse.RelatedObjectDto> objects, String status) {
        return (int) objects.stream().filter(item -> equalsNormalized(item.relationStatus(), status)).count();
    }

    private int uniqueCount(List<String> values) {
        return (int) values.stream().filter(this::hasText).map(this::normalize).distinct().count();
    }

    private String displayRunId(UUID runId) {
        return runId == null ? null : "RUN-" + runId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private String displayEvaluationId(UUID scorecardId, UUID runId) {
        UUID sourceId = firstNonNull(scorecardId, runId);
        return sourceId == null ? null : sourceId.toString();
    }

    private BigDecimal scoreRatio(BigDecimal score) {
        if (score == null) {
            return null;
        }
        return score.compareTo(BigDecimal.ONE) > 0
                ? score.divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP)
                : score.setScale(6, RoundingMode.HALF_UP);
    }

    private BigDecimal percent(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.compareTo(BigDecimal.ONE) <= 0 ? value.multiply(ONE_HUNDRED) : value;
        return normalized.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal clampPercent(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (value.compareTo(ONE_HUNDRED) > 0) {
            return ONE_HUNDRED.setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private String formatDecimal(BigDecimal value) {
        return value == null ? "-" : value.stripTrailingZeros().toPlainString();
    }

    private String evidenceSourceLabel(String source) {
        return switch (normalize(source)) {
            case "stored_link", "stored_link_override" -> "Сохраненная связь";
            case "stored_links" -> "Сохраненные связи";
            case "related_evidence_links" -> "Связанные доказательства";
            case "configuration" -> "Конфигурация";
            case "metric_result", "metric_result_provenance" -> "Результат метрики";
            case "no_metric_result" -> "Нет результата метрики";
            default -> hasText(source) ? source : "Не указан";
        };
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Object firstObject(Map<String, Object> values, String... keys) {
        if (values == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && values.containsKey(key) && values.get(key) != null) {
                return values.get(key);
            }
        }
        return null;
    }

    private String textFrom(Map<String, Object> values, String... keys) {
        Object value = firstObject(values, keys);
        return value == null ? null : String.valueOf(value);
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private String firstSignal(List<String> values) {
        return values == null ? null : values.stream().filter(this::hasText).findFirst().orElse(null);
    }

    private String defaultString(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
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
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String capitalize(String value) {
        if (!hasText(value)) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.substring(0, 1).toUpperCase(Locale.ROOT) + trimmed.substring(1);
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean equalsNormalized(String left, String right) {
        return Objects.equals(normalize(left), normalize(right));
    }

    private boolean containsNormalized(String value, String query) {
        return hasText(value) && normalize(value).contains(query);
    }

    private boolean containsAny(String value, String... needles) {
        String normalized = normalize(value);
        for (String needle : needles) {
            if (normalized.contains(normalize(needle))) {
                return true;
            }
        }
        return false;
    }

    private boolean isRisk(String value) {
        String normalized = normalize(value);
        return normalized.contains("fail")
                || normalized.contains("warn")
                || normalized.contains("error")
                || normalized.contains("block")
                || normalized.contains("missing")
                || normalized.contains("no_data");
    }

    private record FormulaData(
            BigDecimal numerator,
            BigDecimal denominator,
            BigDecimal resultPercent,
            String explanation,
            String source
    ) {
    }

    private record SelectedGraphPath(
            List<String> nodeIds,
            List<String> edgeIds
    ) {
    }
}
