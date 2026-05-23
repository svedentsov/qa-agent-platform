package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.CitationAuditRequest;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.CitationFragmentDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ClaimAssessmentDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ClaimRowDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ClaimTableDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.FilterOptionDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.FilterOptionsDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.HeaderDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.KpiDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.LegendItemDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.PageMetaDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.PaginationDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ProblemBucketDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.QualityImpactDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.RelatedDocumentDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ReviewerDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ReviewerHistoryDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ReviewerQuickActionDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ScenarioTabDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ScoreContributionDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.ScoreSummaryDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.SelectedClaimDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.SourceDiagnosticDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.SelectedFiltersDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.TableColumnDto;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse.UnsupportedPartDto;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CitationAuditService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.forLanguageTag("ru"));

    private final AgentOpsScenarioPackageRepository scenarioPackageRepository;
    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<CitationAuditResponse> getCitationAudit(CitationAuditRequest request) {
        SafeRequest safe = normalize(request);
        Mono<List<AgentOpsScenarioPackage>> packagesMono = scenarioPackageRepository.findByActiveTrueOrderBySortOrderAsc()
                .collectList();

        return packagesMono.flatMap(packages -> {
            AgentOpsScenarioPackage selectedPackage = selectPackage(packages, safe.scenarioPackageCode());
            UUID packageId = selectedPackage == null ? null : selectedPackage.getId();
            return runRepository.findForRagEvaluation(
                            packageId,
                            safe.modelVersionId(),
                            safe.projectId(),
                            normalizeAll(safe.environment()),
                            blankToNull(safe.agentName()),
                            safe.start(),
                            safe.end(),
                            200
                    )
                    .collectList()
                    .flatMap(runs -> Flux.fromIterable(runs)
                            .concatMap(this::loadRunBundle)
                            .collectList()
                            .map(bundles -> buildResponse(safe, packages, selectedPackage, bundles)));
        });
    }

    private Mono<RunBundle> loadRunBundle(AgentOpsEvaluationRun run) {
        Mono<Optional<AgentOpsScorecard>> scorecardMono = scorecardRepository.findLatestByRunId(run.getId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(
                        evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(run.getId()).collectList(),
                        evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(run.getId()).collectList(),
                        scorecardMono
                )
                .map(tuple -> new RunBundle(
                        run,
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3().orElse(null)
                ));
    }

    private CitationAuditResponse buildResponse(
            SafeRequest request,
            List<AgentOpsScenarioPackage> packages,
            AgentOpsScenarioPackage selectedPackage,
            List<RunBundle> bundles
    ) {
        List<ClaimRecord> allRecords = bundles.stream()
                .flatMap(bundle -> auditLinks(bundle).stream().map(link -> toClaimRecord(bundle, link)))
                .filter(Objects::nonNull)
                .filter(record -> matchesStatus(record, request.status()))
                .filter(record -> matchesReviewer(record, request.reviewerId()))
                .filter(record -> matchesQuery(record, request.query()))
                .sorted(recordComparator(request.sort()))
                .toList();

        UUID selectedClaimId = resolveSelectedClaimId(allRecords, request.selectedClaimId());
        List<ClaimRecord> indexedRecords = indexRecords(allRecords, selectedClaimId);
        int offset = Math.min(request.offset(), indexedRecords.size());
        int toIndex = Math.min(indexedRecords.size(), offset + request.limit());
        List<ClaimRecord> pageRecords = indexedRecords.subList(offset, toIndex);
        List<ClaimRowDto> rows = pageRecords.stream()
                .map(ClaimRecord::row)
                .toList();
        ClaimRecord selectedRecord = indexedRecords.stream()
                .filter(record -> Objects.equals(record.row().linkId(), selectedClaimId))
                .findFirst()
                .orElse(indexedRecords.isEmpty() ? null : indexedRecords.get(0));

        MetricSnapshot metrics = calculateMetrics(indexedRecords, bundles);
        OffsetDateTime generatedAt = OffsetDateTime.now(ZoneOffset.UTC);
        String selectedCode = selectedPackage == null ? request.scenarioPackageCode() : selectedPackage.getCode();

        return CitationAuditResponse.builder()
                .header(buildHeader(request, selectedPackage, bundles, indexedRecords, generatedAt))
                .filters(buildFilters(request, bundles, indexedRecords, selectedCode))
                .scenarioTabs(buildScenarioTabs(packages, selectedPackage, bundles, indexedRecords))
                .kpis(buildKpis(metrics))
                .claimTable(ClaimTableDto.builder()
                        .columns(tableColumns())
                        .rows(rows)
                        .pagination(PaginationDto.builder()
                                .offset(offset)
                                .limit(request.limit())
                                .returned(rows.size())
                                .total(indexedRecords.size())
                                .hasMore(toIndex < indexedRecords.size())
                                .build())
                        .legend(List.of(
                                new LegendItemDto("supported", "Поддержано", "success"),
                                new LegendItemDto("partial", "Частично", "warning"),
                                new LegendItemDto("unsupported", "Не поддержано", "danger"),
                                new LegendItemDto("contradicted", "Противоречит", "danger")
                        ))
                        .build())
                .selectedClaim(buildSelectedClaim(selectedRecord, indexedRecords, selectedClaimId))
                .scoreSummary(buildScoreSummary(metrics))
                .pageMeta(PageMetaDto.builder()
                        .generatedAt(generatedAt)
                        .selectedClaimId(selectedClaimId)
                        .supportedCount(metrics.supportedCount())
                        .partialCount(metrics.partialCount())
                        .unsupportedCount(metrics.unsupportedCount())
                        .contradictedCount(metrics.contradictedCount())
                        .unverifiedCount(metrics.unverifiedCount())
                        .problemCount(metrics.problemCount())
                        .waitingReviewCount(metrics.waitingReviewCount())
                        .staleSourceCount(metrics.staleSourceCount())
                        .warnings(buildWarnings(bundles, indexedRecords))
                        .topProblemSources(topProblemSources(indexedRecords))
                        .debug(Map.of(
                                "source", "agentops_evidence_links",
                                "runtimeRuns", bundles.size(),
                                "claimRows", indexedRecords.size()
                        ))
                        .build())
                .build();
    }

    private List<AgentOpsEvidenceLink> auditLinks(RunBundle bundle) {
        return bundle.links().stream()
                .filter(this::isClaimLink)
                .toList();
    }

    private boolean isClaimLink(AgentOpsEvidenceLink link) {
        return "claim".equalsIgnoreCase(link.getObjectType());
    }

    private ClaimRecord toClaimRecord(RunBundle bundle, AgentOpsEvidenceLink link) {
        Map<String, Object> metadata = safeJsonMap(link.getMetadata());
        Map<UUID, AgentOpsEvidenceArtifact> artifacts = bundle.artifacts().stream()
                .filter(artifact -> artifact.getId() != null)
                .collect(Collectors.toMap(AgentOpsEvidenceArtifact::getId, Function.identity(), (left, right) -> left));
        AgentOpsEvidenceArtifact artifact = artifacts.get(link.getEvidenceArtifactId());
        Map<String, Object> artifactMetadata = artifact == null ? Map.of() : safeJsonMap(artifact.getMetadata());
        String status = normalizedDecision(link);
        String claim = firstNonBlank(
                text(metadata, "claimText"),
                text(metadata, "claim"),
                text(metadata, "answerFragment"),
                text(metadata, "snippet"),
                text(artifactMetadata, "snippet"),
                "Фрагмент ответа без выделенного утверждения"
        );
        String sourceName = firstNonBlank(
                text(metadata, "sourceName"),
                text(metadata, "documentTitle"),
                artifact == null ? null : artifact.getName(),
                "Источник не указан"
        );
        String sourceType = firstNonBlank(
                text(metadata, "sourceType"),
                text(artifactMetadata, "sourceType"),
                artifact == null ? null : artifact.getArtifactType(),
                "document"
        );
        String page = firstNonBlank(text(metadata, "page"), text(metadata, "sourcePage"), text(artifactMetadata, "page"));
        String citationSpan = firstNonBlank(
                text(metadata, "matchedSnippet"),
                text(metadata, "citationSpan"),
                text(metadata, "snippet"),
                text(artifactMetadata, "snippet")
        );
        Integer freshnessDays = freshnessDays(link, metadata, artifactMetadata);
        Double coverage = percent(link.getCoveragePercent());
        ClaimRowDto row = ClaimRowDto.builder()
                .index(0)
                .linkId(link.getId())
                .runId(link.getRunId())
                .claimText(preview(claim, 220))
                .sourceDocument(preview(sourceName, 120))
                .sourceType(displaySourceType(sourceType))
                .sourcePage(page)
                .citationSpan(preview(citationSpan, 190))
                .citationCoverage(coverage)
                .supportStrength(firstNonBlank(text(metadata, "supportStrength"), supportStrength(status, coverage)))
                .conflictRisk(firstNonBlank(text(metadata, "conflictRisk"), conflictRisk(status)))
                .freshnessLabel(freshnessLabel(freshnessDays))
                .freshnessDays(freshnessDays)
                .reviewerDecision(decisionLabel(status))
                .decisionReason(decisionReason(status, metadata, coverage, freshnessDays))
                .confidencePercent(confidencePercent(status, coverage, metadata))
                .hallucinationRiskPercent(hallucinationRiskPercent(status, coverage, metadata))
                .riskLevel(riskLevel(status, coverage, metadata, freshnessDays))
                .suggestedAction(suggestedAction(status, coverage, freshnessDays))
                .selected(false)
                .tone(status)
                .build();
        return new ClaimRecord(row, bundle, link, artifact, metadata, artifactMetadata);
    }

    private HeaderDto buildHeader(
            SafeRequest request,
            AgentOpsScenarioPackage selectedPackage,
            List<RunBundle> bundles,
            List<ClaimRecord> rows,
            OffsetDateTime generatedAt
    ) {
        String modelName = bundles.stream()
                .map(bundle -> firstNonBlank(bundle.run().getModelName(), modelVersionLabel(bundle.run().getModelVersionId())))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse("Все модели");
        String environment = firstNonBlank(normalizeAll(request.environment()), "Все окружения");
        return HeaderDto.builder()
                .title("Аудит цитирований и обоснованности")
                .subtitle(selectedPackage == null ? "Аудит утверждений в RAG-ответах" : selectedPackage.getName())
                .periodLabel(periodLabel(request.start(), request.end()))
                .updatedAt(generatedAt)
                .dataFreshnessStatus(rows.isEmpty() ? "empty" : "fresh")
                .totalAnswers(bundles.size())
                .totalClaims(rows.size())
                .modelName(modelName)
                .environment(environment)
                .build();
    }

    private FilterOptionsDto buildFilters(
            SafeRequest request,
            List<RunBundle> bundles,
            List<ClaimRecord> rows,
            String selectedCode
    ) {
        List<FilterOptionDto> reviewers = new ArrayList<>();
        reviewers.add(new FilterOptionDto("all", "Все", rows.size()));
        rows.stream()
                .map(record -> record.link().getReviewerId())
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .forEach((reviewer, count) -> reviewers.add(new FilterOptionDto(reviewer, reviewer, count.intValue())));

        List<FilterOptionDto> models = new ArrayList<>();
        models.add(new FilterOptionDto("all", "Все", bundles.size()));
        bundles.stream()
                .map(bundle -> firstNonBlank(bundle.run().getModelName(), modelVersionLabel(bundle.run().getModelVersionId())))
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .forEach((model, count) -> models.add(new FilterOptionDto(model, model, count.intValue())));

        List<FilterOptionDto> environments = new ArrayList<>();
        environments.add(new FilterOptionDto("all", "Все", bundles.size()));
        bundles.stream()
                .map(bundle -> blankToNull(bundle.run().getEnvironment()))
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .forEach((environment, count) -> environments.add(new FilterOptionDto(environment, environment, count.intValue())));

        int runsWithClaims = (int) rows.stream()
                .map(record -> record.bundle().run().getId())
                .filter(Objects::nonNull)
                .distinct()
                .count();

        return FilterOptionsDto.builder()
                .answerOptions(List.of(
                        new FilterOptionDto("all", "Все ответы", bundles.size()),
                        new FilterOptionDto("with_claims", "С утверждениями", runsWithClaims)
                ))
                .statusOptions(List.of(
                        new FilterOptionDto("all", "Все", rows.size()),
                        new FilterOptionDto("supported", "Поддержано", countByTone(rows, "supported")),
                        new FilterOptionDto("problem", "Проблемные", (int) rows.stream().filter(this::isProblemRecord).count()),
                        new FilterOptionDto("partial", "Частично", countByTone(rows, "partial")),
                        new FilterOptionDto("unsupported", "Не поддержано", countByTone(rows, "unsupported")),
                        new FilterOptionDto("contradicted", "Противоречит", countByTone(rows, "contradicted")),
                        new FilterOptionDto("unverified", "Не проверено", countByTone(rows, "unverified"))
                ))
                .reviewerOptions(reviewers)
                .environmentOptions(environments)
                .modelOptions(models)
                .selected(SelectedFiltersDto.builder()
                        .projectId(request.projectId())
                        .agentName(request.agentName())
                        .modelVersionId(request.modelVersionId())
                        .environment(request.environment())
                        .scenarioPackageCode(selectedCode)
                        .status(request.status())
                        .reviewerId(request.reviewerId())
                        .start(toInstant(request.start()))
                        .end(toInstant(request.end()))
                        .query(request.query())
                        .offset(request.offset())
                        .limit(request.limit())
                        .sort(request.sort())
                        .build())
                .build();
    }

    private List<ScenarioTabDto> buildScenarioTabs(
            List<AgentOpsScenarioPackage> packages,
            AgentOpsScenarioPackage selectedPackage,
            List<RunBundle> bundles,
            List<ClaimRecord> rows
    ) {
        UUID selectedId = selectedPackage == null ? null : selectedPackage.getId();
        List<ScenarioTabDto> tabs = new ArrayList<>();
        tabs.add(ScenarioTabDto.builder()
                .code("all")
                .label("Все сценарии")
                .answerCount(bundles.size())
                .claimCount(rows.size())
                .status(selectedId == null ? "active" : "idle")
                .active(selectedId == null)
                .iconKey("file-search")
                .build());
        packages.stream()
                .map(packageItem -> {
                    boolean active = Objects.equals(packageItem.getId(), selectedId);
                    int answerCount = (int) bundles.stream()
                            .filter(bundle -> Objects.equals(bundle.run().getPackageId(), packageItem.getId()))
                            .count();
                    int claimCount = (int) rows.stream()
                            .filter(record -> Objects.equals(record.bundle().run().getPackageId(), packageItem.getId()))
                            .count();
                    return ScenarioTabDto.builder()
                            .code(packageItem.getCode())
                            .label(packageItem.getName())
                            .answerCount(answerCount)
                            .claimCount(claimCount)
                            .status(active ? "active" : "idle")
                            .active(active)
                            .iconKey(firstNonBlank(packageItem.getIcon(), "file-search"))
                            .build();
                })
                .forEach(tabs::add);
        return tabs;
    }

    private List<KpiDto> buildKpis(MetricSnapshot metrics) {
        return List.of(
                kpi("citation_coverage", "Покрытие цитированием", metrics.citationCoverage(), "%", "higher", "Доля утверждений с достаточным покрытием цитатой"),
                kpi("unsupported_claim_rate", "Доля неподтвержденных утверждений", metrics.unsupportedClaimRate(), "%", "lower", "Доля утверждений без подтверждения источником"),
                kpi("grounding_accuracy", "Точность обоснования", metrics.groundingAccuracy(), "%", "higher", "Доля утверждений, полностью или частично подтвержденных источниками"),
                kpi("cross_source_consistency", "Согласованность источников", metrics.crossSourceConsistency(), "%", "higher", "Насколько источники согласованы между собой"),
                kpi("hallucination_risk", "Риск галлюцинации", metrics.hallucinationRisk(), "%", "lower", "Средний риск неподтвержденного или конфликтующего утверждения"),
                kpi("review_backlog", "Очередь ревью", metrics.reviewBacklogRate(), "%", "lower", "Доля утверждений, ожидающих ручного решения ревьюера")
        );
    }

    private KpiDto kpi(String code, String label, double value, String unit, String direction, String tooltip) {
        return KpiDto.builder()
                .code(code)
                .label(label)
                .value(round(value, 1))
                .unit(unit)
                .delta(null)
                .deltaLabel(null)
                .direction(direction)
                .quality(quality(value, direction))
                .tooltip(tooltip)
                .build();
    }

    private SelectedClaimDto buildSelectedClaim(
            ClaimRecord selectedRecord,
            List<ClaimRecord> records,
            UUID selectedClaimId
    ) {
        if (selectedRecord == null) {
            return SelectedClaimDto.builder()
                    .positionLabel("0 из 0")
                    .claim(null)
                    .answerFragment(null)
                    .primaryCitation(null)
                    .additionalSources(List.of())
                    .relatedDocuments(List.of())
                    .unsupportedParts(List.of())
                    .qualityImpact(new QualityImpactDto(0.0, 0.0, 0.0, 0.0, 0.0))
                    .reviewer(null)
                    .assessment(null)
                    .quickActions(List.of())
                    .conflictSources(List.of())
                    .build();
        }
        int position = Math.max(1, selectedRecord.row().index());
        List<CitationFragmentDto> additional = records.stream()
                .filter(record -> record != selectedRecord)
                .filter(record -> Objects.equals(record.link().getRunId(), selectedRecord.link().getRunId()))
                .limit(3)
                .map(record -> citationFragment(record, false))
                .toList();
        return SelectedClaimDto.builder()
                .positionLabel(position + " из " + records.size())
                .claim(selectedRecord.row())
                .answerFragment(firstNonBlank(
                        text(selectedRecord.metadata(), "answerFragment"),
                        text(selectedRecord.metadata(), "claimText"),
                        selectedRecord.row().claimText()
                ))
                .primaryCitation(citationFragment(selectedRecord, true))
                .additionalSources(additional)
                .relatedDocuments(relatedDocuments(selectedRecord))
                .unsupportedParts(unsupportedParts(selectedRecord))
                .qualityImpact(qualityImpact(selectedRecord))
                .reviewer(reviewer(selectedRecord))
                .assessment(assessment(selectedRecord))
                .quickActions(quickActions(selectedRecord))
                .conflictSources(conflictSources(selectedRecord, records))
                .build();
    }

    private CitationFragmentDto citationFragment(ClaimRecord record, boolean primary) {
        AgentOpsEvidenceArtifact artifact = record.artifact();
        return CitationFragmentDto.builder()
                .documentTitle(record.row().sourceDocument())
                .documentType(record.row().sourceType())
                .page(record.row().sourcePage())
                .section(firstNonBlank(text(record.metadata(), "section"), text(record.artifactMetadata(), "section")))
                .text(firstNonBlank(record.row().citationSpan(), text(record.metadata(), "matchedSnippet"), text(record.metadata(), "snippet")))
                .coveragePercent(record.row().citationCoverage())
                .sourceRole(primary ? "Основной источник" : "Дополнительный источник")
                .sourceUri(firstNonBlank(text(record.metadata(), "sourceUri"), artifact == null ? null : artifact.getUri()))
                .documentDate(firstNonBlank(text(record.metadata(), "documentDate"), text(record.artifactMetadata(), "documentDate")))
                .diagnostics(sourceDiagnostics(record))
                .highlightTerms(highlightTerms(record))
                .primary(primary)
                .build();
    }

    private List<RelatedDocumentDto> relatedDocuments(ClaimRecord selectedRecord) {
        return selectedRecord.bundle().artifacts().stream()
                .filter(artifact -> selectedRecord.artifact() == null || !Objects.equals(artifact.getId(), selectedRecord.artifact().getId()))
                .limit(3)
                .map(artifact -> {
                    Map<String, Object> metadata = safeJsonMap(artifact.getMetadata());
                    return RelatedDocumentDto.builder()
                            .title(firstNonBlank(artifact.getName(), text(metadata, "sourceName"), "Источник"))
                            .documentType(displaySourceType(firstNonBlank(artifact.getArtifactType(), text(metadata, "sourceType"))))
                            .page(text(metadata, "page"))
                            .date(firstNonBlank(text(metadata, "documentDate"), formatDate(artifact.getCreatedAt())))
                            .relevance(number(metadata, "similarityScore"))
                            .authorityLevel(authorityLevel(metadata, artifact.getArtifactType()))
                            .version(firstNonBlank(text(metadata, "version"), text(metadata, "documentVersion"), text(metadata, "revision")))
                            .conflictRisk(firstNonBlank(text(metadata, "conflictRisk"), text(metadata, "conflict_risk"), "low"))
                            .sourceUri(artifact.getUri())
                            .build();
                })
                .toList();
    }

    private List<UnsupportedPartDto> unsupportedParts(ClaimRecord record) {
        if (!Set.of("unsupported", "contradicted", "partial").contains(record.row().tone())) {
            return List.of();
        }
        return List.of(UnsupportedPartDto.builder()
                .text(record.row().claimText())
                .reason(firstNonBlank(text(record.metadata(), "unsupportedReason"), text(record.metadata(), "reason"), "Недостаточное совпадение с цитируемым фрагментом"))
                .severity("contradicted".equals(record.row().tone()) ? "high" : "medium")
                .suggestedAction("Проверить источник, цитату и формулировку ответа")
                .build());
    }

    private QualityImpactDto qualityImpact(ClaimRecord record) {
        double coverage = safeDouble(record.row().citationCoverage());
        double coverageContribution = round(coverage / 100.0 * 4.0, 2);
        double supportContribution = switch (record.row().tone()) {
            case "supported" -> 2.0;
            case "partial" -> 0.9;
            case "contradicted" -> -1.6;
            case "unsupported" -> -1.2;
            default -> 0.0;
        };
        double conflictContribution = switch (lower(record.row().conflictRisk())) {
            case "высокий", "high" -> -1.2;
            case "средний", "medium" -> -0.4;
            default -> 0.4;
        };
        double freshnessContribution = record.row().freshnessDays() == null || record.row().freshnessDays() <= 30 ? 0.6 : -0.3;
        return QualityImpactDto.builder()
                .coverageContribution(coverageContribution)
                .supportContribution(supportContribution)
                .conflictContribution(conflictContribution)
                .freshnessContribution(freshnessContribution)
                .totalContribution(round(coverageContribution + supportContribution + conflictContribution + freshnessContribution, 2))
                .build();
    }

    private ReviewerDto reviewer(ClaimRecord record) {
        return ReviewerDto.builder()
                .decision(record.row().reviewerDecision())
                .reviewerId(record.link().getReviewerId())
                .reviewerName(record.link().getReviewerId())
                .reviewedAt(record.link().getUpdatedAt())
                .note(record.link().getReviewerNote())
                .reason(text(record.metadata(), "reviewerReason"))
                .history(record.link().getReviewerId() == null ? List.of() : List.of(ReviewerHistoryDto.builder()
                        .decision(record.row().reviewerDecision())
                        .reviewerId(record.link().getReviewerId())
                        .reviewedAt(record.link().getUpdatedAt())
                        .note(record.link().getReviewerNote())
                        .reason(text(record.metadata(), "reviewerReason"))
                        .build()))
                .build();
    }

    private ScoreSummaryDto buildScoreSummary(MetricSnapshot metrics) {
        double score = round(metrics.totalScore(), 1);
        boolean highRisk = metrics.contradictedCount() > 0 || metrics.unsupportedClaimRate() >= 30.0;
        return ScoreSummaryDto.builder()
                .score(score)
                .label(highRisk ? "Риск" : score >= 80 ? "Хорошо" : score >= 65 ? "Требует внимания" : "Риск")
                .quality(highRisk ? "bad" : score >= 80 ? "good" : score >= 65 ? "warn" : "bad")
                .maxScore(100.0)
                .qualityGateStatus(highRisk ? "blocked" : score >= 80 ? "passed" : "needs_review")
                .qualityGateReason(qualityGateReason(metrics, score, highRisk))
                .contributions(List.of(
                        new ScoreContributionDto("coverage", "Покрытие цитированием", round(metrics.citationCoverage(), 1), "%", "info"),
                        new ScoreContributionDto("support", "Сила поддержки", round(metrics.groundingAccuracy(), 1), "%", "success"),
                        new ScoreContributionDto("conflict", "Риск конфликта", round(100.0 - metrics.crossSourceConsistency(), 1), "%", "warning")
                ))
                .build();
    }

    private MetricSnapshot calculateMetrics(List<ClaimRecord> rows, List<RunBundle> bundles) {
        int total = rows.size();
        int supported = countByTone(rows, "supported");
        int partial = countByTone(rows, "partial");
        int unsupported = countByTone(rows, "unsupported");
        int contradicted = countByTone(rows, "contradicted");
        int unverified = countByTone(rows, "unverified");
        int problem = (int) rows.stream().filter(this::isProblemRecord).count();
        int waitingReview = (int) rows.stream()
                .filter(record -> !record.link().isVerified() || !hasText(record.link().getReviewerId()))
                .count();
        int staleSource = (int) rows.stream()
                .filter(record -> record.row().freshnessDays() != null && record.row().freshnessDays() > 90)
                .count();
        double denominator = Math.max(1.0, total);
        double citationCoverage = total == 0
                ? 0.0
                : rows.stream().mapToDouble(record -> safeDouble(record.row().citationCoverage())).average().orElse(0.0);
        double unsupportedRate = total == 0 ? 0.0 : (unsupported + contradicted) / denominator * 100.0;
        double groundingAccuracy = total == 0
                ? 0.0
                : (supported + partial * 0.5) / denominator * 100.0;
        double hallucinationRisk = total == 0
                ? 0.0
                : rows.stream().mapToDouble(record -> safeDouble(record.row().hallucinationRiskPercent())).average().orElse(0.0);
        double reviewBacklogRate = total == 0 ? 0.0 : waitingReview / denominator * 100.0;
        double crossSourceConsistency = total == 0 ? 0.0 : rows.stream()
                .mapToDouble(record -> switch (lower(record.row().conflictRisk())) {
                    case "высокий", "high" -> 55.0;
                    case "средний", "medium" -> 78.0;
                    default -> 96.0;
                })
                .average()
                .orElse(0.0);
        OptionalDouble scorecardScore = bundles.stream()
                .map(RunBundle::scorecard)
                .filter(Objects::nonNull)
                .map(AgentOpsScorecard::getTotalScore)
                .filter(Objects::nonNull)
                .mapToDouble(BigDecimal::doubleValue)
                .average();
        double evidenceScore = citationCoverage * 0.32
                + groundingAccuracy * 0.38
                + crossSourceConsistency * 0.2
                + (100.0 - unsupportedRate) * 0.1;
        double totalScore = scorecardScore.orElse(evidenceScore);
        return new MetricSnapshot(
                total,
                supported,
                partial,
                unsupported,
                contradicted,
                unverified,
                citationCoverage,
                unsupportedRate,
                groundingAccuracy,
                crossSourceConsistency,
                clamp(totalScore, 0.0, 100.0),
                problem,
                waitingReview,
                staleSource,
                hallucinationRisk,
                reviewBacklogRate
        );
    }

    private List<ClaimRecord> indexRecords(List<ClaimRecord> records, UUID selectedClaimId) {
        List<ClaimRecord> result = new ArrayList<>();
        for (int index = 0; index < records.size(); index++) {
            ClaimRecord record = records.get(index);
            ClaimRowDto base = record.row();
            boolean selected = selectedClaimId != null && selectedClaimId.equals(base.linkId());
            result.add(record.withRow(ClaimRowDto.builder()
                    .index(index + 1)
                    .linkId(base.linkId())
                    .runId(base.runId())
                    .claimText(base.claimText())
                    .sourceDocument(base.sourceDocument())
                    .sourceType(base.sourceType())
                    .sourcePage(base.sourcePage())
                    .citationSpan(base.citationSpan())
                    .citationCoverage(base.citationCoverage())
                    .supportStrength(base.supportStrength())
                    .conflictRisk(base.conflictRisk())
                    .freshnessLabel(base.freshnessLabel())
                    .freshnessDays(base.freshnessDays())
                    .reviewerDecision(base.reviewerDecision())
                    .decisionReason(base.decisionReason())
                    .confidencePercent(base.confidencePercent())
                    .hallucinationRiskPercent(base.hallucinationRiskPercent())
                    .riskLevel(base.riskLevel())
                    .suggestedAction(base.suggestedAction())
                    .selected(selected)
                    .tone(base.tone())
                    .build()));
        }
        return result;
    }

    private UUID resolveSelectedClaimId(List<ClaimRecord> rows, UUID requestedId) {
        if (requestedId != null && rows.stream().anyMatch(record -> requestedId.equals(record.row().linkId()))) {
            return requestedId;
        }
        return rows.stream()
                .map(record -> record.row().linkId())
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private Comparator<ClaimRecord> recordComparator(String sort) {
        return switch (firstNonBlank(sort, "risk_desc")) {
            case "coverage_asc" -> Comparator
                    .comparing((ClaimRecord record) -> safeDouble(record.row().citationCoverage()));
            case "freshness_desc" -> Comparator
                    .comparing((ClaimRecord record) -> record.row().freshnessDays() == null ? Integer.MAX_VALUE : record.row().freshnessDays());
            case "updated_desc" -> Comparator
                    .comparing((ClaimRecord record) -> safeDate(record.link().getUpdatedAt()), Comparator.reverseOrder());
            default -> Comparator
                    .comparingInt((ClaimRecord record) -> riskWeight(record.row())).reversed()
                    .thenComparing(record -> safeDouble(record.row().citationCoverage()));
        };
    }

    private int riskWeight(ClaimRowDto row) {
        int statusWeight = switch (row.tone()) {
            case "contradicted" -> 4;
            case "unsupported" -> 3;
            case "partial" -> 2;
            default -> 0;
        };
        int conflictWeight = switch (lower(row.conflictRisk())) {
            case "высокий", "high" -> 2;
            case "средний", "medium" -> 1;
            default -> 0;
        };
        return statusWeight + conflictWeight;
    }

    private boolean isProblemRecord(ClaimRecord record) {
        ClaimRowDto row = record.row();
        return Set.of("partial", "unsupported", "contradicted").contains(row.tone())
                || safeDouble(row.citationCoverage()) < 60.0
                || safeDouble(row.hallucinationRiskPercent()) >= 30.0
                || "high".equalsIgnoreCase(firstNonBlank(row.riskLevel(), ""))
                || "Высокий".equalsIgnoreCase(firstNonBlank(row.conflictRisk(), ""));
    }

    private List<ProblemBucketDto> topProblemSources(List<ClaimRecord> records) {
        return records.stream()
                .filter(this::isProblemRecord)
                .collect(Collectors.groupingBy(
                        record -> firstNonBlank(record.row().sourceDocument(), "Источник не указан"),
                        LinkedHashMap::new,
                        Collectors.counting()
                ))
                .entrySet()
                .stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5)
                .map(entry -> ProblemBucketDto.builder()
                        .code(entry.getKey())
                        .label(entry.getKey())
                        .count(entry.getValue().intValue())
                        .tone(entry.getValue() >= 3 ? "danger" : "warning")
                        .build())
                .toList();
    }

    private boolean matchesStatus(ClaimRecord record, String status) {
        String normalized = normalizeAll(status);
        if ("problem".equals(normalized)) {
            return isProblemRecord(record);
        }
        return normalized == null || normalized.equals(record.row().tone());
    }

    private boolean matchesReviewer(ClaimRecord record, String reviewerId) {
        String normalized = normalizeAll(reviewerId);
        return normalized == null || normalized.equalsIgnoreCase(firstNonBlank(record.link().getReviewerId(), ""));
    }

    private boolean matchesQuery(ClaimRecord record, String query) {
        String normalized = blankToNull(query);
        if (normalized == null) {
            return true;
        }
        String haystack = String.join(" ",
                safe(record.row().claimText()),
                safe(record.row().sourceDocument()),
                safe(record.row().citationSpan()),
                safe(record.row().reviewerDecision())
        ).toLowerCase(Locale.ROOT);
        return haystack.contains(normalized.toLowerCase(Locale.ROOT));
    }

    private List<TableColumnDto> tableColumns() {
        return List.of(
                new TableColumnDto("index", "#", "40px"),
                new TableColumnDto("claimText", "Утверждение", "220px"),
                new TableColumnDto("sourceDocument", "Документ-источник", "180px"),
                new TableColumnDto("citationSpan", "Цитируемый фрагмент", "220px"),
                new TableColumnDto("citationCoverage", "Покрытие цитатой", "112px"),
                new TableColumnDto("supportStrength", "Сила поддержки", "124px"),
                new TableColumnDto("conflictRisk", "Риск конфликта", "110px"),
                new TableColumnDto("freshnessLabel", "Свежесть", "108px"),
                new TableColumnDto("reviewerDecision", "Решение ревьюера", "148px")
        );
    }

    private List<String> buildWarnings(List<RunBundle> bundles, List<ClaimRecord> rows) {
        List<String> warnings = new ArrayList<>();
        if (bundles.isEmpty()) {
            warnings.add("За выбранный период не найдено RAG-прогонов.");
        }
        if (!bundles.isEmpty() && rows.isEmpty()) {
            warnings.add("Для найденных прогонов пока нет связей доказательств на уровне утверждений.");
        }
        return warnings;
    }

    private SafeRequest normalize(CitationAuditRequest request) {
        CitationAuditRequest safe = request == null
                ? new CitationAuditRequest(null, null, null, null, null, null, null, null, null, null, null, 0, 20, null)
                : request;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime end = safe.end() == null ? now : OffsetDateTime.ofInstant(safe.end(), ZoneOffset.UTC);
        OffsetDateTime start = safe.start() == null ? end.minusDays(6).toLocalDate().atStartOfDay().atOffset(ZoneOffset.UTC) : OffsetDateTime.ofInstant(safe.start(), ZoneOffset.UTC);
        int limit = Math.max(1, Math.min(100, safe.limit() <= 0 ? 20 : safe.limit()));
        int offset = Math.max(0, safe.offset());
        String packageCode = normalizeAll(safe.scenarioPackageCode());
        return new SafeRequest(
                safe.projectId(),
                blankToNull(safe.agentName()),
                safe.modelVersionId(),
                firstNonBlank(safe.environment(), "all"),
                packageCode,
                firstNonBlank(normalizeAll(safe.status()), "all"),
                firstNonBlank(normalizeAll(safe.reviewerId()), "all"),
                start,
                end,
                safe.selectedClaimId(),
                blankToNull(safe.query()),
                offset,
                limit,
                firstNonBlank(safe.sort(), "risk_desc")
        );
    }

    private AgentOpsScenarioPackage selectPackage(List<AgentOpsScenarioPackage> packages, String code) {
        if (packages == null || packages.isEmpty()) {
            return null;
        }
        String requested = normalizeAll(code);
        if (requested == null) {
            return null;
        }
        return packages.stream()
                .filter(item -> requested.equalsIgnoreCase(item.getCode()))
                .findFirst()
                .orElse(null);
    }

    private String normalizedDecision(AgentOpsEvidenceLink link) {
        String status = lower(firstNonBlank(link.getRelationStatus(), link.getRelationType()));
        if (!link.isVerified() && (status.isBlank() || "unknown".equals(status))) {
            return "unverified";
        }
        if (Set.of("supports", "support", "supported", "ok", "pass").contains(status)) {
            return link.isVerified() ? "supported" : "unverified";
        }
        if (Set.of("partial", "partially_supports", "partially_supported").contains(status)) {
            return "partial";
        }
        if (Set.of("contradicts", "conflicts", "conflict", "contradicted").contains(status)) {
            return "contradicted";
        }
        if (Set.of("missing", "unsupported", "no_support", "not_supported", "absent").contains(status)) {
            return "unsupported";
        }
        return link.isVerified() ? "supported" : "unverified";
    }

    private String decisionLabel(String status) {
        return switch (status) {
            case "supported" -> "Поддержано";
            case "partial" -> "Частично поддержано";
            case "unsupported" -> "Не поддержано";
            case "contradicted" -> "Противоречит";
            default -> "Не проверено";
        };
    }

    private String supportStrength(String status, Double coverage) {
        if ("supported".equals(status) && safeDouble(coverage) >= 80.0) {
            return "Сильная";
        }
        if ("partial".equals(status) || safeDouble(coverage) >= 40.0) {
            return "Умеренная";
        }
        if ("unsupported".equals(status) || "contradicted".equals(status)) {
            return "Слабая";
        }
        return "Не определена";
    }

    private String conflictRisk(String status) {
        return switch (status) {
            case "contradicted" -> "Высокий";
            case "partial" -> "Средний";
            default -> "Низкий";
        };
    }

    private String decisionReason(String status, Map<String, Object> metadata, Double coverage, Integer freshnessDays) {
        String stored = firstNonBlank(
                text(metadata, "decisionReason"),
                text(metadata, "coverageReason"),
                text(metadata, "supportReason"),
                text(metadata, "unsupportedReason"),
                text(metadata, "reviewerReason"),
                text(metadata, "reason")
        );
        if (stored != null) {
            return stored;
        }
        if ("contradicted".equals(status)) {
            return "Источник совпадает по теме, но содержит конфликтующий смысл или отрицание.";
        }
        if ("unsupported".equals(status)) {
            return "Цитируемый фрагмент не дает достаточного покрытия утверждения.";
        }
        if ("partial".equals(status)) {
            return "Найдена только частичная поддержка утверждения.";
        }
        if (freshnessDays != null && freshnessDays > 90) {
            return "Источник подтверждает утверждение, но выглядит устаревшим.";
        }
        return "Утверждение достаточно покрыто цитируемым источником.";
    }

    private Double confidencePercent(String status, Double coverage, Map<String, Object> metadata) {
        Double stored = firstNonNull(number(metadata, "confidencePercent"), number(metadata, "confidence"));
        if (stored != null) {
            return round(clamp(stored <= 1.0 ? stored * 100.0 : stored, 0.0, 100.0), 1);
        }
        double base = safeDouble(coverage);
        double adjusted = switch (status) {
            case "supported" -> Math.max(base, 72.0);
            case "partial" -> Math.min(72.0, Math.max(base, 45.0));
            case "contradicted" -> Math.min(90.0, Math.max(base + 12.0, 60.0));
            case "unsupported" -> Math.max(35.0, 100.0 - base);
            default -> Math.min(base, 40.0);
        };
        return round(clamp(adjusted, 0.0, 100.0), 1);
    }

    private Double hallucinationRiskPercent(String status, Double coverage, Map<String, Object> metadata) {
        Double stored = firstNonNull(number(metadata, "hallucinationRiskPercent"), number(metadata, "hallucinationRisk"));
        if (stored != null) {
            return round(clamp(stored <= 1.0 ? stored * 100.0 : stored, 0.0, 100.0), 1);
        }
        double missingCoverage = 100.0 - safeDouble(coverage);
        double risk = switch (status) {
            case "supported" -> missingCoverage * 0.18;
            case "partial" -> 22.0 + missingCoverage * 0.35;
            case "unsupported" -> 55.0 + missingCoverage * 0.35;
            case "contradicted" -> 75.0 + missingCoverage * 0.15;
            default -> 40.0 + missingCoverage * 0.25;
        };
        return round(clamp(risk, 0.0, 100.0), 1);
    }

    private String riskLevel(String status, Double coverage, Map<String, Object> metadata, Integer freshnessDays) {
        String stored = lower(firstNonBlank(text(metadata, "riskLevel"), text(metadata, "risk_level")));
        if (Set.of("high", "medium", "low").contains(stored)) {
            return stored;
        }
        if ("contradicted".equals(status) || "unsupported".equals(status) || safeDouble(coverage) < 40.0) {
            return "high";
        }
        if ("partial".equals(status) || safeDouble(coverage) < 70.0 || (freshnessDays != null && freshnessDays > 90)) {
            return "medium";
        }
        return "low";
    }

    private String suggestedAction(String status, Double coverage, Integer freshnessDays) {
        if ("contradicted".equals(status)) {
            return "Сравнить конфликтующие источники и обновить ответ или базу знаний.";
        }
        if ("unsupported".equals(status)) {
            return "Добавить релевантный источник или удалить неподтвержденное утверждение из ответа.";
        }
        if ("partial".equals(status) || safeDouble(coverage) < 70.0) {
            return "Уточнить формулировку утверждения и расширить цитируемый фрагмент.";
        }
        if (freshnessDays != null && freshnessDays > 90) {
            return "Проверить актуальную версию документа и заменить устаревшую ссылку.";
        }
        return "Можно принять, если ручная проверка не выявила дополнительных ограничений.";
    }

    private ClaimAssessmentDto assessment(ClaimRecord record) {
        ClaimRowDto row = record.row();
        return ClaimAssessmentDto.builder()
                .decisionCode(row.tone())
                .decisionLabel(row.reviewerDecision())
                .confidencePercent(row.confidencePercent())
                .hallucinationRiskPercent(row.hallucinationRiskPercent())
                .riskLevel(row.riskLevel())
                .coverageReason(firstNonBlank(text(record.metadata(), "coverageReason"), coverageReason(row)))
                .supportReason(firstNonBlank(text(record.metadata(), "supportReason"), supportReason(row)))
                .conflictReason(firstNonBlank(text(record.metadata(), "conflictReason"), conflictReason(row)))
                .freshnessReason(firstNonBlank(text(record.metadata(), "freshnessReason"), freshnessReason(row)))
                .suggestedAction(row.suggestedAction())
                .gateStatus("high".equals(row.riskLevel()) ? "blocked" : "medium".equals(row.riskLevel()) ? "needs_review" : "passed")
                .build();
    }

    private String coverageReason(ClaimRowDto row) {
        return safeDouble(row.citationCoverage()) >= 80.0
                ? "Цитата покрывает большую часть ключевых терминов утверждения."
                : "Покрытие ниже целевого порога, нужна ручная сверка фрагмента.";
    }

    private String supportReason(ClaimRowDto row) {
        return switch (firstNonBlank(row.tone(), "")) {
            case "supported" -> "Связь доказательства помечена как поддерживающая.";
            case "partial" -> "Связь доказательства поддерживает утверждение только частично.";
            case "unsupported" -> "Связь доказательства не подтверждает утверждение.";
            case "contradicted" -> "Связь доказательства указывает на противоречие.";
            default -> "Связь еще не подтверждена ревьюером.";
        };
    }

    private String conflictReason(ClaimRowDto row) {
        if ("contradicted".equals(row.tone()) || "high".equals(row.riskLevel())) {
            return "Есть высокий риск расхождения между ответом и источником.";
        }
        if ("partial".equals(row.tone())) {
            return "Риск средний: источник покрывает не все утверждение.";
        }
        return "Явных конфликтов между источниками не найдено.";
    }

    private String freshnessReason(ClaimRowDto row) {
        if (row.freshnessDays() == null) {
            return "Дата источника не указана, свежесть нельзя подтвердить автоматически.";
        }
        if (row.freshnessDays() > 90) {
            return "Источник старше 90 дней и требует проверки актуальности.";
        }
        return "Источник находится в допустимом окне свежести.";
    }

    private SourceDiagnosticDto sourceDiagnostics(ClaimRecord record) {
        return SourceDiagnosticDto.builder()
                .sourcePath(sourcePath(record))
                .authorityLevel(authorityLevel(record.metadata(), record.artifactMetadata(), record.row().sourceType()))
                .version(firstNonBlank(text(record.metadata(), "version"), text(record.metadata(), "documentVersion"), text(record.artifactMetadata(), "version")))
                .freshnessStatus(record.row().freshnessDays() == null ? "unknown" : record.row().freshnessDays() > 90 ? "stale" : "fresh")
                .conflictReason(conflictReason(record.row()))
                .build();
    }

    private String sourcePath(ClaimRecord record) {
        return String.join(" -> ",
                safe(firstNonBlank(record.row().sourceDocument(), "Источник")),
                safe(firstNonBlank(record.row().sourcePage(), "страница не указана")),
                safe(firstNonBlank(text(record.metadata(), "chunkId"), text(record.metadata(), "section"), "фрагмент"))
        );
    }

    private String authorityLevel(Map<String, Object> metadata, String sourceType) {
        return authorityLevel(metadata, Map.of(), sourceType);
    }

    private String authorityLevel(Map<String, Object> metadata, Map<String, Object> artifactMetadata, String sourceType) {
        String raw = lower(firstNonBlank(
                text(metadata, "authorityLevel"),
                text(metadata, "sourceAuthority"),
                text(artifactMetadata, "authorityLevel"),
                text(artifactMetadata, "sourceAuthority"),
                sourceType
        ));
        if (raw.contains("policy") || raw.contains("standard") || raw.contains("official") || raw.contains("регламент")) {
            return "high";
        }
        if (raw.contains("draft") || raw.contains("faq") || raw.contains("chat")) {
            return "medium";
        }
        return "normal";
    }

    private List<String> highlightTerms(ClaimRecord record) {
        Set<String> claimTokens = keywordTokens(record.row().claimText());
        Set<String> citationTokens = keywordTokens(record.row().citationSpan());
        return claimTokens.stream()
                .filter(citationTokens::contains)
                .limit(8)
                .toList();
    }

    private Set<String> keywordTokens(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (String token : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (token.length() >= 4) {
                result.add(token);
            }
        }
        return result;
    }

    private List<ReviewerQuickActionDto> quickActions(ClaimRecord record) {
        return List.of(
                new ReviewerQuickActionDto("supported", "Поддержано", "supports", true, "Ручная проверка подтвердила источник."),
                new ReviewerQuickActionDto("partial", "Частично", "partial", true, "Источник подтверждает только часть утверждения."),
                new ReviewerQuickActionDto("unsupported", "Не поддержано", "missing", false, "Источник не подтверждает утверждение."),
                new ReviewerQuickActionDto("contradicted", "Противоречит", "contradicts", false, "Источник противоречит утверждению."),
                new ReviewerQuickActionDto("needs_source", "Нужен источник", "missing", false, "Требуется более релевантный источник.")
        );
    }

    private List<CitationFragmentDto> conflictSources(ClaimRecord selectedRecord, List<ClaimRecord> records) {
        return records.stream()
                .filter(record -> record != selectedRecord)
                .filter(record -> Objects.equals(record.link().getRunId(), selectedRecord.link().getRunId()))
                .filter(record -> "contradicted".equals(record.row().tone()) || "high".equals(record.row().riskLevel()))
                .limit(3)
                .map(record -> citationFragment(record, false))
                .toList();
    }

    private String qualityGateReason(MetricSnapshot metrics, double score, boolean highRisk) {
        if (highRisk) {
            return "Гейт заблокирован: есть противоречия или высокая доля неподтвержденных утверждений.";
        }
        if (score >= 80.0) {
            return "Гейт пройден: покрытие, поддержка и согласованность находятся в рабочем диапазоне.";
        }
        return "Нужна ручная проверка: итоговый балл ниже целевого порога.";
    }

    private String freshnessLabel(Integer days) {
        if (days == null) {
            return "Нет даты";
        }
        if (days == 0) {
            return "Сегодня";
        }
        if (days <= 30) {
            return days + " дн. назад";
        }
        return "Устарело, " + days + " дн.";
    }

    private Integer freshnessDays(AgentOpsEvidenceLink link, Map<String, Object> metadata, Map<String, Object> artifactMetadata) {
        OffsetDateTime sourceDate = parseDate(firstNonBlank(
                text(metadata, "documentDate"),
                text(metadata, "sourceUpdatedAt"),
                text(artifactMetadata, "documentDate"),
                text(artifactMetadata, "sourceUpdatedAt")
        ));
        OffsetDateTime reference = sourceDate == null ? firstNonNull(link.getUpdatedAt(), link.getCreatedAt()) : sourceDate;
        if (reference == null) {
            return null;
        }
        long days = Duration.between(reference.toInstant(), Instant.now()).toDays();
        return (int) Math.max(0, days);
    }

    private Map<String, Object> safeJsonMap(io.r2dbc.postgresql.codec.Json json) {
        if (json == null) {
            return Map.of();
        }
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private String displaySourceType(String sourceType) {
        String value = lower(sourceType);
        if (value.contains("pdf")) {
            return "PDF";
        }
        if (value.contains("doc")) {
            return "DOCS";
        }
        if (value.contains("rag")) {
            return "RAG";
        }
        return firstNonBlank(sourceType, "DOC");
    }

    private String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private Double number(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private <T> T firstNonNull(T left, T right) {
        return left == null ? right : left;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String normalizeAll(String value) {
        String normalized = blankToNull(value);
        if (normalized == null || "all".equalsIgnoreCase(normalized)) {
            return null;
        }
        return normalized;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private Double percent(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private double safeDouble(Double value) {
        return value == null || value.isNaN() || value.isInfinite() ? 0.0 : value;
    }

    private OffsetDateTime safeDate(OffsetDateTime value) {
        return value == null ? OffsetDateTime.MIN : value;
    }

    private OffsetDateTime parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (Exception ignored) {
            try {
                return OffsetDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
            } catch (Exception secondIgnored) {
                return null;
            }
        }
    }

    private Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private String formatDate(OffsetDateTime value) {
        return value == null ? null : DATE_FORMATTER.format(value);
    }

    private String periodLabel(OffsetDateTime start, OffsetDateTime end) {
        if (start == null || end == null) {
            return "Период не задан";
        }
        return DATE_FORMATTER.format(start) + " - " + DATE_FORMATTER.format(end);
    }

    private String modelVersionLabel(UUID modelVersionId) {
        return modelVersionId == null ? null : "Версия " + modelVersionId.toString().substring(0, 8);
    }

    private int countByTone(List<ClaimRecord> rows, String tone) {
        return (int) rows.stream()
                .filter(record -> tone.equals(record.row().tone()))
                .count();
    }

    private String quality(double value, String direction) {
        double normalized = "lower".equals(direction) ? 100.0 - value : value;
        if (normalized >= 80.0) {
            return "good";
        }
        if (normalized >= 65.0) {
            return "warn";
        }
        return "bad";
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private double round(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }

    private String preview(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength) + "...";
    }

    private record SafeRequest(
            UUID projectId,
            String agentName,
            UUID modelVersionId,
            String environment,
            String scenarioPackageCode,
            String status,
            String reviewerId,
            OffsetDateTime start,
            OffsetDateTime end,
            UUID selectedClaimId,
            String query,
            int offset,
            int limit,
            String sort
    ) {
    }

    private record RunBundle(
            AgentOpsEvaluationRun run,
            List<AgentOpsEvidenceLink> links,
            List<AgentOpsEvidenceArtifact> artifacts,
            AgentOpsScorecard scorecard
    ) {
    }

    private record ClaimRecord(
            ClaimRowDto row,
            RunBundle bundle,
            AgentOpsEvidenceLink link,
            AgentOpsEvidenceArtifact artifact,
            Map<String, Object> metadata,
            Map<String, Object> artifactMetadata
    ) {
        private ClaimRecord withRow(ClaimRowDto nextRow) {
            return new ClaimRecord(nextRow, bundle, link, artifact, metadata, artifactMetadata);
        }
    }

    private record MetricSnapshot(
            int totalClaims,
            int supportedCount,
            int partialCount,
            int unsupportedCount,
            int contradictedCount,
            int unverifiedCount,
            double citationCoverage,
            double unsupportedClaimRate,
            double groundingAccuracy,
            double crossSourceConsistency,
            double totalScore,
            int problemCount,
            int waitingReviewCount,
            int staleSourceCount,
            double hallucinationRisk,
            double reviewBacklogRate
    ) {
    }
}
