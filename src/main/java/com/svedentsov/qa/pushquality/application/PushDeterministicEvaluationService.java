package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationFactWriter;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationProjectionReader;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageHandler;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RecipientLeakProbe;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.ContentMeasurements;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchSemanticContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusAnalysis;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ReferenceEvidence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.THRESHOLD_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.REMEDIATION_VERSION;

/**
 * Full deterministic row evaluation. Raw recipient identifiers exist only inside
 * the parser callback and the redacted in-memory leak probe.
 */
@Service
public final class PushDeterministicEvaluationService
        implements PushEvaluationStageHandler {

    private static final int PERSIST_BATCH_SIZE = 500;
    private static final Duration CHECKPOINT_INTERVAL = Duration.ofSeconds(30);
    private static final long CHECKPOINT_INTERVAL_NANOS =
            CHECKPOINT_INTERVAL.toNanos();
    public static final String EXACT_DUPLICATE_RULE = "EXACT_CONTENT_DUPLICATE";
    public static final String DUPLICATE_RECIPIENT_RULE = "DUPLICATE_RECIPIENT";

    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final PushEvaluationContextReader contexts;
    private final PushEvaluationFactWriter facts;
    private final PushEvaluationProjectionReader projections;
    private final PushRecipientHasher recipientHasher;
    private final PushDeterministicRuleEngine ruleEngine;
    private final PushEvaluationAggregator aggregator;
    private final PushRowSemanticRuntimeService semanticRuntime;
    private final PushReferenceSnapshotPort referenceSnapshots;
    private final PushReferenceEvaluationEngine referenceEngine;
    private final PushExactDuplicateAnalyzer duplicateAnalyzer =
            new PushExactDuplicateAnalyzer();

    @Autowired
    public PushDeterministicEvaluationService(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationContextReader contexts,
            PushEvaluationFactWriter facts,
            PushEvaluationProjectionReader projections,
            PushRecipientHasher recipientHasher,
            PushDeterministicRuleEngine ruleEngine,
            PushEvaluationAggregator aggregator,
            PushRowSemanticRuntimeService semanticRuntime,
            PushReferenceSnapshotPort referenceSnapshots,
            PushReferenceEvaluationEngine referenceEngine
    ) {
        this.artifacts = artifacts;
        this.parser = parser;
        this.contexts = contexts;
        this.facts = facts;
        this.projections = projections;
        this.recipientHasher = recipientHasher;
        this.ruleEngine = ruleEngine;
        this.aggregator = aggregator;
        this.semanticRuntime = semanticRuntime;
        this.referenceSnapshots = referenceSnapshots;
        this.referenceEngine = referenceEngine;
    }

    public PushDeterministicEvaluationService(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationRepositoryPort repository,
            PushRecipientHasher recipientHasher,
            PushDeterministicRuleEngine ruleEngine,
            PushEvaluationAggregator aggregator,
            PushRowSemanticRuntimeService semanticRuntime,
            PushReferenceSnapshotPort referenceSnapshots,
            PushReferenceEvaluationEngine referenceEngine
    ) {
        this(
                artifacts,
                parser,
                repository,
                repository,
                repository,
                recipientHasher,
                ruleEngine,
                aggregator,
                semanticRuntime,
                referenceSnapshots,
                referenceEngine
        );
    }

    public PushDeterministicEvaluationService(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationRepositoryPort repository,
            PushRecipientHasher recipientHasher,
            PushDeterministicRuleEngine ruleEngine,
            PushEvaluationAggregator aggregator,
            PushRowSemanticRuntimeService semanticRuntime
    ) {
        this(
                artifacts,
                parser,
                repository,
                recipientHasher,
                ruleEngine,
                aggregator,
                semanticRuntime,
                PushReferenceSnapshotPort.noop(),
                new PushReferenceEvaluationEngine()
        );
    }

    @Override
    public RunStatus stage() {
        return RunStatus.EVALUATING;
    }

    @Override
    public Mono<StageOutcome> process(ClaimedJob job) {
        if (job.runStatus() != RunStatus.EVALUATING) {
            return Mono.error(new StageFailure("EVALUATION_STAGE_MISMATCH", false));
        }
        return Mono.zip(
                        contexts.loadEvaluationContext(job.projectId(), job.runId())
                                .switchIfEmpty(Mono.error(new StageFailure(
                                        "EVALUATION_CONTEXT_NOT_FOUND",
                                        false
                                ))),
                        contexts.loadCorpusRows(job.projectId(), job.runId()),
                        loadPersistedFindingCounts(job),
                        referenceSnapshots.findBoundToRun(
                                        job.projectId(),
                                        job.runId()
                                )
                                .map(Optional::of)
                                .defaultIfEmpty(Optional.empty())
                )
                .flatMap(tuple -> {
                    EvaluationContext context = tuple.getT1();
                    List<CorpusRow> corpus = tuple.getT2();
                    Map<String, Long> persistedFindingCounts =
                            tuple.getT3();
                    Optional<BoundReferenceSnapshot> referenceSnapshot =
                            tuple.getT4();
                    if (corpus.size() != context.expectedRows()) {
                        return Mono.error(new StageFailure(
                                "EVALUATION_CORPUS_INCOMPLETE",
                                false
                        ));
                    }
                    CorpusAnalysis analysis = duplicateAnalyzer.analyze(corpus);
                    return loadSelectedContent(job, context)
                            .flatMap(selected -> evaluate(
                                    job,
                                    context,
                                    corpus,
                                    analysis,
                                    persistedFindingCounts,
                                    referenceSnapshot,
                                    selected
                            ));
                })
                .onErrorMap(
                        PushCsvContractException.class,
                        error -> new StageFailure(error.code(), false)
                )
                .onErrorMap(
                        error -> !(error instanceof StageFailure),
                        error -> new StageFailure(
                                "DETERMINISTIC_EVALUATION_FAILED",
                                true
                        )
                );
    }

    private Mono<StageOutcome> evaluate(
            ClaimedJob job,
            EvaluationContext context,
            List<CorpusRow> corpus,
            CorpusAnalysis analysis,
            Map<String, Long> persistedFindingCounts,
            Optional<BoundReferenceSnapshot> referenceSnapshot,
            Optional<NormalizedContent> selectedContent
    ) {
        try {
            requireCheckpointWithinRun(job, context.expectedRows());
        } catch (Exception error) {
            return Mono.error(error);
        }
        Map<UUID, CorpusRow> corpusByRow = new HashMap<>();
        corpus.forEach(row -> corpusByRow.put(row.rowId(), row));
        Map<UUID, RowDuplicateSignal> signalsByRow = new HashMap<>();
        analysis.rowSignals().forEach(signal -> signalsByRow.put(
                signal.rowId(),
                signal
        ));
        Map<String, Long> findingCounts = normalizedFindingCounts(
                persistedFindingCounts
        );
        PushSemanticPlanningBudget semanticBudget =
                PushSemanticPlanningBudget.startAt(context.startedAt());
        AtomicBoolean correctionApplied = new AtomicBoolean(
                correctionCoveredByCheckpoint(job, context)
        );
        AtomicLong parsed = new AtomicLong();
        Flux<EvaluatedRow> evaluated = parser.rows(
                        artifacts.streamSource(
                                context.projectId(),
                                context.runId(),
                                DefaultDataBufferFactory.sharedInstance
                        ),
                        context.columnMapping()
                )
                .doOnNext(ignored -> parsed.incrementAndGet())
                .filter(row -> row.rowNumber()
                        > job.checkpointRowNumber())
                .map(row -> evaluateRow(
                        context,
                        row,
                        requireCorpusRow(context, row, corpusByRow),
                        requireSignal(context, row, signalsByRow),
                        findingCounts,
                        referenceSnapshot,
                        selectedContent,
                        correctionApplied
                ));
        Mono<Void> persistence = semanticEnabled(context)
                ? evaluated.concatMap(row -> persistSemantic(
                                job,
                                context,
                                row,
                                semanticBudget
                        ), 1)
                        .then()
                : evaluated
                        .map(EvaluatedRow::evaluation)
                        .bufferTimeout(
                                PERSIST_BATCH_SIZE,
                                CHECKPOINT_INTERVAL
                        )
                        .concatMap(batch -> facts.persistEvaluations(
                                job,
                                context,
                                List.copyOf(batch)
                        ), 1)
                        .then();
        return persistence
                .then(Mono.defer(() -> Mono.zip(
                        projections.countCompletedEvaluations(
                                context.projectId(),
                                context.runId()
                        ),
                        projections.countPartialEvaluations(
                                context.projectId(),
                                context.runId()
                        )
                )))
                .flatMap(counts -> outcome(
                        context,
                        analysis,
                        findingCounts,
                        referenceSnapshot,
                        correctionApplied.get(),
                        parsed.get(),
                        counts.getT1(),
                        counts.getT2()
                ));
    }

    private EvaluatedRow evaluateRow(
            EvaluationContext context,
            CsvRow sourceRow,
            CorpusRow corpusRow,
            RowDuplicateSignal duplicateSignal,
            Map<String, Long> findingCounts,
            Optional<BoundReferenceSnapshot> referenceSnapshot,
            Optional<NormalizedContent> selectedContent,
            AtomicBoolean correctionApplied
    ) {
        int rowNumber = Math.toIntExact(sourceRow.rowNumber());
        NormalizedContent content = new NormalizedContent(
                Normalizer.normalize(sourceRow.title(), Normalizer.Form.NFC),
                Normalizer.normalize(sourceRow.description(), Normalizer.Form.NFC)
        );
        String userIdHmac = recipientHasher.hash(
                context.projectId(),
                sourceRow.userId()
        );
        UUID originRowId = PushStableIds.forRunRow(
                context.rootRunId(),
                rowNumber,
                "origin"
        );
        UUID contentRevisionId = PushStableIds.forRunRow(
                context.rootRunId(),
                rowNumber,
                "content-revision"
        );
        SelectedCorrection correction = context.selectedCorrection();
        if (correction != null && correction.rowNumber() == rowNumber) {
            UUID sourceRowId = PushStableIds.forRunRow(
                    correction.parentRunId(),
                    rowNumber,
                    "row"
            );
            if (!originRowId.equals(correction.originRowId())
                    || !sourceRowId.equals(correction.sourceRowId())
                    || !userIdHmac.equals(correction.userIdHmac())
                    || selectedContent.isEmpty()) {
                throw new StageFailure(
                        "CORRECTED_RUN_SOURCE_BINDING_MISMATCH",
                        false
                );
            }
            content = selectedContent.orElseThrow();
            contentRevisionId = correction.contentRevisionId();
            correctionApplied.set(true);
        }
        String contentHash = PushContentFingerprints.normalizedContentHash(content);
        if (!corpusRow.userIdHmac().equals(userIdHmac)
                || !corpusRow.contentHash().equals(contentHash)
                || corpusRow.rowNumber() != rowNumber) {
            throw new StageFailure("EVALUATION_SOURCE_SNAPSHOT_MISMATCH", false);
        }
        if (correction != null
                && correction.rowNumber() == rowNumber
                && !contentHash.equals(correction.contentHash())) {
            throw new StageFailure(
                    "CORRECTED_RUN_CONTENT_SNAPSHOT_MISMATCH",
                    false
            );
        }
        RuleContext ruleContext = new RuleContext(
                context.projectId(),
                context.runId(),
                corpusRow.rowId(),
                originRowId,
                rowNumber,
                userIdHmac,
                content,
                context.providerLimits(),
                new RecipientLeakProbe(sourceRow.userId())
        );
        List<RuleFinding> findings = new ArrayList<>(
                ruleEngine.evaluate(ruleContext)
        );
        findings.addAll(duplicateFindings(context, duplicateSignal));
        PushReferenceEvaluationEngine.EvaluationResult reference =
                referenceSnapshot.isPresent()
                        ? referenceEngine.evaluate(
                                referenceSnapshot.orElseThrow(),
                                content
                        )
                        : PushReferenceEvaluationEngine
                        .EvaluationResult.empty();
        findings.addAll(reference.findings());
        findings.forEach(finding -> findingCounts.merge(
                finding.severity().name() + "|" + evaluatorGroup(
                        finding.ruleCode()
                ),
                1L,
                Long::sum
        ));
        var decision = aggregator.aggregateRow(new RowInput(
                corpusRow.rowId(),
                findings,
                PushSoftDimensionCalculator.calculate(
                        content,
                        context.providerLimits(),
                        findings
                ),
                false
        ));
        String fingerprint = PushContentFingerprints.evaluationCacheKey(
                context.projectId(),
                contentHash,
                context.configFingerprint(),
                "DETERMINISTIC_ROW",
                Map.of(
                        "ROW_ID", corpusRow.rowId().toString(),
                        "RULE_SET", ruleEngine.ruleSetVersion(),
                        "DUPLICATE_ANALYSIS", duplicateAnalyzer.VERSION,
                        "SCORE_DEFINITION", SCORE_DEFINITION_VERSION,
                        "THRESHOLDS", THRESHOLD_VERSION,
                        "HARD_GATE_POLICY", HARD_GATE_POLICY_VERSION,
                        "REMEDIATION_POLICY", REMEDIATION_VERSION,
                        "REFERENCE_SNAPSHOT",
                        referenceSnapshot
                                .map(value -> value.snapshot().payloadHash())
                                .orElse("NONE")
                )
        );
        PersistedRowEvaluation evaluation = new PersistedRowEvaluation(
                corpusRow.rowId(),
                originRowId,
                contentRevisionId,
                PushStableIds.forRunRow(
                        context.runId(),
                        rowNumber,
                        "row-evaluation"
                ),
                rowNumber,
                userIdHmac,
                contentHash,
                fingerprint,
                findings,
                decision,
                duplicateSignal,
                ContentMeasurements.measure(
                        content,
                        context.providerLimits()
                ),
                context.startedAt()
        );
        return new EvaluatedRow(
                evaluation,
                content,
                reference.referenceEvidence()
        );
    }

    private boolean semanticEnabled(EvaluationContext context) {
        return context.batchSemantic() != null
                && context.batchSemantic().versions().available();
    }

    private Mono<Void> persistSemantic(
            ClaimedJob job,
            EvaluationContext context,
            EvaluatedRow evaluated,
            PushSemanticPlanningBudget budget
    ) {
        PersistedRowEvaluation evaluation = evaluated.evaluation();
        BatchSemanticContext semantic = context.batchSemantic();
        var versions = semantic.versions();
        PushSemanticEvaluationRequest request =
                new PushSemanticEvaluationRequest(
                        context.projectId(),
                        context.runId(),
                        evaluation.rowId(),
                        evaluation.rowEvaluationId(),
                        evaluation.contentRevisionId(),
                        evaluation.contentHash(),
                        context.profileVersion(),
                        context.configFingerprint(),
                        versions.promptVersion(),
                        versions.rubricVersion(),
                        versions.modelCapabilityProfileVersion(),
                        versions.modelFingerprint(),
                        versions.recommendationPolicyVersion(),
                        semantic.approvalId(),
                        semantic.campaignType(),
                        semantic.locale(),
                        semantic.platformProfileVersion(),
                        semantic.retentionDeadline(),
                        semantic.cachePolicy(),
                        PushSemanticBatchAccess.EvaluationSubjectType
                                .BATCH_RUN,
                        context.runId(),
                        semantic.profileRuntime()
                );
        return facts.persistEvaluationDraft(
                        job,
                        context,
                        evaluation
                )
                .then(Mono.defer(() -> semanticRuntime.evaluate(
                        request,
                        evaluated.content(),
                        evaluation.findings(),
                        evaluated.referenceEvidence(),
                        budget
                )))
                .flatMap(completion -> {
                    PersistedRowEvaluation scored =
                            PushProfileRowScoring.apply(
                                    aggregator,
                                    evaluation,
                                    completion,
                                    semantic.profileRuntime()
                            );
                    return facts.completeSemanticEvaluation(
                            job,
                            context,
                            scored,
                            completion
                    );
                });
    }

    private record EvaluatedRow(
            PersistedRowEvaluation evaluation,
            NormalizedContent content,
            List<ReferenceEvidence> referenceEvidence
    ) {

        private EvaluatedRow {
            referenceEvidence = List.copyOf(referenceEvidence);
        }
    }

    private Mono<Optional<NormalizedContent>> loadSelectedContent(
            ClaimedJob job,
            EvaluationContext context
    ) {
        SelectedCorrection correction = context.selectedCorrection();
        if (correction == null) {
            return Mono.just(Optional.empty());
        }
        if (correctionCoveredByCheckpoint(job, context)) {
            return verifyPersistedCorrection(context);
        }
        return artifacts.readContentRevision(
                        context.projectId(),
                        context.runId(),
                        correction.encryptedArtifactLocator()
                )
                .map(Optional::of);
    }

    private Mono<Optional<NormalizedContent>> verifyPersistedCorrection(
            EvaluationContext context
    ) {
        return Mono.defer(() -> {
                    Mono<Boolean> verification =
                            contexts.verifyPersistedCorrection(context);
                    return verification == null
                            ? Mono.just(false)
                            : verification;
                })
                .flatMap(matches -> matches
                        ? Mono.just(Optional.empty())
                        : Mono.error(new StageFailure(
                                "CORRECTED_RUN_CHECKPOINT_BINDING_MISMATCH",
                                false
                        )));
    }

    private List<RuleFinding> duplicateFindings(
            EvaluationContext context,
            RowDuplicateSignal signal
    ) {
        List<RuleFinding> findings = new ArrayList<>(2);
        if (signal.exactDuplicate()) {
            findings.add(new RuleFinding(
                    EXACT_DUPLICATE_RULE,
                    PushExactDuplicateAnalyzer.VERSION,
                    Severity.MEDIUM,
                    false,
                    false,
                    List.of(new RuleEvidence(
                            ContentField.ROW,
                            0,
                            0,
                            signal.exactContentGroupFingerprint()
                    )),
                    null,
                    Map.of(
                            "groupFingerprint",
                            signal.exactContentGroupFingerprint(),
                            "groupSize",
                            signal.exactContentGroupSize(),
                            "analysisVersion",
                            PushExactDuplicateAnalyzer.VERSION
                    )
            ));
        }
        if (signal.duplicateRecipient()) {
            boolean hardGate = context.duplicateRecipientHardGate();
            findings.add(new RuleFinding(
                    DUPLICATE_RECIPIENT_RULE,
                    PushExactDuplicateAnalyzer.VERSION,
                    hardGate ? Severity.CRITICAL : Severity.MEDIUM,
                    hardGate,
                    false,
                    List.of(new RuleEvidence(
                            ContentField.ROW,
                            0,
                            0,
                            signal.recipientGroupFingerprint()
                    )),
                    null,
                    Map.of(
                            "groupFingerprint",
                            signal.recipientGroupFingerprint(),
                            "groupSize",
                            signal.recipientGroupSize(),
                            "policy",
                            hardGate
                                    ? "ONE_ROW_PER_RECIPIENT"
                                    : "ALLOW_MULTIPLE",
                            "analysisVersion",
                            PushExactDuplicateAnalyzer.VERSION
                    )
            ));
        }
        return List.copyOf(findings);
    }

    private static String evaluatorGroup(String ruleCode) {
        if (PushUnresolvedPlaceholderRule.CODE.equals(ruleCode)) {
            return "PLACEHOLDER";
        }
        if (PushUnicodeIntegrityRule.CODE.equals(ruleCode)) {
            return "UNICODE";
        }
        if (PushProviderHardLimitRule.CODE.equals(ruleCode)
                || PushProviderSafeZoneRule.CODE.equals(ruleCode)) {
            return "PROVIDER_LIMIT";
        }
        if (PushRecipientIdLeakageRule.CODE.equals(ruleCode)) {
            return "RECIPIENT_ID";
        }
        if (PushConfirmedPiiRule.CODE.equals(ruleCode)
                || PushPiiCandidateRule.CODE.equals(ruleCode)
                || PushSecretExposureRule.CODE.equals(ruleCode)) {
            return "PRIVACY";
        }
        if (EXACT_DUPLICATE_RULE.equals(ruleCode)
                || DUPLICATE_RECIPIENT_RULE.equals(ruleCode)) {
            return "DUPLICATE";
        }
        return "OTHER";
    }

    private Mono<Map<String, Long>> loadPersistedFindingCounts(
            ClaimedJob job
    ) {
        if (job.checkpointRowNumber() == 0) {
            return Mono.just(Map.of());
        }
        return Mono.defer(() -> {
            Mono<Map<String, Long>> counts =
                    projections.loadFindingCounts(
                            job.projectId(),
                            job.runId()
                    );
            return counts == null ? Mono.just(Map.of()) : counts;
        });
    }

    private static Map<String, Long> normalizedFindingCounts(
            Map<String, Long> persisted
    ) {
        Map<String, Long> result = new LinkedHashMap<>();
        (persisted == null ? Map.<String, Long>of() : persisted)
                .forEach((key, count) -> {
                    if (key == null || count == null || count <= 0) {
                        return;
                    }
                    String[] components = key.split("\\|", -1);
                    if (components.length != 2) {
                        return;
                    }
                    result.merge(
                            components[0] + "|" + evaluatorGroup(
                                    components[1]
                            ),
                            count,
                            Long::sum
                    );
                });
        return result;
    }

    private CorpusRow requireCorpusRow(
            EvaluationContext context,
            CsvRow row,
            Map<UUID, CorpusRow> corpus
    ) {
        UUID rowId = PushStableIds.forRunRow(
                context.runId(),
                row.rowNumber(),
                "row"
        );
        CorpusRow result = corpus.get(rowId);
        if (result == null) {
            throw new StageFailure("EVALUATION_ROW_NOT_INGESTED", false);
        }
        return result;
    }

    private RowDuplicateSignal requireSignal(
            EvaluationContext context,
            CsvRow row,
            Map<UUID, RowDuplicateSignal> signals
    ) {
        UUID rowId = PushStableIds.forRunRow(
                context.runId(),
                row.rowNumber(),
                "row"
        );
        RowDuplicateSignal result = signals.get(rowId);
        if (result == null) {
            throw new StageFailure("DUPLICATE_SIGNAL_MISSING", false);
        }
        return result;
    }

    private Mono<StageOutcome> outcome(
            EvaluationContext context,
            CorpusAnalysis analysis,
            Map<String, Long> findingCounts,
            Optional<BoundReferenceSnapshot> referenceSnapshot,
            boolean correctionApplied,
            long parsed,
            long completed,
            long partial
    ) {
        if (parsed != context.expectedRows()
                || completed != parsed
                || analysis.totalRows() != parsed) {
            return Mono.error(new StageFailure(
                    "EVALUATION_ROW_COVERAGE_MISMATCH",
                    false
            ));
        }
        if (context.selectedCorrection() != null && !correctionApplied) {
            return Mono.error(new StageFailure(
                    "CORRECTED_RUN_TARGET_ROW_NOT_FOUND",
                    false
            ));
        }
        return Mono.just(new StageOutcome(
                Math.toIntExact(parsed),
                Math.toIntExact(parsed),
                Math.toIntExact(parsed),
                Math.toIntExact(partial),
                null,
                null,
                "DETERMINISTIC_EVALUATION_COMPLETED",
                Map.of(
                        "ruleSetVersion", ruleEngine.ruleSetVersion(),
                        "scoreDefinitionVersion", SCORE_DEFINITION_VERSION,
                        "thresholdVersion", THRESHOLD_VERSION,
                        "hardGatePolicyVersion", HARD_GATE_POLICY_VERSION,
                        "duplicateAnalysisVersion", analysis.analysisVersion(),
                        "exactDuplicateGroupCount",
                        analysis.exactDuplicateGroupCount(),
                        "duplicateRecipientGroupCount",
                        analysis.duplicateRecipientGroupCount(),
                        "referenceSnapshotHash",
                        referenceSnapshot
                                .map(value -> value.snapshot().payloadHash())
                                .orElse("NONE"),
                        "findingCounts",
                        Map.copyOf(findingCounts)
                )
        ));
    }

    static boolean checkpointDue(int batchSize, long elapsedNanos) {
        return batchSize >= PERSIST_BATCH_SIZE
                || elapsedNanos >= CHECKPOINT_INTERVAL_NANOS;
    }

    private static boolean correctionCoveredByCheckpoint(
            ClaimedJob job,
            EvaluationContext context
    ) {
        SelectedCorrection correction = context.selectedCorrection();
        return correction != null
                && job.checkpointRowNumber() >= correction.rowNumber();
    }

    private static void requireCheckpointWithinRun(
            ClaimedJob job,
            int expectedRows
    ) {
        if (job.checkpointRowNumber() > expectedRows) {
            throw new StageFailure("EVALUATION_CHECKPOINT_INVALID", false);
        }
    }

}
