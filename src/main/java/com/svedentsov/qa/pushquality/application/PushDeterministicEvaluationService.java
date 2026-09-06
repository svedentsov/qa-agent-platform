package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationFactWriter;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationProjectionReader;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageHandler;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPaused;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.ContentMeasurements;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.BatchSemanticContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.ReusableSemanticResultSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusAnalysis;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ReferenceEvidence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.THRESHOLD_VERSION;

/**
 * Full deterministic row evaluation. Exact IDs are used for consistency and
 * grouping, but are not supplied as a separate input to content rules.
 */
@Service
public final class PushDeterministicEvaluationService
    implements PushEvaluationStageHandler {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PushDeterministicEvaluationService.class);
    private static final int PERSIST_BATCH_SIZE = 500;
    private static final Duration CHECKPOINT_INTERVAL = Duration.ofSeconds(30);
    private static final long CHECKPOINT_INTERVAL_NANOS =
        CHECKPOINT_INTERVAL.toNanos();
    public static final String EXACT_DUPLICATE_RULE = "EXACT_CONTENT_DUPLICATE";

    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final PushEvaluationContextReader contexts;
    private final PushEvaluationFactWriter facts;
    private final PushEvaluationProjectionReader projections;
    private final PushEvaluationControlPort controls;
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
        PushEvaluationControlPort controls,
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
        this.controls = controls;
        this.recipientHasher = recipientHasher;
        this.ruleEngine = ruleEngine;
        this.aggregator = aggregator;
        this.semanticRuntime = semanticRuntime;
        this.referenceSnapshots = referenceSnapshots;
        this.referenceEngine = referenceEngine;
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
        return contexts.loadEvaluationContext(job.projectId(), job.runId())
            .switchIfEmpty(Mono.error(new StageFailure(
                "EVALUATION_CONTEXT_NOT_FOUND",
                false
            )))
            .flatMap(context -> Mono.zip(
                contexts.loadCorpusRows(job.projectId(), job.runId()),
                loadPersistedFindingCounts(job),
                referenceSnapshots.findBoundToRun(
                        job.projectId(),
                        job.runId()
                    )
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.empty()),
                loadReusableSemanticResults(context)
            )
            .flatMap(tuple -> {
                List<CorpusRow> corpus = tuple.getT1();
                Map<String, Long> persistedFindingCounts =
                    tuple.getT2();
                Optional<BoundReferenceSnapshot> referenceSnapshot =
                    tuple.getT3();
                Map<Integer, ReusableSemanticResultSnapshot>
                    reusableSemanticResults = tuple.getT4();
                BatchSemanticContext semantic = context.batchSemantic();
                if (semantic != null && !semantic.versions().available()
                    && semantic.profileRuntime() != null
                    && semantic.profileRuntime().evaluatorPublication() != null
                    && semantic.profileRuntime().evaluatorPublication().bindings().stream().anyMatch(binding ->
                        binding.executionConfiguration().mechanism()
                            == com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism.LLM)) {
                    return Mono.error(new StageFailure("EVALUATION_SEMANTIC_ADMISSION_UNAVAILABLE", false));
                }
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
                        selected,
                        reusableSemanticResults
                    ));
            })
            )
            .onErrorMap(
                PushCsvContractException.class,
                error -> new StageFailure(error.code(), false)
            )
            .onErrorMap(
                error -> !(error instanceof StageFailure)
                    && !(error instanceof PushEvaluationPaused),
                error -> unexpectedFailure(job, error)
            );
    }

    private static StageFailure unexpectedFailure(ClaimedJob job, Throwable error) {
        Throwable root = error;
        for (int depth=0; root.getCause()!=null && root.getCause()!=root && depth<12; depth++) root=root.getCause();
        StackTraceElement origin = root.getStackTrace().length==0 ? null:root.getStackTrace()[0];
        String type = root.getClass().getName();
        String location = origin==null ? "" : origin.getClassName()+"#"+origin.getMethodName()+":"+origin.getLineNumber();
        Map<String,String> previous = org.slf4j.MDC.getCopyOfContextMap();
        try {
            org.slf4j.MDC.put("correlationId",job.runId().toString());
            org.slf4j.MDC.put("failureType",type);
            org.slf4j.MDC.put("failureOrigin",location);
            // Never attach the throwable, SQL, exception message or source/model content.
            // Typed metadata also survives the production structured encoder.
            LOG.warn("DETERMINISTIC_EVALUATION_FAILED type={} origin={}",type,location);
        } finally {
            if (previous==null) org.slf4j.MDC.clear(); else org.slf4j.MDC.setContextMap(previous);
        }
        return new StageFailure("DETERMINISTIC_EVALUATION_FAILED",true);
    }

    private Mono<StageOutcome> evaluate(
        ClaimedJob job,
        EvaluationContext context,
        List<CorpusRow> corpus,
        CorpusAnalysis analysis,
        Map<String, Long> persistedFindingCounts,
        Optional<BoundReferenceSnapshot> referenceSnapshot,
        Optional<NormalizedContent> selectedContent,
        Map<Integer, ReusableSemanticResultSnapshot> reusableSemanticResults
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
        PushSemanticPlanningBudget semanticBudget = semanticEnabled(context)
            ? semanticBudget(context)
            : null;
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
                context.inputSchema().columnMapping()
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
                correctionApplied,
                reusableSemanticResults
            ));
        Mono<Void> persistence = semanticEnabled(context)
            ? evaluated.concatMap(row -> pauseCheckpoint(job)
                .then(persistSemantic(
                    job,
                    context,
                    row,
                    semanticBudget
                ))
                .then(pauseCheckpoint(job)), 1)
            .then()
            : evaluated
            .map(EvaluatedRow::evaluation)
            .bufferTimeout(
                PERSIST_BATCH_SIZE,
                CHECKPOINT_INTERVAL
            )
            .concatMap(batch -> pauseCheckpoint(job)
                .then(facts.persistEvaluations(
                    job,
                    context,
                    List.copyOf(batch)
                ))
                .then(pauseCheckpoint(job)), 1)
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
        AtomicBoolean correctionApplied,
        Map<Integer, ReusableSemanticResultSnapshot> reusableSemanticResults
    ) {
        int rowNumber = Math.toIntExact(sourceRow.rowNumber());
        NormalizedContent content = new NormalizedContent(
            Normalizer.normalize(sourceRow.pushTitle(), Normalizer.Form.NFC),
            Normalizer.normalize(sourceRow.pushText(), Normalizer.Form.NFC),
            PushCandidateInputContract.normalizedOptionalText(
                sourceRow.insightTitle()
            ),
            PushCandidateInputContract.normalizedOptionalText(
                sourceRow.insightDescription()
            )
        );
        String userIdHmac = recipientHasher.hash(
            context.projectId(),
            sourceRow.id()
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
                || !Objects.equals(userIdHmac, correction.userIdHmac())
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
        if (!Objects.equals(corpusRow.userIdHmac(), userIdHmac)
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
        ReusableSemanticResultSnapshot reusable =
            reusableSemanticResults.get(rowNumber);
        if (reusable != null
            && !contentHash.equals(reusable.contentHash())) {
            throw new StageFailure(
                "RESCORE_SEMANTIC_SOURCE_SNAPSHOT_MISMATCH",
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
            content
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
            ContentMeasurements.measure(content),
            context.startedAt()
        );
        return new EvaluatedRow(
            evaluation,
            content,
            reference.referenceEvidence(),
            Optional.ofNullable(reusable)
        );
    }

    private Mono<Map<Integer, ReusableSemanticResultSnapshot>>
        loadReusableSemanticResults(EvaluationContext context) {
        if (context.runType() != RunType.FULL_RESCORE
            || context.parentRunId() == null) {
            return Mono.just(Map.of());
        }
        return contexts.loadReusableSemanticResults(
                context.projectId(),
                context.parentRunId()
            )
            .switchIfEmpty(Mono.just(Map.of()));
    }

    private boolean semanticEnabled(EvaluationContext context) {
        return context.batchSemantic() != null
            && context.batchSemantic().versions().available();
    }

    private static PushSemanticPlanningBudget semanticBudget(
        EvaluationContext context
    ) {
        BatchSemanticContext semantic = context.batchSemantic();
        if (semantic == null || semantic.profileRuntime() == null) {
            return PushSemanticPlanningBudget.startAt(Instant.now());
        }
        int evaluatorBindings = semantic.profileRuntime()
            .evaluatorPublication()
            .bindings()
            .size();
        return PushSemanticPlanningBudget.forProfileRun(
            Instant.now(),
            context.expectedRows(),
            evaluatorBindings
        );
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
                semantic.approvalId(),
                semantic.retentionDeadline(),
                semantic.cachePolicy(),
                PushSemanticBatchAccess.EvaluationSubjectType
                    .BATCH_RUN,
                context.runId(),
                semantic.profileRuntime(),
                semantic.campaignContext()
            );
        return facts.persistEvaluationDraft(
                job,
                context,
                evaluation
            )
            .then(Mono.defer(() -> {
                if (isProfileOnlyRescore(context)) {
                    return semanticRuntime.reuse(
                        request,
                        evaluated.content(),
                        evaluation.findings(),
                        evaluated.referenceEvidence(),
                        evaluated.reusableSemantic()
                            .map(ReusableSemanticResultSnapshot
                                ::evaluatorResults)
                            .orElseGet(List::of)
                    );
                }
                return semanticRuntime.evaluate(
                    request,
                    evaluated.content(),
                    evaluation.findings(),
                    evaluated.referenceEvidence(),
                    budget
                );
            }))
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

    private Mono<Void> pauseCheckpoint(ClaimedJob job) {
        return controls.pauseRequested(job)
            .flatMap(requested -> requested
                ? Mono.error(new PushEvaluationPaused())
                : Mono.empty());
    }

    private record EvaluatedRow(
        PersistedRowEvaluation evaluation,
        NormalizedContent content,
        List<ReferenceEvidence> referenceEvidence,
        Optional<ReusableSemanticResultSnapshot> reusableSemantic
    ) {

        private EvaluatedRow {
            referenceEvidence = List.copyOf(referenceEvidence);
            reusableSemantic = reusableSemantic == null
                ? Optional.empty()
                : reusableSemantic;
        }
    }

    private static boolean isProfileOnlyRescore(EvaluationContext context) {
        return context.runType() == RunType.FULL_RESCORE
            && context.parentRunId() != null;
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
                correction.artifactLocator()
            )
            .map(Optional::of);
    }

    private Mono<Optional<NormalizedContent>> verifyPersistedCorrection(
        EvaluationContext context
    ) {
        return Mono.defer(() -> {
                Mono<Boolean> verification =
                    Objects.requireNonNull(
                        contexts.verifyPersistedCorrection(context),
                        "verifyPersistedCorrection"
                    );
                return verification;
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
        List<RuleFinding> findings = new ArrayList<>(1);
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
        return List.copyOf(findings);
    }

    private static String evaluatorGroup(String ruleCode) {
        if (PushUnresolvedPlaceholderRule.CODE.equals(ruleCode)) {
            return "PLACEHOLDER";
        }
        if (PushUnicodeIntegrityRule.CODE.equals(ruleCode)) {
            return "UNICODE";
        }
        if (PushConfirmedPiiRule.CODE.equals(ruleCode)
            || PushPiiCandidateRule.CODE.equals(ruleCode)
            || PushSecretExposureRule.CODE.equals(ruleCode)) {
            return "PRIVACY";
        }
        if (EXACT_DUPLICATE_RULE.equals(ruleCode)) {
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
                Objects.requireNonNull(
                    projections.loadFindingCounts(
                        job.projectId(),
                        job.runId()
                    ),
                    "loadFindingCounts"
                );
            return counts;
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
