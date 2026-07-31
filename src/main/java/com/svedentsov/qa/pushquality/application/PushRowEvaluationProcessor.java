package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RecipientLeakProbe;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .ContentMeasurements;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .StageFailure;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ReferenceEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.THRESHOLD_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushRemediationContracts.REMEDIATION_VERSION;

/**
 * Fresh deterministic evaluation for one immutable content revision.
 *
 * <p>The original recipient identifier is recovered only inside the bounded
 * source parser callback so recipient-leak detection remains active for edited
 * content. It is never returned, persisted or logged.</p>
 */
@Service
public final class PushRowEvaluationProcessor {

    private static final String EXACT_DUPLICATE_RULE =
            "EXACT_CONTENT_DUPLICATE";
    private static final String DUPLICATE_RECIPIENT_RULE =
            "DUPLICATE_RECIPIENT";

    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final PushEvaluationContextReader repository;
    private final PushRecipientHasher recipientHasher;
    private final PushDeterministicRuleEngine ruleEngine;
    private final PushEvaluationAggregator aggregator;
    private final PushRowSemanticRuntimeService semanticRuntime;
    private final PushReferenceSnapshotPort referenceSnapshots;
    private final PushReferenceEvaluationEngine referenceEngine;
    private final Clock clock;
    private final PushExactDuplicateAnalyzer duplicateAnalyzer =
            new PushExactDuplicateAnalyzer();

    @Autowired
    public PushRowEvaluationProcessor(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationContextReader repository,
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
                recipientHasher,
                ruleEngine,
                aggregator,
                semanticRuntime,
                referenceSnapshots,
                referenceEngine,
                Clock.systemUTC()
        );
    }

    public PushRowEvaluationProcessor(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationContextReader repository,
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
                new PushReferenceEvaluationEngine(),
                Clock.systemUTC()
        );
    }

    PushRowEvaluationProcessor(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationContextReader repository,
            PushRecipientHasher recipientHasher,
            PushDeterministicRuleEngine ruleEngine,
            PushEvaluationAggregator aggregator,
            PushRowSemanticRuntimeService semanticRuntime,
            Clock clock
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
                new PushReferenceEvaluationEngine(),
                clock
        );
    }

    PushRowEvaluationProcessor(
            PushArtifactStorePort artifacts,
            PushCsvParserPort parser,
            PushEvaluationContextReader repository,
            PushRecipientHasher recipientHasher,
            PushDeterministicRuleEngine ruleEngine,
            PushEvaluationAggregator aggregator,
            PushRowSemanticRuntimeService semanticRuntime,
            PushReferenceSnapshotPort referenceSnapshots,
            PushReferenceEvaluationEngine referenceEngine,
            Clock clock
    ) {
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.recipientHasher = Objects.requireNonNull(
                recipientHasher,
                "recipientHasher"
        );
        this.ruleEngine = Objects.requireNonNull(ruleEngine, "ruleEngine");
        this.aggregator = Objects.requireNonNull(aggregator, "aggregator");
        this.semanticRuntime = Objects.requireNonNull(
                semanticRuntime,
                "semanticRuntime"
        );
        this.referenceSnapshots = Objects.requireNonNull(
                referenceSnapshots,
                "referenceSnapshots"
        );
        this.referenceEngine = Objects.requireNonNull(
                referenceEngine,
                "referenceEngine"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Completion> process(ClaimedJob job) {
        return Mono.zip(
                        repository.loadCompletedEvaluationContext(
                                job.projectId(),
                                job.resource().sourceRunId()
                        ).switchIfEmpty(Mono.error(failure(
                                "ROW_EVALUATION_CONTEXT_NOT_FOUND",
                                false
                        ))),
                        repository.loadCorpusRows(
                                job.projectId(),
                                job.resource().sourceRunId()
                        ),
                        artifacts.readContentRevision(
                                job.projectId(),
                                job.contentArtifactRunId(),
                                job.encryptedArtifactLocator()
                        ),
                        referenceSnapshots.findBoundToRun(
                                        job.projectId(),
                                        job.resource().sourceRunId()
                                )
                                .map(java.util.Optional::of)
                                .defaultIfEmpty(
                                        java.util.Optional.empty()
                                )
                )
                .flatMap(parts -> {
                    EvaluationContext context = parts.getT1();
                    List<CorpusRow> corpus = parts.getT2();
                    NormalizedContent content = parts.getT3();
                    java.util.Optional<BoundReferenceSnapshot>
                            referenceSnapshot = parts.getT4();
                    ProfileRuntimeSnapshot profileRuntime =
                            context.batchSemantic() == null
                                    ? null
                                    : context.batchSemantic()
                                    .profileRuntime();
                    validatePinned(job, context, content);
                    RowDuplicateSignal duplicateSignal = duplicateSignal(
                            job,
                            context,
                            corpus
                    );
                    return recipientAt(
                                    job,
                                    context,
                                    job.rowNumber()
                            )
                            .map(rawRecipientId -> evaluate(
                                    job,
                                    context,
                                    content,
                                    duplicateSignal,
                                    referenceSnapshot,
                                    rawRecipientId
                            ))
                            .flatMap(deterministic ->
                                    semanticRuntime.evaluate(
                                                    PushSemanticEvaluationRequest
                                                            .forRowRevision(
                                                            job,
                                                                    profileRuntime
                                                            ),
                                                    content,
                                                    deterministic
                                                            .completion()
                                                            .evaluation()
                                                            .findings(),
                                                    deterministic
                                                            .referenceEvidence()
                                            )
                                            .onErrorReturn(
                                                    semanticUnavailable(
                                                            job.resource()
                                                                    .semanticCachePolicy()
                                                    )
                                            )
                                            .map(semantic -> completeAt(
                                                    deterministic
                                                            .completion(),
                                                    semantic,
                                                    profileRuntime,
                                                    clock.instant()
                                            )));
                })
                .onErrorMap(
                        error -> !(error instanceof StageFailure),
                        error -> failure(
                                "ROW_EVALUATION_PROCESSING_FAILED",
                                true
                        )
                );
    }

    private DeterministicCompletion evaluate(
            ClaimedJob job,
            EvaluationContext context,
            NormalizedContent content,
            RowDuplicateSignal duplicateSignal,
            java.util.Optional<BoundReferenceSnapshot> referenceSnapshot,
            String rawRecipientId
    ) {
        String recipientHash = recipientHasher.hash(
                job.projectId(),
                rawRecipientId
        );
        if (!recipientHash.equals(job.userIdHmac())) {
            throw failure(
                    "ROW_EVALUATION_RECIPIENT_SNAPSHOT_MISMATCH",
                    false
            );
        }
        RuleContext ruleContext = new RuleContext(
                job.projectId(),
                job.resource().sourceRunId(),
                job.resource().sourceRowId(),
                job.resource().originRowId(),
                job.rowNumber(),
                job.userIdHmac(),
                content,
                context.providerLimits(),
                new RecipientLeakProbe(rawRecipientId)
        );
        List<RuleFinding> findings = new ArrayList<>(
                ruleEngine.evaluate(ruleContext)
        );
        findings.addAll(duplicateFindings(context, duplicateSignal));
        PushReferenceEvaluationEngine.EvaluationResult reference =
                referenceSnapshot
                        .map(snapshot -> referenceEngine.evaluate(
                                snapshot,
                                content
                        ))
                        .orElseGet(
                                PushReferenceEvaluationEngine
                                        .EvaluationResult::empty
                        );
        findings.addAll(reference.findings());
        var decision = aggregator.aggregateRow(new RowInput(
                job.resource().sourceRowId(),
                findings,
                PushSoftDimensionCalculator.calculate(
                        content,
                        context.providerLimits(),
                        findings
                ),
                true
        ));
        String fingerprint = PushContentFingerprints.evaluationCacheKey(
                job.projectId(),
                job.contentHash(),
                context.configFingerprint(),
                "DETERMINISTIC_ROW",
                Map.of(
                        "ROW_ID",
                        job.resource().sourceRowId().toString(),
                        "RULE_SET",
                        ruleEngine.ruleSetVersion(),
                        "DUPLICATE_ANALYSIS",
                        PushExactDuplicateAnalyzer.VERSION,
                        "SCORE_DEFINITION",
                        SCORE_DEFINITION_VERSION,
                        "THRESHOLDS",
                        THRESHOLD_VERSION,
                        "HARD_GATE_POLICY",
                        HARD_GATE_POLICY_VERSION,
                        "REMEDIATION_POLICY",
                        REMEDIATION_VERSION,
                        "REFERENCE_SNAPSHOT",
                        referenceSnapshot
                                .map(value -> value.snapshot().payloadHash())
                                .orElse("NONE")
                )
        );
        var evaluatedAt = clock.instant();
        PersistedRowEvaluation evaluation =
                new PersistedRowEvaluation(
                        job.resource().sourceRowId(),
                        job.resource().originRowId(),
                        job.contentRevisionId(),
                        job.resource().rowEvaluationId(),
                        job.rowNumber(),
                        job.userIdHmac(),
                        job.contentHash(),
                        fingerprint,
                        findings,
                        decision,
                        duplicateSignal,
                        ContentMeasurements.measure(
                                content,
                                context.providerLimits()
                        ),
                        evaluatedAt
                );
        CacheStatus cacheStatus = job.resource().semanticCachePolicy()
                == SemanticCachePolicy.BYPASS
                ? CacheStatus.BYPASSED
                : CacheStatus.MISS;
        return new DeterministicCompletion(
                new Completion(evaluation, cacheStatus, evaluatedAt),
                reference.referenceEvidence()
        );
    }

    private static SemanticCompletion semanticUnavailable(
            SemanticCachePolicy cachePolicy
    ) {
        return SemanticCompletion.partial(
                null,
                PushRowSemanticRuntimeService
                        .INITIAL_PROMPT_SET_VERSION,
                PushSemanticRubricContracts.REGISTRY_VERSION,
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                null,
                PushRowSemanticRuntimeService
                        .CALIBRATION_PROFILE_VERSION,
                PushRowSemanticRuntimeService.RUNTIME_UNAVAILABLE,
                cachePolicy == SemanticCachePolicy.BYPASS
                        ? CacheStatus.BYPASSED
                        : CacheStatus.MISS
        );
    }

    private Completion completeAt(
            Completion deterministic,
            SemanticCompletion semantic,
            ProfileRuntimeSnapshot profileRuntime,
            java.time.Instant completedAt
    ) {
        PersistedRowEvaluation source = PushProfileRowScoring.apply(
                aggregator,
                deterministic.evaluation(),
                semantic,
                profileRuntime
        );
        PersistedRowEvaluation completed =
                new PersistedRowEvaluation(
                        source.rowId(),
                        source.originRowId(),
                        source.contentRevisionId(),
                        source.rowEvaluationId(),
                        source.rowNumber(),
                        source.userIdHmac(),
                        source.contentHash(),
                        source.evaluationFingerprint(),
                        source.findings(),
                        source.decision(),
                        source.duplicateSignal(),
                        source.contentMeasurements(),
                        completedAt
                );
        return new Completion(
                completed,
                deterministic.cacheStatus() == CacheStatus.BYPASSED
                        ? CacheStatus.BYPASSED
                        : semantic.cacheStatus(),
                completedAt,
                semantic
        );
    }

    private Mono<String> recipientAt(
            ClaimedJob job,
            EvaluationContext context,
            int targetRowNumber
    ) {
        AtomicReference<String> rawRecipient = new AtomicReference<>();
        AtomicLong parsed = new AtomicLong();
        return parser.rows(
                        artifacts.streamSource(
                                job.projectId(),
                                job.resource().sourceRunId(),
                                DefaultDataBufferFactory.sharedInstance
                        ),
                        context.columnMapping()
                )
                .doOnNext(row -> {
                    parsed.incrementAndGet();
                    if (row.rowNumber() == targetRowNumber) {
                        if (!rawRecipient.compareAndSet(
                                null,
                                row.userId()
                        )) {
                            throw failure(
                                    "ROW_EVALUATION_SOURCE_ROW_DUPLICATE",
                                    false
                            );
                        }
                    }
                })
                .then(Mono.defer(() -> {
                    String recipient = rawRecipient.get();
                    if (parsed.get() != context.expectedRows()
                            || recipient == null) {
                        return Mono.error(failure(
                                "ROW_EVALUATION_SOURCE_ROW_NOT_FOUND",
                                false
                        ));
                    }
                    return Mono.just(recipient);
                }));
    }

    private void validatePinned(
            ClaimedJob job,
            EvaluationContext context,
            NormalizedContent content
    ) {
        if (!context.projectId().equals(job.projectId())
                || !context.runId().equals(
                job.resource().sourceRunId())
                || !context.rootRunId().equals(job.rootRunId())
                || context.profileVersion() != job.profileVersion()
                || !context.configFingerprint().equals(
                job.configFingerprint())
                || !ruleEngine.ruleSetVersion().equals(job.ruleVersion())) {
            throw failure(
                    "PINNED_ROW_EVALUATION_CONFIG_UNAVAILABLE",
                    false
            );
        }
        String actualHash =
                PushContentFingerprints.normalizedContentHash(content);
        if (!actualHash.equals(job.contentHash())) {
            throw failure(
                    "ROW_EVALUATION_CONTENT_SNAPSHOT_MISMATCH",
                    false
            );
        }
    }

    private RowDuplicateSignal duplicateSignal(
            ClaimedJob job,
            EvaluationContext context,
            List<CorpusRow> sourceCorpus
    ) {
        if (sourceCorpus.size() != context.expectedRows()) {
            throw failure(
                    "ROW_EVALUATION_CORPUS_INCOMPLETE",
                    false
            );
        }
        boolean[] replaced = {false};
        List<CorpusRow> preview = sourceCorpus.stream()
                .map(row -> {
                    if (!row.rowId().equals(
                            job.resource().sourceRowId()
                    )) {
                        return row;
                    }
                    replaced[0] = true;
                    if (row.rowNumber() != job.rowNumber()
                            || !row.userIdHmac().equals(
                            job.userIdHmac())) {
                        throw failure(
                                "ROW_EVALUATION_CORPUS_SNAPSHOT_MISMATCH",
                                false
                        );
                    }
                    return new CorpusRow(
                            row.rowId(),
                            row.rowNumber(),
                            row.userIdHmac(),
                            job.contentHash()
                    );
                })
                .toList();
        if (!replaced[0]) {
            throw failure(
                    "ROW_EVALUATION_CORPUS_ROW_NOT_FOUND",
                    false
            );
        }
        return duplicateAnalyzer.analyze(preview)
                .rowSignals()
                .stream()
                .filter(signal -> signal.rowId().equals(
                        job.resource().sourceRowId()
                ))
                .findFirst()
                .orElseThrow(() -> failure(
                        "ROW_EVALUATION_DUPLICATE_SIGNAL_MISSING",
                        false
                ));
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

    private static StageFailure failure(
            String code,
            boolean retryable
    ) {
        return new StageFailure(code, retryable);
    }

    private record DeterministicCompletion(
            Completion completion,
            List<ReferenceEvidence> referenceEvidence
    ) {

        private DeterministicCompletion {
            Objects.requireNonNull(completion, "completion");
            referenceEvidence = List.copyOf(referenceEvidence);
        }
    }
}
