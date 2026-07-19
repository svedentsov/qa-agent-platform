package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * Сквозной J3. Создаётся в точке композиции только после подключения официальных источников;
 * сам пакет не тянет реализации workspace, execution или verification.
 */
public final class DefectJourneyService {

    private final OfficialTestRunGateway runGateway;
    private final FlakinessHistoryPort historyPort;
    private final RootCauseAnalyzerPort rootCausePort;
    private final ReproductionPlannerPort plannerPort;
    private final DefectTrackerGateway defectGateway;
    private final FailureClusterer clusterer;
    private final DefectRunReceiptVerifier runVerifier;
    private final DefectTrackerReceiptVerifier defectVerifier;
    private final DefectJourneyTransitionPolicy transitions;
    private final DefectJourneyRepository repository;
    private final DefectJourneyReplayReadPort replayReadPort;
    private final DefectJourneyCommandReservationPort reservationPort;
    private final int minimumCauseConfidence;

    public DefectJourneyService(
        OfficialTestRunGateway runGateway,
        FlakinessHistoryPort historyPort,
        RootCauseAnalyzerPort rootCausePort,
        ReproductionPlannerPort plannerPort,
        DefectTrackerGateway defectGateway,
        FailureClusterer clusterer,
        DefectRunReceiptVerifier runVerifier,
        DefectTrackerReceiptVerifier defectVerifier,
        DefectJourneyTransitionPolicy transitions,
        DefectJourneyRepository repository,
        DefectJourneyReplayReadPort replayReadPort,
        DefectJourneyCommandReservationPort reservationPort,
        DefectJourneyProperties properties
    ) {
        this.runGateway = Objects.requireNonNull(runGateway, "runGateway");
        this.historyPort = Objects.requireNonNull(historyPort, "historyPort");
        this.rootCausePort = Objects.requireNonNull(rootCausePort, "rootCausePort");
        this.plannerPort = Objects.requireNonNull(plannerPort, "plannerPort");
        this.defectGateway = Objects.requireNonNull(defectGateway, "defectGateway");
        this.clusterer = Objects.requireNonNull(clusterer, "clusterer");
        this.runVerifier = Objects.requireNonNull(runVerifier, "runVerifier");
        this.defectVerifier = Objects.requireNonNull(defectVerifier, "defectVerifier");
        this.transitions = Objects.requireNonNull(transitions, "transitions");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.replayReadPort = Objects.requireNonNull(replayReadPort, "replayReadPort");
        this.reservationPort = Objects.requireNonNull(reservationPort, "reservationPort");
        DefectJourneyProperties safe = properties == null ? new DefectJourneyProperties() : properties;
        this.minimumCauseConfidence = safe.getMinimumRootCauseConfidenceBasisPoints() < 1
            || safe.getMinimumRootCauseConfidenceBasisPoints() > 10_000
            ? 7_000
            : safe.getMinimumRootCauseConfidenceBasisPoints();
    }

    public Mono<JourneySnapshot> analyze(AnalyzeCommand command) {
        AnalyzeCommand value = Objects.requireNonNull(command, "command");
        String commandHash = DefectJourneyHashing.analyzeCommandHash(value);
        return executeOnce(
            value.journeyId(), value.scope(), 1, NO_HASH,
            value.idempotencyKey(), commandHash, value.requestedAt(),
            () -> verifyOriginalRun(value)
                .flatMap(original -> historyPort.load(value.scope(), original)
                    .defaultIfEmpty(List.of())
                    .map(history -> clusterVerified(value, original, List.copyOf(history))))
                .flatMap(stage -> completeAnalysis(stage, value))
        );
    }

    /** Читает и проверяет только исходный официальный прогон для отдельного шага. */
    public Mono<VerifiedRunReceipt> verifyOriginalRun(AnalyzeCommand command) {
        AnalyzeCommand value = Objects.requireNonNull(command, "command");
        RunBinding binding = runVerifier.binding(
            value.scope(),
            RunPurpose.ORIGINAL,
            value.commitHash(),
            value.expectedTestIds(),
            value.configurationHash(),
            value.codeSnapshotHash()
        );
        return runGateway.fetchOfficial(value.originalRunLocator())
            .switchIfEmpty(Mono.error(new IllegalStateException("ORIGINAL_RUN_OFFICIAL_RECEIPT_MISSING")))
            .map(run -> runVerifier.verifyExisting(
                value.originalRunReceiptId(), value.scope(), value.originalRunLocator(), binding,
                value.expectedTestIds(), value.requestedAt(), run
            ));
    }

    /**
     * Проверяет запись исходного прогона, которую вызывающая сторона уже
     * повторно прочитала из доверенного неизменяемого источника. Этот метод
     * нужен типизированному workspace-исполнителю: он сначала перечитывает
     * TEST_RUN_RECEIPT из серверного реестра артефактов и лишь затем передаёт
     * точную запись сюда. Клиентские поля задачи такой записью не считаются.
     */
    public VerifiedRunReceipt verifyOriginalRun(
        AnalyzeCommand command,
        AuthoritativeRun authoritative
    ) {
        AnalyzeCommand value = Objects.requireNonNull(command, "command");
        RunBinding binding = runVerifier.binding(
            value.scope(),
            RunPurpose.ORIGINAL,
            value.commitHash(),
            value.expectedTestIds(),
            value.configurationHash(),
            value.codeSnapshotHash()
        );
        return runVerifier.verifyExisting(
            value.originalRunReceiptId(),
            value.scope(),
            value.originalRunLocator(),
            binding,
            value.expectedTestIds(),
            value.requestedAt(),
            Objects.requireNonNull(authoritative, "authoritative")
        );
    }

    /**
     * Проверяет артефакты предыдущих шагов J3 и строит кластеры без повторного
     * чтения официального прогона и повторного анализа причины.
     */
    public VerifiedFailureAnalysis clusterVerified(
        AnalyzeCommand command,
        VerifiedRunReceipt original,
        List<FlakinessProfile> history
    ) {
        AnalyzeCommand value = Objects.requireNonNull(command, "command");
        VerifiedRunReceipt verifiedOriginal = requireOriginalForCommand(
            value, Objects.requireNonNull(original, "original")
        );
        List<FlakinessProfile> verifiedHistory = List.copyOf(
            Objects.requireNonNull(history, "history")
        );
        FailureClusterer.ClusterResult result = clusterer.cluster(
            value.scope(), verifiedOriginal, verifiedHistory
        );
        VerifiedFailureAnalysis stage = new VerifiedFailureAnalysis(
            value.journeyId(), value.scope().scopeHash(), verifiedOriginal,
            verifiedHistory, result.clusters(), result.evaluated(), result.reasonCode()
        );
        requireFailureAnalysis(value, stage);
        return stage;
    }

    /**
     * Продолжает работу из проверенных прогона, истории и кластеров. Сохранённый
     * результат ищется до вызова анализа причины и построения плана.
     */
    public Mono<JourneySnapshot> completeAnalysisVerified(
        AnalyzeCommand command,
        VerifiedFailureAnalysis analysis
    ) {
        AnalyzeCommand value = Objects.requireNonNull(command, "command");
        VerifiedFailureAnalysis stage = requireFailureAnalysis(
            value, Objects.requireNonNull(analysis, "analysis")
        );
        return executeOnce(
            value.journeyId(), value.scope(), 1, NO_HASH,
            value.idempotencyKey(), DefectJourneyHashing.analyzeCommandHash(value),
            value.requestedAt(),
            () -> completeAnalysis(stage, value)
        );
    }

    /**
     * Завершает анализ из причины и рецепта предыдущих шагов, не вызывая повторно
     * ни один из двух анализаторов.
     */
    public Mono<JourneySnapshot> completeAnalysisVerified(
        AnalyzeCommand command,
        VerifiedFailureAnalysis analysis,
        Optional<RootCauseAssessment> rootCause,
        Optional<ReproductionRecipe> recipe
    ) {
        AnalyzeCommand value = Objects.requireNonNull(command, "command");
        VerifiedFailureAnalysis stage = requireFailureAnalysis(
            value, Objects.requireNonNull(analysis, "analysis")
        );
        Optional<RootCauseAssessment> causeValue = Objects.requireNonNull(rootCause, "rootCause");
        Optional<ReproductionRecipe> recipeValue = Objects.requireNonNull(recipe, "recipe");
        return executeOnce(
            value.journeyId(), value.scope(), 1, NO_HASH,
            value.idempotencyKey(), DefectJourneyHashing.analyzeCommandHash(value),
            value.requestedAt(),
            () -> appendExact(analysisFromVerifiedArtifacts(
                value, stage, causeValue, recipeValue
            ))
        );
    }

    public Mono<JourneySnapshot> reproduce(ReproduceCommand command) {
        ReproduceCommand value = Objects.requireNonNull(command, "command");
        JourneySnapshot current = requireCurrent(value.snapshot(), value.requestedAt());
        if (current.analysis().status() != AnalysisStatus.READY) {
            return Mono.error(new IllegalStateException("REPRODUCTION_ANALYSIS_NOT_READY"));
        }
        if (current.stage() != JourneyStage.ANALYZED
            && current.stage() != JourneyStage.REPRODUCTION_FAILED) {
            return Mono.error(new IllegalStateException("REPRODUCTION_STAGE_INVALID"));
        }
        ReproductionRecipe recipe = current.analysis().recipe().orElseThrow();
        RunBinding binding = runVerifier.binding(
            current.scope(), RunPurpose.REPRODUCTION,
            current.originalRun().binding().commitHash(), recipe.targetTestIds(),
            value.configurationHash(), recipe.recipeHash()
        );
        RunStartRequest request = runVerifier.request(
            value.requestId(), value.idempotencyKey(), binding, recipe.targetTestIds(),
            executionSpec(recipe), value.requestedAt()
        );
        return executeOnce(
            current.journeyId(), current.scope(), current.sequence() + 1, current.snapshotHash(),
            value.idempotencyKey(), DefectJourneyHashing.reproduceCommandHash(value),
            value.requestedAt(),
            () -> runGateway.startReproduction(request)
                .switchIfEmpty(Mono.error(new IllegalStateException("REPRODUCTION_RUN_NOT_ACCEPTED")))
                .flatMap(handle -> runGateway.fetchOfficial(handle.locator())
                    .switchIfEmpty(Mono.error(new IllegalStateException("REPRODUCTION_OFFICIAL_RECEIPT_MISSING")))
                    .map(official -> runVerifier.verifyStarted(
                        value.runReceiptId(), current.scope(), request, handle, official
                    )))
                .map(run -> reproductionSnapshot(value, current, run))
                .flatMap(this::appendExact)
        );
    }

    public Mono<JourneySnapshot> approveDefect(ApproveDefectCommand command) {
        ApproveDefectCommand value = Objects.requireNonNull(command, "command");
        JourneySnapshot current = requireCurrent(value.snapshot(), value.requestedAt());
        if (current.stage() != JourneyStage.REPRODUCED) {
            return Mono.error(new IllegalStateException("DEFECT_APPROVAL_REQUIRES_REPRODUCTION"));
        }
        ReproductionReceipt reproduction = current.reproduction().orElseThrow();
        DefectDraft draft = value.draft();
        EvidenceRef evidence = value.approvalEvidence();
        boolean exactApproval = DefectJourneyHashing.defectDraftHash(draft).equals(draft.draftHash())
            && draft.scopeHash().equals(current.scope().scopeHash())
            && draft.reproductionReceiptHash().equals(reproduction.receiptHash())
            && evidence.verified()
            && evidence.kind() == EvidenceKind.APPROVAL
            && evidence.scopeHash().equals(current.scope().scopeHash())
            && evidence.contentHash().equals(draft.draftHash())
            && !evidence.observedAt().isBefore(reproduction.createdAt())
            && !evidence.observedAt().isAfter(value.requestedAt());
        if (!exactApproval) {
            return Mono.error(new IllegalArgumentException("DEFECT_APPROVAL_EVIDENCE_INVALID"));
        }
        DefectApproval unhashed = new DefectApproval(
            value.approvalId(), current.scope().scopeHash(), current.journeyId(),
            current.snapshotHash(), reproduction.receiptHash(), draft.draftHash(), value.actorId(),
            value.decision(), evidence, value.requestedAt(), NO_HASH
        );
        DefectApproval approval = new DefectApproval(
            unhashed.approvalId(), unhashed.scopeHash(), unhashed.journeyId(),
            unhashed.reproducedSnapshotHash(), unhashed.reproductionReceiptHash(),
            unhashed.defectDraftHash(), unhashed.actorId(), unhashed.decision(), unhashed.evidence(),
            unhashed.decidedAt(), DefectJourneyHashing.approvalHash(unhashed)
        );
        JourneyStage stage = value.decision() == ApprovalDecision.APPROVED
            ? JourneyStage.DEFECT_APPROVED
            : JourneyStage.DEFECT_REJECTED;
        JourneySnapshot next = snapshot(
            current, stage, current.reproduction(), Optional.of(draft), Optional.of(approval),
            Optional.empty(), Optional.empty(), value.idempotencyKey(),
            DefectJourneyHashing.approveCommandHash(value), value.requestedAt()
        );
        transitions.requireTransition(current.stage(), stage);
        return executeOnce(
            current.journeyId(), current.scope(), current.sequence() + 1, current.snapshotHash(),
            value.idempotencyKey(), DefectJourneyHashing.approveCommandHash(value),
            value.requestedAt(),
            () -> appendExact(next)
        );
    }

    public Mono<JourneySnapshot> createDefect(CreateDefectCommand command) {
        CreateDefectCommand value = Objects.requireNonNull(command, "command");
        JourneySnapshot current = requireCurrent(value.snapshot(), value.requestedAt());
        if (current.stage() != JourneyStage.DEFECT_APPROVED) {
            return Mono.error(new IllegalStateException("DEFECT_CREATION_REQUIRES_APPROVAL"));
        }
        DefectDraft draft = current.defectDraft().orElseThrow();
        DefectApproval approval = current.approval().orElseThrow();
        DefectCreateRequest request = defectVerifier.request(
            value.requestId(), value.idempotencyKey(), current.scope(), draft, approval, value.requestedAt()
        );
        return executeOnce(
            current.journeyId(), current.scope(), current.sequence() + 1, current.snapshotHash(),
            value.idempotencyKey(), DefectJourneyHashing.createDefectCommandHash(value),
            value.requestedAt(),
            () -> defectGateway.create(request)
                .switchIfEmpty(Mono.error(new IllegalStateException("DEFECT_TRACKER_DID_NOT_ACCEPT")))
                .flatMap(handle -> defectGateway.fetchOfficial(handle)
                    .switchIfEmpty(Mono.error(new IllegalStateException("DEFECT_OFFICIAL_RECEIPT_MISSING")))
                    .map(official -> defectVerifier.verify(
                        value.defectReceiptId(), request, handle, official
                    )))
                .map(receipt -> {
                    JourneySnapshot next = snapshot(
                        current, JourneyStage.DEFECT_CREATED, current.reproduction(),
                        current.defectDraft(), current.approval(), Optional.of(receipt), Optional.empty(),
                        value.idempotencyKey(), DefectJourneyHashing.createDefectCommandHash(value),
                        receipt.verifiedAt()
                    );
                    transitions.requireTransition(current.stage(), next.stage());
                    return next;
                })
                .flatMap(this::appendExact)
        );
    }

    public Mono<JourneySnapshot> retest(RetestCommand command) {
        RetestCommand value = Objects.requireNonNull(command, "command");
        JourneySnapshot current = requireCurrent(value.snapshot(), value.requestedAt());
        if (current.stage() != JourneyStage.DEFECT_CREATED
            && current.stage() != JourneyStage.RETEST_FAILED) {
            return Mono.error(new IllegalStateException("RETEST_REQUIRES_CREATED_DEFECT"));
        }
        if (value.fixedCommitHash().equals(current.originalRun().binding().commitHash())) {
            return Mono.error(new IllegalArgumentException("RETEST_REQUIRES_SEPARATE_FIX_COMMIT"));
        }
        VerifiedDefectReceipt defect = current.defectReceipt().orElseThrow();
        ReproductionRecipe recipe = current.analysis().recipe().orElseThrow();
        RunBinding binding = runVerifier.binding(
            current.scope(), RunPurpose.RETEST, value.fixedCommitHash(), recipe.targetTestIds(),
            value.configurationHash(), defect.receiptHash()
        );
        RunStartRequest request = runVerifier.request(
            value.requestId(), value.idempotencyKey(), binding, recipe.targetTestIds(),
            executionSpec(recipe), value.requestedAt()
        );
        return executeOnce(
            current.journeyId(), current.scope(), current.sequence() + 1, current.snapshotHash(),
            value.idempotencyKey(), DefectJourneyHashing.retestCommandHash(value),
            value.requestedAt(),
            () -> runGateway.startRetest(request)
                .switchIfEmpty(Mono.error(new IllegalStateException("RETEST_RUN_NOT_ACCEPTED")))
                .flatMap(handle -> runGateway.fetchOfficial(handle.locator())
                    .switchIfEmpty(Mono.error(new IllegalStateException("RETEST_OFFICIAL_RECEIPT_MISSING")))
                    .map(official -> runVerifier.verifyStarted(
                        value.runReceiptId(), current.scope(), request, handle, official
                    )))
                .map(run -> retestSnapshot(value, current, run))
                .flatMap(this::appendExact)
        );
    }

    private Mono<JourneySnapshot> completeAnalysis(
        VerifiedFailureAnalysis stage,
        AnalyzeCommand command
    ) {
        VerifiedFailureAnalysis verified = requireFailureAnalysis(command, stage);
        VerifiedRunReceipt original = verified.originalRun();
        List<FlakinessProfile> history = verified.history();
        List<FailureCluster> clusters = verified.clusters();
        if (!verified.evaluated()) {
            return appendExact(initialSnapshot(
                command, original, analysisNotEvaluated(
                    original, history, List.of(), Optional.empty(), verified.reasonCode(), original.verifiedAt()
                )
            ));
        }
        return rootCausePort.assess(command.scope(), original, clusters)
            .defaultIfEmpty(Optional.empty())
            .flatMap(optionalCause -> {
                if (optionalCause.isEmpty()) {
                    return appendExact(initialSnapshot(
                        command, original, analysisNotEvaluated(
                            original, history, clusters, Optional.empty(),
                            "ROOT_CAUSE_MISSING", original.verifiedAt()
                        )
                    ));
                }
                RootCauseAssessment cause = optionalCause.orElseThrow();
                requireCause(command.scope(), original, clusters, cause);
                boolean causeReady = cause.status() == CauseStatus.ESTABLISHED
                    && cause.confidenceBasisPoints() >= minimumCauseConfidence
                    && cause.evidence().stream().anyMatch(item -> item.verified()
                    && item.kind() == EvidenceKind.ROOT_CAUSE);
                if (!causeReady) {
                    return appendExact(initialSnapshot(
                        command, original, analysisNotEvaluated(
                            original, history, clusters, Optional.of(cause),
                            "ROOT_CAUSE_NOT_ESTABLISHED", cause.assessedAt()
                        )
                    ));
                }
                return plannerPort.plan(command.scope(), original, clusters, cause)
                    .defaultIfEmpty(Optional.empty())
                    .map(optionalRecipe -> analysisWithRecipe(
                        command, original, history, clusters, cause, optionalRecipe
                    ))
                    .flatMap(this::appendExact);
            });
    }

    private JourneySnapshot analysisFromVerifiedArtifacts(
        AnalyzeCommand command,
        VerifiedFailureAnalysis stage,
        Optional<RootCauseAssessment> optionalCause,
        Optional<ReproductionRecipe> optionalRecipe
    ) {
        VerifiedRunReceipt original = stage.originalRun();
        if (!stage.evaluated()) {
            if (optionalCause.isPresent() || optionalRecipe.isPresent()) {
                throw new IllegalArgumentException("J3_UNEVALUATED_FAILURE_HAS_LATER_ARTIFACTS");
            }
            return initialSnapshot(command, original, analysisNotEvaluated(
                original, stage.history(), List.of(), Optional.empty(), stage.reasonCode(),
                original.verifiedAt()
            ));
        }
        if (optionalCause.isEmpty()) {
            if (optionalRecipe.isPresent()) {
                throw new IllegalArgumentException("J3_RECIPE_WITHOUT_ROOT_CAUSE");
            }
            return initialSnapshot(command, original, analysisNotEvaluated(
                original, stage.history(), stage.clusters(), Optional.empty(),
                "ROOT_CAUSE_MISSING", original.verifiedAt()
            ));
        }
        RootCauseAssessment cause = optionalCause.orElseThrow();
        requireCause(command.scope(), original, stage.clusters(), cause);
        boolean causeReady = cause.status() == CauseStatus.ESTABLISHED
            && cause.confidenceBasisPoints() >= minimumCauseConfidence
            && cause.evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.ROOT_CAUSE);
        if (!causeReady) {
            if (optionalRecipe.isPresent()) {
                throw new IllegalArgumentException("J3_RECIPE_WITHOUT_ESTABLISHED_CAUSE");
            }
            return initialSnapshot(command, original, analysisNotEvaluated(
                original, stage.history(), stage.clusters(), Optional.of(cause),
                "ROOT_CAUSE_NOT_ESTABLISHED", cause.assessedAt()
            ));
        }
        return analysisWithRecipe(
            command, original, stage.history(), stage.clusters(), cause, optionalRecipe
        );
    }

    private JourneySnapshot analysisWithRecipe(
        AnalyzeCommand command,
        VerifiedRunReceipt original,
        List<FlakinessProfile> history,
        List<FailureCluster> clusters,
        RootCauseAssessment cause,
        Optional<ReproductionRecipe> optionalRecipe
    ) {
        if (optionalRecipe.isEmpty()) {
            return initialSnapshot(command, original, analysisNotEvaluated(
                original, history, clusters, Optional.of(cause), "REPRODUCTION_PLAN_MISSING",
                cause.assessedAt()
            ));
        }
        ReproductionRecipe recipe = optionalRecipe.orElseThrow();
        requireRecipe(command.scope(), original, clusters, cause, recipe);
        boolean evidence = recipe.evidence().stream().anyMatch(item -> item.verified()
            && item.kind() == EvidenceKind.REPRODUCTION_PLAN);
        if (!evidence) {
            return initialSnapshot(command, original, analysisNotEvaluated(
                original, history, clusters, Optional.of(cause), "REPRODUCTION_PLAN_EVIDENCE_MISSING",
                recipe.createdAt()
            ));
        }
        AnalysisBundle unhashed = new AnalysisBundle(
            original.receiptHash(), AnalysisStatus.READY, "READY", history, clusters,
            Optional.of(cause), Optional.of(recipe), recipe.createdAt(), NO_HASH
        );
        AnalysisBundle analysis = withAnalysisHash(unhashed);
        return initialSnapshot(command, original, analysis);
    }

    private AnalysisBundle analysisNotEvaluated(
        VerifiedRunReceipt original,
        List<FlakinessProfile> history,
        List<FailureCluster> clusters,
        Optional<RootCauseAssessment> cause,
        String reason,
        Instant at
    ) {
        return withAnalysisHash(new AnalysisBundle(
            original.receiptHash(), AnalysisStatus.NOT_EVALUATED, reason, history, clusters,
            cause, Optional.empty(), at, NO_HASH
        ));
    }

    private AnalysisBundle withAnalysisHash(AnalysisBundle value) {
        return new AnalysisBundle(
            value.originalRunReceiptHash(), value.status(), value.reasonCode(), value.history(),
            value.clusters(), value.rootCause(), value.recipe(), value.analyzedAt(),
            DefectJourneyHashing.analysisHash(value)
        );
    }

    private JourneySnapshot initialSnapshot(
        AnalyzeCommand command,
        VerifiedRunReceipt original,
        AnalysisBundle analysis
    ) {
        JourneySnapshot unhashed = new JourneySnapshot(
            command.journeyId(), command.scope(), 1, JourneyStage.ANALYZED, NO_HASH,
            original, analysis, Optional.empty(), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), command.idempotencyKey(),
            DefectJourneyHashing.analyzeCommandHash(command), analysis.analyzedAt(), NO_HASH
        );
        JourneySnapshot result = withSnapshotHash(unhashed);
        transitions.requireInitial(result.stage());
        DefectJourneyIntegrity.requireSnapshot(result);
        return result;
    }

    private JourneySnapshot reproductionSnapshot(
        ReproduceCommand command,
        JourneySnapshot current,
        VerifiedRunReceipt run
    ) {
        Set<String> fingerprints = new HashSet<>(run.observations().stream()
            .filter(item -> item.outcome() == TestOutcome.FAILED)
            .map(DefectJourneyHashing::failureFingerprint)
            .toList());
        List<String> matched = current.analysis().clusters().stream()
            .filter(cluster -> fingerprints.contains(cluster.fingerprintHash()))
            .map(FailureCluster::clusterHash)
            .sorted()
            .toList();
        ReproductionStatus status = run.outcome() == RunOutcome.FAILED && !matched.isEmpty()
            ? ReproductionStatus.REPRODUCED
            : ReproductionStatus.NOT_REPRODUCED;
        ReproductionReceipt unhashed = new ReproductionReceipt(
            run, status == ReproductionStatus.REPRODUCED ? matched : List.of(),
            status, run.verifiedAt(), NO_HASH
        );
        ReproductionReceipt receipt = new ReproductionReceipt(
            unhashed.runReceipt(), unhashed.matchedClusterHashes(), unhashed.status(),
            unhashed.createdAt(), DefectJourneyHashing.reproductionReceiptHash(unhashed)
        );
        JourneyStage stage = status == ReproductionStatus.REPRODUCED
            ? JourneyStage.REPRODUCED
            : JourneyStage.REPRODUCTION_FAILED;
        JourneySnapshot next = snapshot(
            current, stage, Optional.of(receipt), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), command.idempotencyKey(),
            DefectJourneyHashing.reproduceCommandHash(command), receipt.createdAt()
        );
        transitions.requireTransition(current.stage(), stage);
        return next;
    }

    private JourneySnapshot retestSnapshot(
        RetestCommand command,
        JourneySnapshot current,
        VerifiedRunReceipt run
    ) {
        RetestStatus status = run.outcome() == RunOutcome.PASSED
            ? RetestStatus.PASSED
            : RetestStatus.FAILED;
        RetestReceipt unhashed = new RetestReceipt(
            run, current.defectReceipt().orElseThrow().receiptHash(), command.fixedCommitHash(),
            status, run.verifiedAt(), NO_HASH
        );
        RetestReceipt receipt = new RetestReceipt(
            unhashed.runReceipt(), unhashed.defectReceiptHash(), unhashed.fixedCommitHash(),
            unhashed.status(), unhashed.createdAt(), DefectJourneyHashing.retestReceiptHash(unhashed)
        );
        JourneyStage stage = status == RetestStatus.PASSED
            ? JourneyStage.RETEST_PASSED
            : JourneyStage.RETEST_FAILED;
        JourneySnapshot next = snapshot(
            current, stage, current.reproduction(), current.defectDraft(), current.approval(),
            current.defectReceipt(), Optional.of(receipt), command.idempotencyKey(),
            DefectJourneyHashing.retestCommandHash(command), receipt.createdAt()
        );
        transitions.requireTransition(current.stage(), stage);
        return next;
    }

    private JourneySnapshot snapshot(
        JourneySnapshot current,
        JourneyStage stage,
        Optional<ReproductionReceipt> reproduction,
        Optional<DefectDraft> draft,
        Optional<DefectApproval> approval,
        Optional<VerifiedDefectReceipt> defect,
        Optional<RetestReceipt> retest,
        String idempotencyKey,
        String commandHash,
        Instant createdAt
    ) {
        JourneySnapshot unhashed = new JourneySnapshot(
            current.journeyId(), current.scope(), current.sequence() + 1, stage,
            current.snapshotHash(), current.originalRun(), current.analysis(), reproduction, draft,
            approval, defect, retest, idempotencyKey, commandHash, createdAt, NO_HASH
        );
        JourneySnapshot result = withSnapshotHash(unhashed);
        DefectJourneyIntegrity.requireSnapshot(result);
        return result;
    }

    private JourneySnapshot withSnapshotHash(JourneySnapshot value) {
        return new JourneySnapshot(
            value.journeyId(), value.scope(), value.sequence(), value.stage(),
            value.previousSnapshotHash(), value.originalRun(), value.analysis(), value.reproduction(),
            value.defectDraft(), value.approval(), value.defectReceipt(), value.retestReceipt(),
            value.lastIdempotencyKey(), value.lastCommandHash(), value.createdAt(),
            DefectJourneyHashing.snapshotHash(value)
        );
    }

    private JourneySnapshot requireCurrent(JourneySnapshot snapshot, Instant requestedAt) {
        DefectJourneyIntegrity.requireSnapshot(snapshot);
        if (requestedAt.isBefore(snapshot.createdAt())) {
            throw new IllegalArgumentException("J3_COMMAND_PRECEDES_CURRENT_SNAPSHOT");
        }
        return snapshot;
    }

    private void requireCause(
        DataScope scope,
        VerifiedRunReceipt original,
        List<FailureCluster> clusters,
        RootCauseAssessment cause
    ) {
        Set<String> expected = new HashSet<>(clusters.stream().map(FailureCluster::clusterHash).toList());
        if (!cause.scopeHash().equals(scope.scopeHash())) {
            throw new SecurityException("ROOT_CAUSE_SCOPE_MISMATCH");
        }
        if (!cause.originalRunReceiptHash().equals(original.receiptHash())
            || !new HashSet<>(cause.clusterHashes()).equals(expected)
            || !DefectJourneyHashing.rootCauseHash(cause).equals(cause.assessmentHash())
            || cause.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scope.scopeHash()))) {
            throw new IllegalArgumentException("ROOT_CAUSE_BINDING_INVALID");
        }
    }

    private void requireRecipe(
        DataScope scope,
        VerifiedRunReceipt original,
        List<FailureCluster> clusters,
        RootCauseAssessment cause,
        ReproductionRecipe recipe
    ) {
        Set<String> clusterTests = new HashSet<>();
        clusters.forEach(cluster -> clusterTests.addAll(cluster.testIds()));
        if (!recipe.scopeHash().equals(scope.scopeHash())) {
            throw new SecurityException("REPRODUCTION_RECIPE_SCOPE_MISMATCH");
        }
        if (!recipe.originalRunReceiptHash().equals(original.receiptHash())
            || !recipe.rootCauseAssessmentHash().equals(cause.assessmentHash())
            || !clusterTests.containsAll(recipe.targetTestIds())
            || !DefectJourneyHashing.reproductionRecipeHash(recipe).equals(recipe.recipeHash())
            || recipe.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scope.scopeHash()))) {
            throw new IllegalArgumentException("REPRODUCTION_RECIPE_BINDING_INVALID");
        }
    }

    private RunExecutionSpec executionSpec(ReproductionRecipe recipe) {
        return new RunExecutionSpec(
            recipe.runnerProfile(), recipe.environmentHash(), recipe.inputBundleHash()
        );
    }

    private VerifiedRunReceipt requireOriginalForCommand(
        AnalyzeCommand command,
        VerifiedRunReceipt original
    ) {
        DefectJourneyIntegrity.requireRunReceipt(command.scope(), original);
        RunBinding expected = runVerifier.binding(
            command.scope(), RunPurpose.ORIGINAL, command.commitHash(), command.expectedTestIds(),
            command.configurationHash(), command.codeSnapshotHash()
        );
        if (!original.receiptId().equals(command.originalRunReceiptId())
            || !original.locator().equals(command.originalRunLocator())
            || !original.binding().equals(expected)
            || !DefectJourneyHashing.selectedTestSetHash(original.executedTestIds())
            .equals(DefectJourneyHashing.selectedTestSetHash(command.expectedTestIds()))
            || original.verifiedAt().isBefore(command.requestedAt())) {
            throw new IllegalArgumentException("ORIGINAL_RUN_COMMAND_BINDING_INVALID");
        }
        return original;
    }

    private VerifiedFailureAnalysis requireFailureAnalysis(
        AnalyzeCommand command,
        VerifiedFailureAnalysis analysis
    ) {
        if (!analysis.journeyId().equals(command.journeyId())
            || !analysis.scopeHash().equals(command.scope().scopeHash())) {
            throw new SecurityException("J3_FAILURE_ANALYSIS_SCOPE_MISMATCH");
        }
        VerifiedRunReceipt original = requireOriginalForCommand(command, analysis.originalRun());
        if (analysis.evaluated() != !analysis.clusters().isEmpty()
            || (analysis.evaluated() && !"READY".equals(analysis.reasonCode()))) {
            throw new IllegalArgumentException("J3_FAILURE_ANALYSIS_SHAPE_INVALID");
        }
        AnalysisBundle unhashed = new AnalysisBundle(
            original.receiptHash(), AnalysisStatus.NOT_EVALUATED, analysis.reasonCode(),
            analysis.history(), analysis.clusters(), Optional.empty(), Optional.empty(),
            original.verifiedAt(), NO_HASH
        );
        AnalysisBundle validation = withAnalysisHash(unhashed);
        DefectJourneyIntegrity.requireAnalysis(command.scope(), original, validation);
        return analysis;
    }

    private Mono<JourneySnapshot> executeOnce(
        UUID journeyId,
        DataScope scope,
        long expectedSequence,
        String expectedPreviousHash,
        String idempotencyKey,
        String commandHash,
        Instant requestedAt,
        Supplier<Mono<JourneySnapshot>> action
    ) {
        return Mono.defer(() -> {
            DefectJourneyCommandReservationPort.ReservationRequest reservation =
                new DefectJourneyCommandReservationPort.ReservationRequest(
                    UUID.randomUUID(), UUID.randomUUID(), journeyId, scope, expectedSequence,
                    expectedPreviousHash, idempotencyKey, commandHash, requestedAt
                );
            return readExactReplay(
                journeyId, scope, expectedSequence, expectedPreviousHash,
                idempotencyKey, commandHash
            ).switchIfEmpty(Mono.defer(() -> reservationPort.reserve(reservation)
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_COMMAND_RESERVATION_MISSING")))
                .flatMap(decision -> switch (decision.status()) {
                    case COMPLETED -> readExactReplay(
                            journeyId, scope, expectedSequence, expectedPreviousHash,
                            idempotencyKey, commandHash
                        )
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                            "J3_COMPLETED_REPLAY_MISSING"
                        )))
                        .flatMap(snapshot -> decision.snapshotHash()
                            .filter(snapshot.snapshotHash()::equals)
                            .map(ignored -> Mono.just(snapshot))
                            .orElseGet(() -> Mono.error(new IllegalStateException(
                                "J3_COMPLETED_REPLAY_HASH_MISMATCH"
                            ))));
                    case IN_PROGRESS -> Mono.error(new IllegalStateException(
                        "J3_COMMAND_IN_PROGRESS"
                    ));
                    case ACQUIRED -> {
                        if (!decision.reservationId().equals(reservation.reservationId())) {
                            yield Mono.error(new IllegalStateException(
                                "J3_COMMAND_RESERVATION_ID_MISMATCH"
                            ));
                        }
                        yield Mono.defer(() -> Objects.requireNonNull(
                                action.get(), "J3 action returned null"
                            ))
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                "J3_COMMAND_RESULT_MISSING"
                            )))
                            .flatMap(snapshot -> reservationPort.complete(reservation, snapshot)
                                .thenReturn(snapshot));
                    }
                })));
        });
    }

    private Mono<JourneySnapshot> readExactReplay(
        UUID journeyId,
        DataScope scope,
        long expectedSequence,
        String expectedPreviousHash,
        String idempotencyKey,
        String commandHash
    ) {
        Mono<JourneySnapshot> lookup = Objects.requireNonNull(
            replayReadPort.findByIdempotencyKey(journeyId, idempotencyKey),
            "replayReadPort returned null"
        );
        return lookup.flatMap(existing -> {
            DefectJourneyIntegrity.requireSnapshot(existing);
            if (!existing.journeyId().equals(journeyId)
                || !existing.scope().scopeHash().equals(scope.scopeHash())
                || existing.sequence() != expectedSequence
                || !existing.previousSnapshotHash().equals(expectedPreviousHash)
                || !existing.lastIdempotencyKey().equals(idempotencyKey)) {
                return Mono.error(new IllegalStateException("J3_REPLAY_BINDING_MISMATCH"));
            }
            if (!existing.lastCommandHash().equals(commandHash)) {
                return Mono.error(new IllegalStateException("J3_IDEMPOTENCY_KEY_CONFLICT"));
            }
            return Mono.just(existing);
        });
    }

    private Mono<JourneySnapshot> appendExact(JourneySnapshot expected) {
        DefectJourneyIntegrity.requireSnapshot(expected);
        return repository.append(expected)
            .switchIfEmpty(Mono.error(new IllegalStateException("J3_SNAPSHOT_NOT_STORED")))
            .flatMap(stored -> expected.equals(stored)
                ? Mono.just(stored)
                : Mono.error(new IllegalStateException("J3_SNAPSHOT_STORAGE_MISMATCH")));
    }

    /** Неизменяемая передача данных между кластеризацией и анализом причины. */
    public record VerifiedFailureAnalysis(
        UUID journeyId,
        String scopeHash,
        VerifiedRunReceipt originalRun,
        List<FlakinessProfile> history,
        List<FailureCluster> clusters,
        boolean evaluated,
        String reasonCode
    ) {
        public VerifiedFailureAnalysis {
            journeyId = Objects.requireNonNull(journeyId, "journeyId");
            scopeHash = Objects.requireNonNull(scopeHash, "scopeHash");
            originalRun = Objects.requireNonNull(originalRun, "originalRun");
            history = List.copyOf(Objects.requireNonNull(history, "history"));
            clusters = List.copyOf(Objects.requireNonNull(clusters, "clusters"));
            reasonCode = Objects.requireNonNull(reasonCode, "reasonCode");
        }
    }
}
