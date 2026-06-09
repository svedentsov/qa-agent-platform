package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatch;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatchRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactBatchQualityReportDto;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ArtifactBatchQualityReportService {

    private static final String SOURCE_INVENTORY_STAGE = "SOURCE_INVENTORY";
    private static final String OPTION_PIPELINE_STAGE = "pipelineStage";
    private static final String STAGE_SOURCE_PREPARE = "SOURCE_PREPARE";
    private static final String STAGE_ARTIFACT_QUEUE = "ARTIFACT_QUEUE";
    private static final String STAGE_ARTIFACT_EXECUTION = "ARTIFACT_EXECUTION";
    private static final String STAGE_FINALIZE = "FINALIZE";
    private static final String STAGE_CANCELLED = "CANCELLED";
    private static final List<String> FINAL_BATCH_STATUSES = List.of(
            ArtifactDecompositionBatch.STATUS_COMPLETED,
            ArtifactDecompositionBatch.STATUS_NEEDS_REVIEW,
            ArtifactDecompositionBatch.STATUS_COMPLETED_WITH_ERRORS);
    private static final List<String> ACTIVE_RUN_STATUSES = List.of(
            ArtifactRun.STATUS_QUEUED,
            ArtifactRun.STATUS_RUNNING);
    private static final Map<String, String> REVIEW_REASON_LABELS = Map.of(
            "missing_required_fields", "Не заполнены обязательные поля",
            "source_coverage_gap", "Не хватает покрытия источниками",
            "source_conflict", "Есть конфликт с источником",
            "invalid_structure", "Нарушена структура артефакта",
            "manual_review_required", "Нужно ручное решение",
            "validation_issue", "Другие замечания проверок");
    private static final Map<String, Integer> SEVERITY_RANK = Map.of(
            ArtifactValidationResult.SEVERITY_CRITICAL, 4,
            ArtifactValidationResult.SEVERITY_HIGH, 3,
            ArtifactValidationResult.SEVERITY_MEDIUM, 2,
            ArtifactValidationResult.SEVERITY_LOW, 1);

    private final ArtifactDecompositionBatchRepository batchRepository;
    private final ArtifactDecompositionBatchRunRepository batchRunRepository;
    private final ArtifactRunRepository runRepository;
    private final ArtifactValidationResultRepository validationResultRepository;
    private final ArtifactRunEventRepository runEventRepository;
    private final ArtifactJsonMapper jsonMapper;

    public Mono<ArtifactBatchQualityReportDto> report(UUID batchId) {
        return batchRepository.findById(batchId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Artifact decomposition batch not found: " + batchId)))
                .flatMap(batch -> loadReportData(batch)
                        .flatMap(current -> previousBatch(batch)
                                .flatMap(previousBatch -> loadReportData(previousBatch).map(Optional::of))
                                .defaultIfEmpty(Optional.empty())
                                .map(previous -> toReport(current, previous))));
    }

    private Mono<BatchReportData> loadReportData(ArtifactDecompositionBatch batch) {
        UUID batchId = batch.getId();
        return batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)
                .collectList()
                .flatMap(items -> {
                    List<UUID> runIds = items.stream()
                            .map(ArtifactDecompositionBatchRun::getRunId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
                    Mono<List<ArtifactRun>> runs = Flux.fromIterable(runIds)
                            .flatMapSequential(runRepository::findById, 4)
                            .collectList();
                    Mono<List<ArtifactValidationResult>> results = Flux.fromIterable(runIds)
                            .concatMap(validationResultRepository::findByRunIdOrderByCreatedAtAsc)
                            .collectList();
                    Mono<List<String>> sourceWarnings = Flux.fromIterable(runIds)
                            .concatMap(runId -> runEventRepository.findByRunIdAndStageOrderByCreatedAtAsc(runId, SOURCE_INVENTORY_STAGE)
                                    .flatMapIterable(this::sourcePrepWarnings))
                            .distinct()
                            .collectList();
                    return Mono.zip(runs, results, sourceWarnings)
                            .map(tuple -> buildReportData(batch, items, tuple.getT1(), tuple.getT2(), tuple.getT3()));
                });
    }

    private Mono<ArtifactDecompositionBatch> previousBatch(ArtifactDecompositionBatch batch) {
        if (batch.getId() == null || batch.getSourcePageId() == null) {
            return Mono.empty();
        }
        if (batch.getCreatedAt() != null) {
            return batchRepository.findPreviousBySourcePageId(batch.getSourcePageId(), batch.getId(), batch.getCreatedAt());
        }
        return batchRepository.findRecentBySourcePageId(batch.getSourcePageId(), 2)
                .filter(candidate -> !Objects.equals(candidate.getId(), batch.getId()))
                .next();
    }

    private BatchReportData buildReportData(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRun> runs,
            List<ArtifactValidationResult> results,
            List<String> sourcePrepWarnings) {

        List<ArtifactBatchQualityReportDto.StatusCountDto> statusCounts = runs.stream()
                .collect(Collectors.groupingBy(run -> text(run.getStatus()), LinkedHashMap::new, Collectors.counting()))
                .entrySet().stream()
                .map(entry -> new ArtifactBatchQualityReportDto.StatusCountDto(entry.getKey(), entry.getValue()))
                .toList();
        double averageQualityScore = runs.stream()
                .map(ArtifactRun::getQualityScore)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0d);
        List<ArtifactBatchQualityReportDto.ValidatorIssueDto> topValidators = topValidators(results);
        List<ArtifactBatchQualityReportDto.TemplateIssueDto> topTemplates = topTemplates(items, runs, results);
        List<ArtifactBatchQualityReportDto.ReviewReasonDto> reviewReasons = reviewReasons(results);
        List<ArtifactBatchQualityReportDto.RunReviewReasonDto> runReasons = runReasons(items, runs, results);
        List<ArtifactBatchQualityReportDto.RecoveryIssueDto> recoveryIssues = recoveryIssues(items, runs);
        String stage = pipelineStage(batch, items, runs);
        return new BatchReportData(
                batch,
                items,
                runs,
                results,
                sourcePrepWarnings,
                statusCounts,
                averageQualityScore,
                topValidators,
                topTemplates,
                reviewReasons,
                runReasons,
                recoveryIssues,
                stage);
    }

    private ArtifactBatchQualityReportDto toReport(
            BatchReportData current,
            Optional<BatchReportData> previous) {

        ArtifactBatchQualityReportDto.QualityComparisonDto comparison = previous
                .map(previousData -> comparison(current, previousData))
                .orElse(null);
        String markdown = markdown(current, comparison);
        ArtifactDecompositionBatch batch = current.batch();
        return new ArtifactBatchQualityReportDto(
                batch.getId(),
                batch.getSourcePageId(),
                batch.getSourcePageTitle(),
                batch.getStatus(),
                current.stage(),
                batch.getTotalRuns(),
                batch.getPreviewReadyRuns(),
                batch.getNeedsReviewRuns(),
                batch.getFailedRuns(),
                current.averageQualityScore(),
                current.statusCounts(),
                current.topValidators(),
                current.topTemplates(),
                current.reviewReasons(),
                current.runReasons(),
                current.recoveryIssues(),
                current.sourcePrepWarnings(),
                comparison,
                markdown);
    }

    private List<ArtifactBatchQualityReportDto.ValidatorIssueDto> topValidators(List<ArtifactValidationResult> results) {
        Map<String, List<ArtifactValidationResult>> grouped = results.stream()
                .filter(result -> ArtifactValidationResult.STATUS_FAIL.equals(result.getStatus())
                        || ArtifactValidationResult.STATUS_WARN.equals(result.getStatus())
                        || ArtifactValidationResult.STATUS_ERROR.equals(result.getStatus()))
                .collect(Collectors.groupingBy(this::validatorGroupKey, LinkedHashMap::new, Collectors.toList()));
        return grouped.values().stream()
                .map(items -> {
                    ArtifactValidationResult first = items.get(0);
                    return new ArtifactBatchQualityReportDto.ValidatorIssueDto(
                            first.getValidatorKey(),
                            first.getStatus(),
                            first.getSeverity(),
                            items.size());
                })
                .sorted(Comparator.comparingLong(ArtifactBatchQualityReportDto.ValidatorIssueDto::count).reversed())
                .limit(10)
                .toList();
    }

    private List<ArtifactBatchQualityReportDto.TemplateIssueDto> topTemplates(
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRun> runs,
            List<ArtifactValidationResult> results) {

        Map<UUID, ArtifactDecompositionBatchRun> itemByRunId = items.stream()
                .filter(item -> item.getRunId() != null)
                .collect(Collectors.toMap(ArtifactDecompositionBatchRun::getRunId, item -> item, (left, right) -> left, LinkedHashMap::new));
        Map<UUID, ArtifactRun> runById = runs.stream()
                .filter(run -> run.getId() != null)
                .collect(Collectors.toMap(ArtifactRun::getId, run -> run, (left, right) -> left, LinkedHashMap::new));
        Map<UUID, List<ArtifactValidationResult>> byRun = results.stream()
                .collect(Collectors.groupingBy(ArtifactValidationResult::getRunId, LinkedHashMap::new, Collectors.toList()));
        List<ArtifactBatchQualityReportDto.TemplateIssueDto> report = new ArrayList<>();
        byRun.forEach((runId, runResults) -> {
            ArtifactDecompositionBatchRun item = itemByRunId.get(runId);
            ArtifactRun run = runById.get(runId);
            long blockingIssues = runResults.stream()
                    .filter(result -> ArtifactValidationResult.STATUS_FAIL.equals(result.getStatus()))
                    .filter(result -> Boolean.TRUE.equals(result.getBlocking()))
                    .count();
            long warnings = runResults.stream()
                    .filter(result -> ArtifactValidationResult.STATUS_WARN.equals(result.getStatus()))
                    .count();
            if (blockingIssues == 0 && warnings == 0) {
                return;
            }
            report.add(new ArtifactBatchQualityReportDto.TemplateIssueDto(
                    item == null ? "" : text(item.getTemplateKey()),
                    run == null ? item == null ? "" : text(item.getArtifactType()) : text(run.getArtifactType()),
                    run == null ? item == null ? "" : text(item.getStatus()) : text(run.getStatus()),
                    blockingIssues,
                    warnings));
        });
        return report.stream()
                .sorted(Comparator
                        .comparingLong(ArtifactBatchQualityReportDto.TemplateIssueDto::blockingIssues).reversed()
                        .thenComparing(Comparator.comparingLong(ArtifactBatchQualityReportDto.TemplateIssueDto::warnings).reversed()))
                .limit(10)
                .toList();
    }

    private List<ArtifactBatchQualityReportDto.RecoveryIssueDto> recoveryIssues(
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRun> runs) {

        Map<UUID, ArtifactDecompositionBatchRun> itemByRunId = items.stream()
                .filter(item -> item.getRunId() != null)
                .collect(Collectors.toMap(ArtifactDecompositionBatchRun::getRunId, item -> item, (left, right) -> left, LinkedHashMap::new));
        return runs.stream()
                .filter(run -> run.getId() != null)
                .filter(run -> text(run.getErrorMessage()).toLowerCase().contains("stale artifact run recovered"))
                .map(run -> {
                    ArtifactDecompositionBatchRun item = itemByRunId.get(run.getId());
                    return new ArtifactBatchQualityReportDto.RecoveryIssueDto(
                            run.getId(),
                            item == null ? "" : text(item.getTemplateKey()),
                            run.getArtifactType() == null ? item == null ? "" : text(item.getArtifactType()) : text(run.getArtifactType()),
                            text(run.getStatus()),
                            text(run.getErrorMessage()));
                })
                .toList();
    }

    private List<ArtifactBatchQualityReportDto.ReviewReasonDto> reviewReasons(List<ArtifactValidationResult> results) {
        Map<String, List<ArtifactValidationResult>> grouped = results.stream()
                .filter(this::isReviewIssue)
                .collect(Collectors.groupingBy(this::reviewReasonKey, LinkedHashMap::new, Collectors.toList()));
        return grouped.entrySet().stream()
                .map(entry -> {
                    List<ArtifactValidationResult> items = entry.getValue();
                    String severity = items.stream()
                            .map(ArtifactValidationResult::getSeverity)
                            .max(Comparator.comparingInt(this::severityRank))
                            .orElse(ArtifactValidationResult.SEVERITY_LOW);
                    List<String> validatorKeys = items.stream()
                            .map(ArtifactValidationResult::getValidatorKey)
                            .filter(value -> value != null && !value.isBlank())
                            .distinct()
                            .toList();
                    return new ArtifactBatchQualityReportDto.ReviewReasonDto(
                            entry.getKey(),
                            REVIEW_REASON_LABELS.getOrDefault(entry.getKey(), entry.getKey()),
                            severity,
                            items.size(),
                            validatorKeys);
                })
                .sorted(Comparator
                        .comparingLong(ArtifactBatchQualityReportDto.ReviewReasonDto::count).reversed()
                        .thenComparing((left, right) -> Integer.compare(severityRank(right.severity()), severityRank(left.severity()))))
                .toList();
    }

    private List<ArtifactBatchQualityReportDto.RunReviewReasonDto> runReasons(
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRun> runs,
            List<ArtifactValidationResult> results) {

        Map<UUID, ArtifactDecompositionBatchRun> itemByRunId = items.stream()
                .filter(item -> item.getRunId() != null)
                .collect(Collectors.toMap(ArtifactDecompositionBatchRun::getRunId, item -> item, (left, right) -> left, LinkedHashMap::new));
        Map<UUID, ArtifactRun> runById = runs.stream()
                .filter(run -> run.getId() != null)
                .collect(Collectors.toMap(ArtifactRun::getId, run -> run, (left, right) -> left, LinkedHashMap::new));
        Map<UUID, LinkedHashSet<String>> reasonsByRun = new LinkedHashMap<>();
        results.stream()
                .filter(this::isReviewIssue)
                .forEach(result -> reasonsByRun
                        .computeIfAbsent(result.getRunId(), ignored -> new LinkedHashSet<>())
                        .add(reviewReasonKey(result)));
        return reasonsByRun.entrySet().stream()
                .map(entry -> {
                    ArtifactDecompositionBatchRun item = itemByRunId.get(entry.getKey());
                    ArtifactRun run = runById.get(entry.getKey());
                    return new ArtifactBatchQualityReportDto.RunReviewReasonDto(
                            entry.getKey(),
                            item == null ? "" : text(item.getTemplateKey()),
                            run == null ? item == null ? "" : text(item.getArtifactType()) : text(run.getArtifactType()),
                            new ArrayList<>(entry.getValue()));
                })
                .toList();
    }

    private boolean isReviewIssue(ArtifactValidationResult result) {
        if (result == null || isPublishGate(result)) {
            return false;
        }
        return ArtifactValidationResult.STATUS_FAIL.equals(result.getStatus())
                || ArtifactValidationResult.STATUS_ERROR.equals(result.getStatus())
                || (ArtifactValidationResult.STATUS_WARN.equals(result.getStatus())
                && Boolean.TRUE.equals(result.getBlocking()));
    }

    private boolean isPublishGate(ArtifactValidationResult result) {
        String key = text(result == null ? null : result.getValidatorKey()).toLowerCase();
        return key.contains("publish-policy");
    }

    private String reviewReasonKey(ArtifactValidationResult result) {
        String validatorKey = text(result == null ? null : result.getValidatorKey()).toLowerCase();
        if (validatorKey.contains("required-fields")) {
            return "missing_required_fields";
        }
        if (validatorKey.contains("source-coverage")
                || validatorKey.contains("citation-coverage")
                || validatorKey.contains("unsupported-facts")) {
            return "source_coverage_gap";
        }
        if (validatorKey.contains("conflict-with-source") || validatorKey.contains("grounded-citation")) {
            return "source_conflict";
        }
        if (validatorKey.contains("format")
                || validatorKey.contains("contract")
                || validatorKey.contains("structure")
                || validatorKey.contains("order")) {
            return "invalid_structure";
        }
        if (validatorKey.contains("open-questions")
                || validatorKey.contains("manual")
                || validatorKey.contains("review")) {
            return "manual_review_required";
        }
        return "validation_issue";
    }

    private int severityRank(String severity) {
        return SEVERITY_RANK.getOrDefault(text(severity), 0);
    }

    private List<String> sourcePrepWarnings(ArtifactRunEvent event) {
        Map<String, Object> payload = jsonMapper.toMap(event.getPayloadJson());
        Object rawWarnings = payload.get("warnings");
        if (!(rawWarnings instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .filter(value -> !value.isBlank())
                .toList();
    }

    private ArtifactBatchQualityReportDto.QualityComparisonDto comparison(
            BatchReportData current,
            BatchReportData previous) {

        ArtifactDecompositionBatch currentBatch = current.batch();
        ArtifactDecompositionBatch previousBatch = previous.batch();
        List<String> currentValidatorKeys = validatorKeys(current.topValidators());
        List<String> previousValidatorKeys = validatorKeys(previous.topValidators());
        Set<String> previousKeySet = new LinkedHashSet<>(previousValidatorKeys);
        Set<String> currentKeySet = new LinkedHashSet<>(currentValidatorKeys);
        List<String> newTopValidators = currentValidatorKeys.stream()
                .filter(key -> !previousKeySet.contains(key))
                .toList();
        List<String> resolvedTopValidators = previousValidatorKeys.stream()
                .filter(key -> !currentKeySet.contains(key))
                .toList();
        return new ArtifactBatchQualityReportDto.QualityComparisonDto(
                previousBatch.getId(),
                previousBatch.getCreatedAt(),
                previousBatch.getStatus(),
                previous.stage(),
                previousBatch.getTotalRuns(),
                previousBatch.getPreviewReadyRuns(),
                previousBatch.getNeedsReviewRuns(),
                previousBatch.getFailedRuns(),
                previous.averageQualityScore(),
                integerDelta(currentBatch.getPreviewReadyRuns(), previousBatch.getPreviewReadyRuns()),
                integerDelta(currentBatch.getNeedsReviewRuns(), previousBatch.getNeedsReviewRuns()),
                integerDelta(currentBatch.getFailedRuns(), previousBatch.getFailedRuns()),
                scoreDelta(current.averageQualityScore(), previous.averageQualityScore()),
                newTopValidators,
                resolvedTopValidators);
    }

    private List<String> validatorKeys(List<ArtifactBatchQualityReportDto.ValidatorIssueDto> validators) {
        return validators.stream()
                .map(ArtifactBatchQualityReportDto.ValidatorIssueDto::validatorKey)
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .toList();
    }

    private int integerDelta(Integer current, Integer previous) {
        return (current == null ? 0 : current) - (previous == null ? 0 : previous);
    }

    private double scoreDelta(Double current, Double previous) {
        double delta = (current == null ? 0.0d : current) - (previous == null ? 0.0d : previous);
        return Math.round(delta * 1000.0d) / 1000.0d;
    }

    private String markdown(
            BatchReportData data,
            ArtifactBatchQualityReportDto.QualityComparisonDto comparison) {

        StringBuilder builder = new StringBuilder();
        ArtifactDecompositionBatch batch = data.batch();
        builder.append("# Artifact batch quality report\n\n");
        builder.append("- Batch: `").append(batch.getId()).append("`\n");
        builder.append("- Source: ").append(text(batch.getSourcePageTitle())).append("\n");
        builder.append("- Status: ").append(text(batch.getStatus())).append(" / ").append(text(data.stage())).append("\n");
        builder.append("- Runs: ").append(data.runs().size()).append("\n");
        builder.append("- Average quality score: ").append(data.averageQualityScore()).append("\n\n");
        builder.append("## Top validators\n\n");
        if (data.topValidators().isEmpty()) {
            builder.append("No blocking or warning validators.\n\n");
        } else {
            data.topValidators().forEach(item -> builder
                    .append("- ").append(item.validatorKey())
                    .append(": ").append(item.count())
                    .append(" (").append(item.status()).append(", ").append(item.severity()).append(")\n"));
            builder.append('\n');
        }
        builder.append("## Top templates\n\n");
        if (data.topTemplates().isEmpty()) {
            builder.append("No template-level issues.\n\n");
        } else {
            data.topTemplates().forEach(item -> builder
                    .append("- ").append(item.templateKey())
                    .append(" / ").append(item.artifactType())
                    .append(": blocking=").append(item.blockingIssues())
                    .append(", warnings=").append(item.warnings())
                    .append(", status=").append(item.status()).append('\n'));
            builder.append('\n');
        }
        builder.append("## Review reasons\n\n");
        if (data.reviewReasons().isEmpty()) {
            builder.append("No review reasons.\n\n");
        } else {
            data.reviewReasons().forEach(item -> builder
                    .append("- ").append(item.label())
                    .append(" (`").append(item.reasonKey()).append("`): ")
                    .append(item.count())
                    .append(" (").append(item.severity()).append(")")
                    .append(item.validatorKeys().isEmpty() ? "" : ", validators=" + String.join(", ", item.validatorKeys()))
                    .append('\n'));
            builder.append('\n');
        }
        builder.append("## Previous batch comparison\n\n");
        if (comparison == null) {
            builder.append("No previous batch for this source page.\n\n");
        } else {
            builder.append("- Previous batch: `").append(comparison.previousBatchId()).append("`\n");
            builder.append("- Previous status: ").append(text(comparison.previousStatus()))
                    .append(" / ").append(text(comparison.previousStage())).append('\n');
            builder.append("- PREVIEW_READY delta: ").append(formatSigned(comparison.previewReadyDelta())).append('\n');
            builder.append("- NEEDS_REVIEW delta: ").append(formatSigned(comparison.needsReviewDelta())).append('\n');
            builder.append("- FAILED delta: ").append(formatSigned(comparison.failedDelta())).append('\n');
            builder.append("- Average score delta: ").append(formatSigned(comparison.averageQualityScoreDelta())).append("\n");
            if (!comparison.newTopValidators().isEmpty()) {
                builder.append("- New top validators: ").append(String.join(", ", comparison.newTopValidators())).append('\n');
            }
            if (!comparison.resolvedTopValidators().isEmpty()) {
                builder.append("- Resolved top validators: ").append(String.join(", ", comparison.resolvedTopValidators())).append('\n');
            }
            builder.append('\n');
        }
        builder.append("## Stuck recovery\n\n");
        if (data.recoveryIssues().isEmpty()) {
            builder.append("No stale run recovery events.\n\n");
        } else {
            data.recoveryIssues().forEach(item -> builder
                    .append("- ").append(item.templateKey())
                    .append(" / ").append(item.artifactType())
                    .append(": status=").append(item.status())
                    .append(", run=`").append(item.runId()).append("`")
                    .append(", reason=").append(item.errorMessage()).append('\n'));
            builder.append('\n');
        }
        builder.append("## Source prep warnings\n\n");
        if (data.sourcePrepWarnings().isEmpty()) {
            builder.append("No source prep warnings.\n");
        } else {
            data.sourcePrepWarnings().forEach(warning -> builder.append("- ").append(warning).append('\n'));
        }
        return builder.toString();
    }

    private String formatSigned(Number value) {
        if (value == null) {
            return "0";
        }
        double numeric = value.doubleValue();
        if (numeric > 0.0d) {
            return "+" + value;
        }
        return String.valueOf(value);
    }

    private String validatorGroupKey(ArtifactValidationResult result) {
        return text(result.getValidatorKey()) + "|" + text(result.getStatus()) + "|" + text(result.getSeverity());
    }

    private String text(String value) {
        return value == null ? "" : value;
    }

    private String pipelineStage(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRun> runs) {

        String status = text(batch == null ? null : batch.getStatus());
        if (ArtifactDecompositionBatch.STATUS_CANCELLED.equals(status)) {
            return STAGE_CANCELLED;
        }
        if (FINAL_BATCH_STATUSES.contains(status)) {
            return STAGE_FINALIZE;
        }
        List<ArtifactDecompositionBatchRun> safeItems = items == null ? List.of() : items;
        if (!safeItems.isEmpty() && safeItems.stream().allMatch(item -> item.getRunId() == null)) {
            return batch != null && batch.getDecompositionRunId() != null
                    ? STAGE_ARTIFACT_QUEUE
                    : STAGE_SOURCE_PREPARE;
        }
        List<ArtifactRun> safeRuns = runs == null ? List.of() : runs;
        if (safeItems.stream().anyMatch(item -> item.getRunId() != null)
                || safeRuns.stream().anyMatch(run -> ACTIVE_RUN_STATUSES.contains(text(run.getStatus())))) {
            return STAGE_ARTIFACT_EXECUTION;
        }
        Object stage = batch == null ? null : jsonMapper.toMap(batch.getOptionsJson()).get(OPTION_PIPELINE_STAGE);
        return stage == null || String.valueOf(stage).isBlank() ? STAGE_SOURCE_PREPARE : String.valueOf(stage);
    }

    private record BatchReportData(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRun> runs,
            List<ArtifactValidationResult> results,
            List<String> sourcePrepWarnings,
            List<ArtifactBatchQualityReportDto.StatusCountDto> statusCounts,
            Double averageQualityScore,
            List<ArtifactBatchQualityReportDto.ValidatorIssueDto> topValidators,
            List<ArtifactBatchQualityReportDto.TemplateIssueDto> topTemplates,
            List<ArtifactBatchQualityReportDto.ReviewReasonDto> reviewReasons,
            List<ArtifactBatchQualityReportDto.RunReviewReasonDto> runReasons,
            List<ArtifactBatchQualityReportDto.RecoveryIssueDto> recoveryIssues,
            String stage
    ) {
    }
}
