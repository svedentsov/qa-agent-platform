package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticReductionService.ReductionBatch;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticRemediationResultValidator
        .ValidatedRemediationStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .ValidatedVerificationStages;
import com.svedentsov.qa.pushquality.application
        .PushSemanticFindingPort.SemanticFindingWriteResult;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.PersistenceContext;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Projects bounded remediation and persists reducer-accepted semantic
 * findings with complete source/verifier/remediation lineage.
 */
@Component
public final class PushRowSemanticFindingPersistenceService {

    private final PushSemanticRemediationProjector projector;
    private final PushSemanticRemediationScopeRegistry scopes;
    private final PushSemanticFindingPort findings;
    private final Clock clock;

    @Autowired
    public PushRowSemanticFindingPersistenceService(
            PushSemanticRemediationProjector projector,
            PushSemanticRemediationScopeRegistry scopes,
            PushSemanticFindingPort findings
    ) {
        this(projector, scopes, findings, Clock.systemUTC());
    }

    PushRowSemanticFindingPersistenceService(
            PushSemanticRemediationProjector projector,
            PushSemanticRemediationScopeRegistry scopes,
            PushSemanticFindingPort findings,
            Clock clock
    ) {
        this.projector = Objects.requireNonNull(
                projector,
                "projector"
        );
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.findings = Objects.requireNonNull(findings, "findings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<PersistenceOutcome> persist(
            ClaimedJob job,
            EvaluationCommand command,
            ValidatedInitialStages initial,
            ValidatedVerificationStages verification,
            ReductionBatch reductions,
            ValidatedRemediationStages remediation,
            PushSemanticCalibrationReceipt calibrationReceipt
    ) {
        return persist(
                PushSemanticEvaluationRequest.forRowRevision(job),
                command,
                initial,
                verification,
                reductions,
                remediation,
                calibrationReceipt
        );
    }

    public Mono<PersistenceOutcome> persist(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command,
            ValidatedInitialStages initial,
            ValidatedVerificationStages verification,
            ReductionBatch reductions,
            ValidatedRemediationStages remediation,
            PushSemanticCalibrationReceipt calibrationReceipt
    ) {
        PushSemanticEvaluationRequest requiredJob =
                Objects.requireNonNull(job, "job");
        EvaluationCommand requiredCommand = Objects.requireNonNull(
                command,
                "command"
        );
        ValidatedInitialStages requiredInitial =
                Objects.requireNonNull(initial, "initial");
        ValidatedVerificationStages requiredVerification =
                Objects.requireNonNull(
                        verification,
                        "verification"
                );
        List<AcceptedCandidate> accepted = Objects.requireNonNull(
                reductions,
                "reductions"
        ).accepted();
        ValidatedRemediationStages requiredRemediation =
                Objects.requireNonNull(remediation, "remediation");
        PushSemanticCalibrationReceipt requiredCalibration =
                Objects.requireNonNull(
                        calibrationReceipt,
                        "calibrationReceipt"
                );
        return Flux.fromIterable(accepted)
                .concatMap(candidate -> persistOne(
                        requiredJob,
                        requiredCommand,
                        requiredInitial,
                        requiredVerification,
                        requiredRemediation,
                        requiredCalibration,
                        candidate
                ))
                .collectList()
                .map(PersistenceOutcome::new);
    }

    private Mono<PersistedFinding> persistOne(
            PushSemanticEvaluationRequest job,
            EvaluationCommand command,
            ValidatedInitialStages initial,
            ValidatedVerificationStages verification,
            ValidatedRemediationStages remediation,
            PushSemanticCalibrationReceipt calibrationReceipt,
            AcceptedCandidate accepted
    ) {
        return Mono.defer(() -> {
            var remediationStage = phase(
                    PersistenceFailure.BINDING_REJECTED,
                    () -> remediation.require(accepted.candidateRef())
            );
            RemediationPlanOutput output = phase(
                    PersistenceFailure.BINDING_REJECTED,
                    () -> {
                        if (remediationStage.grounded()
                                .validated().output()
                                instanceof RemediationPlanOutput value) {
                            return value;
                        }
                        throw rejected();
                    }
            );
            var sourceStage = phase(
                    PersistenceFailure.BINDING_REJECTED,
                    () -> initial.require(sourceTask(accepted))
            );
            var verificationStage = phase(
                    PersistenceFailure.BINDING_REJECTED,
                    () -> verification.require(
                            accepted.candidateRef()
                    )
            );
            var projection = phase(
                    PersistenceFailure.PROJECTION_REJECTED,
                    () -> projector.project(
                            output,
                            scopes.require(accepted),
                            command.taskVersions().get(
                                    SemanticTaskType.REMEDIATION_PLAN
                            ),
                            calibrationReceipt,
                            Locale.forLanguageTag(job.locale())
                    )
            );
            UUID findingId = PushStableIds.forFact(
                    command.rowEvaluationId(),
                    "semantic-finding-v1",
                    accepted.candidateRef()
            );
            ReducerAcceptedSemanticFindingWrite write = phase(
                    PersistenceFailure.WRITE_CONTRACT_REJECTED,
                    () -> accepted.persistenceWrite(
                            new PersistenceContext(
                                    findingId,
                                    command.projectId(),
                                    command.runId(),
                                    job.sourceRowId(),
                                    command.rowEvaluationId(),
                                    remediationStage.receipt()
                                            .semanticBatchId(),
                                    sourceStage.receipt()
                                            .stageResultId(),
                                    verificationStage.receipt()
                                            .stageResultId(),
                                    remediationStage.receipt()
                                            .stageResultId(),
                                    command.configFingerprint(),
                                    clock.instant()
                            ),
                            projection
                    )
            );
            return findings.putIfAbsent(write)
                    .onErrorMap(error -> failure(
                            PersistenceFailure.STORE_REJECTED,
                            error
                    ))
                    .flatMap(result -> Mono.fromCallable(
                                    () -> verifiedResult(write, result)
                            )
                            .onErrorMap(error -> failure(
                                    PersistenceFailure.RESULT_REJECTED,
                                    error
                            )));
        });
    }

    private static <T> T phase(
            String failureCode,
            Supplier<T> action
    ) {
        try {
            return action.get();
        } catch (RuntimeException error) {
            throw failure(failureCode, error);
        }
    }

    private static PersistenceFailure failure(
            String failureCode,
            Throwable cause
    ) {
        if (cause instanceof PersistenceFailure persistenceFailure) {
            return persistenceFailure;
        }
        return new PersistenceFailure(failureCode, cause);
    }

    private static PersistedFinding verifiedResult(
            ReducerAcceptedSemanticFindingWrite write,
            SemanticFindingWriteResult result
    ) {
        if (result == null
                || !write.findingId().equals(result.findingId())
                || !write.findingFingerprint().equals(
                result.findingFingerprint()
        )) {
            throw rejected();
        }
        return new PersistedFinding(
                result.findingId(),
                result.findingFingerprint(),
                result.replay()
        );
    }

    private static SemanticTaskType sourceTask(
            AcceptedCandidate accepted
    ) {
        return switch (accepted.finding().ruleCode()) {
            case "REQUIRES_FACT_CHECK" ->
                    SemanticTaskType.CLAIM_EXTRACT;
            case "UNCLEAR_MESSAGE",
                 "UNNATURAL_LANGUAGE",
                 "AMBIGUOUS_MESSAGE",
                 "TITLE_BODY_CONTRADICTION",
                 "TITLE_BODY_REDUNDANCY" ->
                    SemanticTaskType.LANGUAGE_RELATION_EVALUATE;
            case "ARTIFICIAL_URGENCY",
                 "MANIPULATIVE_PRESSURE",
                 "INTRUSIVE_PERSONALIZATION",
                 "AMBIGUOUS_SEMANTIC_SAFETY_RISK" ->
                    SemanticTaskType.TONE_SAFETY_CLASSIFY;
            default -> throw rejected();
        };
    }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException(
                "semantic finding persistence binding mismatch"
        );
    }

    static final class PersistenceFailure extends RuntimeException {

        static final String BINDING_REJECTED =
                "SEMANTIC_FINDING_PERSISTENCE_BINDING_REJECTED";
        static final String PROJECTION_REJECTED =
                "SEMANTIC_FINDING_PERSISTENCE_PROJECTION_REJECTED";
        static final String WRITE_CONTRACT_REJECTED =
                "SEMANTIC_FINDING_PERSISTENCE_WRITE_CONTRACT_REJECTED";
        static final String STORE_REJECTED =
                "SEMANTIC_FINDING_PERSISTENCE_STORE_REJECTED";
        static final String RESULT_REJECTED =
                "SEMANTIC_FINDING_PERSISTENCE_RESULT_REJECTED";

        private final String failureCode;

        private PersistenceFailure(
                String failureCode,
                Throwable cause
        ) {
            super(failureCode, cause);
            this.failureCode = failureCode;
        }

        String failureCode() {
            return failureCode;
        }
    }

    public record PersistenceOutcome(
            List<PersistedFinding> findings
    ) {

        public PersistenceOutcome {
            findings = List.copyOf(findings);
            if (findings.stream().anyMatch(Objects::isNull)
                    || findings.stream()
                    .map(PersistedFinding::findingId)
                    .distinct()
                    .count() != findings.size()) {
                throw rejected();
            }
        }

        public int acceptedFindingCount() {
            return findings.size();
        }

        public int replayCount() {
            return (int) findings.stream()
                    .filter(PersistedFinding::replay)
                    .count();
        }
    }

    public record PersistedFinding(
            UUID findingId,
            String findingFingerprint,
            boolean replay
    ) {

        public PersistedFinding {
            Objects.requireNonNull(findingId, "findingId");
            if (findingFingerprint == null
                    || !findingFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "findingFingerprint must be lowercase SHA-256"
                );
            }
        }
    }
}
