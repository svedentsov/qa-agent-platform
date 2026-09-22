package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageEvidencePort.ControlProgress;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageEvidencePort.DatasetProgress;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Attempt;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Stage;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.State;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.Work;

/**
 * Top-level DB-only Golden lifecycle. Per-wave packets and the successor
 * control worker remain their own exact journals; this class turns their
 * committed, content-free facts into the one fenced run/dataset stage stream.
 */
@Service
public final class PushGoldenNativeStageWorkflow {

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern FAILURE_CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,159}");

    /** `waiting` delays the next claim; a terminal failure is final for this dataset. */
    public record Outcome(boolean waiting, Stage terminalStage, String failureCode) {
        public static Outcome progressed() {
            return new Outcome(false, null, null);
        }

        public static Outcome waitingForEvidence() {
            return new Outcome(true, null, null);
        }

        public static Outcome terminal(Stage stage, String code) {
            return new Outcome(false, stage, code);
        }

        public boolean terminalFailure() {
            return terminalStage != null;
        }
    }

    private final PushGoldenPipelineStageStatePort states;
    private final PushGoldenPipelineStageEvidencePort evidence;
    private final PushGoldenReviewWaveCoordinator reviews;
    private final PushGoldenNativeReadinessService readiness;
    private final PushGoldenNativeWaveBootstrap bootstrap;
    private final PushGoldenNativeMaterializationService materializations;
    private final PushGoldenNativeControlService controls;
    private final PushGoldenDatasetReleasePort releases;

    public PushGoldenNativeStageWorkflow(
        PushGoldenPipelineStageStatePort states,
        PushGoldenPipelineStageEvidencePort evidence,
        PushGoldenReviewWaveCoordinator reviews,
        PushGoldenNativeReadinessService readiness,
        PushGoldenNativeWaveBootstrap bootstrap,
        PushGoldenNativeMaterializationService materializations,
        PushGoldenNativeControlService controls,
        PushGoldenDatasetReleasePort releases
    ) {
        this.states = java.util.Objects.requireNonNull(states, "states");
        this.evidence = java.util.Objects.requireNonNull(evidence, "evidence");
        this.reviews = java.util.Objects.requireNonNull(reviews, "reviews");
        this.readiness = java.util.Objects.requireNonNull(readiness, "readiness");
        this.bootstrap = java.util.Objects.requireNonNull(bootstrap, "bootstrap");
        this.materializations = java.util.Objects.requireNonNull(materializations, "materializations");
        this.controls = java.util.Objects.requireNonNull(controls, "controls");
        this.releases = java.util.Objects.requireNonNull(releases, "releases");
    }

    public Mono<Outcome> advance(Work work) {
        if (work == null || work.lease() == null || work.goldenDatasetId() == null) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_WORK_INVALID"));
        }
        return states.history(work.lease(), work.goldenDatasetId()).collectList().flatMap(history -> {
            Attempt terminal = durableTerminalFailure(history);
            if (terminal != null) {
                return Mono.just(Outcome.terminal(terminal.stage(), terminal.failureCode()));
            }
            return begin(work, Stage.ANNOTATION).flatMap(attempt ->
                attempt.state() == State.SUCCEEDED
                    ? advanceAdjudication(work)
                    : advanceAnnotation(work, attempt)
            );
        }).switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_OUTCOME_MISSING")));
    }

    private Mono<Outcome> advanceAnnotation(Work work, Attempt attempt) {
        return evidence.dataset(work.lease(), work.goldenDatasetId()).flatMap(progress -> {
            String terminal = annotationTerminalFailure(progress);
            if (terminal != null) {
                return fail(work, attempt, terminal);
            }
            // A process may have died after the native wave/readiness commit and
            // before this top-level transition. Reconcile that exact DB fact;
            // never regenerate a wave or redispatch a request.
            if (readyAndAdjudicated(progress)) {
                return succeed(work, attempt, annotationOutput(work, progress))
                    .thenReturn(Outcome.progressed());
            }
            return bootstrap.initialize(work).flatMap(waveId -> reviews.drain(work.lease(), waveId)
                .flatMap(result -> {
                    if (result.disposition() == PushGoldenReviewWaveCoordinator.Disposition.WAITING) {
                        return Mono.just(Outcome.waitingForEvidence());
                    }
                    if (result.disposition() == PushGoldenReviewWaveCoordinator.Disposition.FAILED) {
                        return fail(work, attempt, safeFailure(result.progress().failureCode(),
                            "GOLDEN_NATIVE_ANNOTATION_FAILED"));
                    }
                    if (result.disposition() != PushGoldenReviewWaveCoordinator.Disposition.ANNOTATED) {
                        return Mono.just(Outcome.progressed());
                    }
                    return readiness.assess(work.lease(), waveId)
                        .then(bootstrap.advance(work, waveId))
                        .then(evidence.dataset(work.lease(), work.goldenDatasetId()))
                        .flatMap(afterAssessment -> {
                            String afterTerminal = annotationTerminalFailure(afterAssessment);
                            if (afterTerminal != null) {
                                return fail(work, attempt, afterTerminal);
                            }
                            if (readyAndAdjudicated(afterAssessment)) {
                                return succeed(work, attempt, annotationOutput(work, afterAssessment))
                                    .thenReturn(Outcome.progressed());
                            }
                            // INSUFFICIENT_EVIDENCE with no exhaustion is a committed
                            // multi-wave continuation, not a terminal failure.
                            return Mono.just(Outcome.progressed());
                        });
                }));
        });
    }

    private Mono<Outcome> advanceAdjudication(Work work) {
        return begin(work, Stage.ADJUDICATION).flatMap(attempt -> {
            if (attempt.state() == State.SUCCEEDED) {
                return advanceReadiness(work);
            }
            return evidence.dataset(work.lease(), work.goldenDatasetId()).flatMap(progress -> {
                if (!readyAndAdjudicated(progress)) {
                    return fail(work, attempt, "GOLDEN_PIPELINE_ADJUDICATION_EVIDENCE_INCOMPLETE");
                }
                return succeed(work, attempt, adjudicationOutput(work, progress))
                    .thenReturn(Outcome.progressed());
            });
        });
    }

    private Mono<Outcome> advanceReadiness(Work work) {
        return begin(work, Stage.READINESS).flatMap(attempt -> {
            if (attempt.state() == State.SUCCEEDED) {
                return advanceMaterialization(work);
            }
            return evidence.dataset(work.lease(), work.goldenDatasetId()).flatMap(progress -> {
                if (!readyAndAdjudicated(progress) || !hash(progress.readinessHash())) {
                    return fail(work, attempt, "GOLDEN_PIPELINE_READINESS_EVIDENCE_INCOMPLETE");
                }
                return succeed(work, attempt, progress.readinessHash())
                    .thenReturn(Outcome.progressed());
            });
        });
    }

    private Mono<Outcome> advanceMaterialization(Work work) {
        return begin(work, Stage.MATERIALIZE).flatMap(attempt -> {
            if (attempt.state() == State.SUCCEEDED) {
                return advanceControl(work);
            }
            return releases.findContext(work.lease().projectId(), work.goldenDatasetId())
                .flatMap(context -> {
                    if (materialized(context)) {
                        return succeed(work, attempt, context.releaseHash()).thenReturn(Outcome.progressed());
                    }
                    return evidence.dataset(work.lease(), work.goldenDatasetId()).flatMap(progress -> {
                        if (!readyAndAdjudicated(progress) || progress.waveId() == null) {
                            return fail(work, attempt, "GOLDEN_PIPELINE_MATERIALIZATION_READINESS_MISSING");
                        }
                        return materializations.resumePrepared(work).defaultIfEmpty(false)
                            .flatMap(resumed -> resumed ? Mono.empty()
                                : materializations.materialize(work, progress.waveId()))
                            .then(releases.findContext(work.lease().projectId(), work.goldenDatasetId()))
                            .flatMap(materialized -> materialized(materialized)
                                ? succeed(work, attempt, materialized.releaseHash()).thenReturn(Outcome.progressed())
                                : fail(work, attempt, "GOLDEN_PIPELINE_MATERIALIZATION_EVIDENCE_MISSING"));
                    });
                })
                .switchIfEmpty(fail(work, attempt, "GOLDEN_PIPELINE_MATERIALIZATION_CONTEXT_MISSING"));
        });
    }

    private Mono<Outcome> advanceControl(Work work) {
        return begin(work, Stage.CONTROL).flatMap(attempt -> {
            if (attempt.state() == State.SUCCEEDED) {
                return advanceDecision(work);
            }
            return controls.drain(work)
                .defaultIfEmpty(PushGoldenNativeControlService.Disposition.WAITING)
                .flatMap(disposition -> evidence.control(work.lease(), work.goldenDatasetId())
                    .flatMap(progress -> {
                        if ("FAILED".equals(progress.controlState())) {
                            return fail(work, attempt, safeFailure(progress.controlFailureCode(),
                                "GOLDEN_NATIVE_CONTROL_FAILED"));
                        }
                        if (nativeControlPassedToSuccessor(progress)) {
                            return succeed(work, attempt, controlOutput(work, progress))
                                .thenReturn(Outcome.progressed());
                        }
                        if (disposition == PushGoldenNativeControlService.Disposition.FAILED) {
                            return fail(work, attempt, safeFailure(progress.controlFailureCode(),
                                "GOLDEN_NATIVE_CONTROL_FAILED"));
                        }
                        return Mono.just(disposition == PushGoldenNativeControlService.Disposition.WAITING
                            ? Outcome.waitingForEvidence() : Outcome.progressed());
                    })
                    .switchIfEmpty(disposition == PushGoldenNativeControlService.Disposition.FAILED
                        ? fail(work, attempt, "GOLDEN_PIPELINE_CONTROL_EVIDENCE_MISSING")
                        : Mono.just(Outcome.waitingForEvidence())));
        });
    }

    private Mono<Outcome> advanceDecision(Work work) {
        return begin(work, Stage.DECISION).flatMap(attempt -> {
            if (attempt.state() == State.SUCCEEDED) {
                return advanceManifest(work);
            }
            return evidence.control(work.lease(), work.goldenDatasetId()).flatMap(progress -> {
                if ("CONTROL_FAILED".equals(progress.successorState())) {
                    return fail(work, attempt, safeFailure(progress.successorFailureCode(),
                        "GOLDEN_WORKING_INDEPENDENT_CONTROL_FAILED"));
                }
                if (("CONTROL_PASSED".equals(progress.successorState()) || "RELEASED".equals(progress.successorState()))
                    && "APPROVED".equals(progress.successorDecision())) {
                    return succeed(work, attempt, decisionOutput(work, progress)).thenReturn(Outcome.progressed());
                }
                return Mono.just(Outcome.waitingForEvidence());
            }).switchIfEmpty(Mono.just(Outcome.waitingForEvidence()));
        });
    }

    private Mono<Outcome> advanceManifest(Work work) {
        return begin(work, Stage.MANIFEST).flatMap(attempt -> {
            if (attempt.state() == State.SUCCEEDED) {
                return completeNativeProjection(work);
            }
            return evidence.control(work.lease(), work.goldenDatasetId()).flatMap(progress -> {
                if ("CONTROL_FAILED".equals(progress.successorState())) {
                    return fail(work, attempt, safeFailure(progress.successorFailureCode(),
                        "GOLDEN_WORKING_INDEPENDENT_CONTROL_FAILED"));
                }
                if ("RELEASED".equals(progress.successorState()) && hash(progress.successorReleaseHash())) {
                    return succeed(work, attempt, progress.successorReleaseHash())
                        .then(completeNativeProjection(work));
                }
                return Mono.just(Outcome.waitingForEvidence());
            }).switchIfEmpty(Mono.just(Outcome.waitingForEvidence()));
        });
    }

    private Mono<Outcome> completeNativeProjection(Work work) {
        return controls.drain(work)
            .defaultIfEmpty(PushGoldenNativeControlService.Disposition.WAITING)
            .map(disposition -> disposition == PushGoldenNativeControlService.Disposition.COMPLETED
                ? Outcome.progressed() : Outcome.waitingForEvidence());
    }

    private Mono<Attempt> begin(Work work, Stage stage) {
        return inputHash(work, stage).flatMap(input -> states.start(
            work.lease(), work.goldenDatasetId(), stage, input
        ));
    }

    private Mono<String> inputHash(Work work, Stage stage) {
        Stage previous = previous(stage);
        return states.history(work.lease(), work.goldenDatasetId())
            .filter(attempt -> attempt.stage() == previous && attempt.state() == State.SUCCEEDED)
            .reduce((left, right) -> left.attempt() >= right.attempt() ? left : right)
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_INPUT_PREDECESSOR_MISSING")))
            .flatMap(prior -> hash(prior.outputSha256())
                ? Mono.just(PushEvaluatorQualityPolicyService.sha256Text(
                    "golden-pipeline-stage-input-v1:" + work.lease().runId() + ':'
                        + work.goldenDatasetId() + ':' + stage.name() + ':' + prior.outputSha256()
                ))
                : Mono.error(failure("GOLDEN_PIPELINE_STAGE_INPUT_PREDECESSOR_HASH_INVALID")));
    }

    private Mono<Void> succeed(Work work, Attempt attempt, String outputHash) {
        if (!hash(outputHash)) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_OUTPUT_HASH_INVALID"));
        }
        return states.succeed(work.lease(), work.goldenDatasetId(), attempt.stage(), attempt.attempt(), outputHash).then();
    }

    private Mono<Outcome> fail(Work work, Attempt attempt, String code) {
        String failure = safeFailure(code, "GOLDEN_PIPELINE_STAGE_FAILED");
        return states.fail(work.lease(), work.goldenDatasetId(), attempt.stage(), attempt.attempt(), failure)
            .thenReturn(Outcome.terminal(attempt.stage(), failure));
    }

    private static Stage previous(Stage stage) {
        return switch (stage) {
            case ANNOTATION -> Stage.IMPORT;
            case ADJUDICATION -> Stage.ANNOTATION;
            case READINESS -> Stage.ADJUDICATION;
            case MATERIALIZE -> Stage.READINESS;
            case CONTROL -> Stage.MATERIALIZE;
            case DECISION -> Stage.CONTROL;
            case MANIFEST -> Stage.DECISION;
            default -> throw new IllegalArgumentException("No workflow predecessor for " + stage);
        };
    }

    /**
     * A FAILED stage is written only for an evidence-backed terminal outcome.
     * If the JVM dies before the worker projects that outcome to the dataset,
     * the next fenced owner must finish that same terminal path instead of
     * starting a second logical operation.
     */
    private static Attempt durableTerminalFailure(List<Attempt> history) {
        Attempt terminal = null;
        for (Attempt candidate : history) {
            if (candidate.state() != State.FAILED || !validFailure(candidate.failureCode())
                || hasNewerAttempt(history, candidate)) {
                continue;
            }
            if (terminal == null || candidate.stage().rank() < terminal.stage().rank()) {
                terminal = candidate;
            }
        }
        return terminal;
    }

    private static boolean hasNewerAttempt(List<Attempt> history, Attempt candidate) {
        return history.stream().anyMatch(other -> other.stage() == candidate.stage()
            && other.attempt() > candidate.attempt());
    }

    private static boolean readyAndAdjudicated(DatasetProgress progress) {
        return "READY_TO_PUBLISH".equals(progress.datasetStatus())
            && "READY".equals(progress.waveStatus())
            && progress.waveId() != null
            && hash(progress.waveSelectionHash())
            && progress.selectedSize() > 0
            && progress.selectedSize() == progress.adjudicatedSize()
            && hash(progress.readinessHash());
    }

    private static boolean materialized(PushGoldenDatasetReleasePort.ReleaseContext context) {
        return context.candidateId() != null && context.datasetId() != null && context.revisionId() != null
            && hash(context.releaseHash());
    }

    private static boolean nativeControlPassedToSuccessor(ControlProgress progress) {
        return progress.successorId() != null && progress.nativeControlRunId() != null
            && "COMPLETED".equals(progress.nativeControlRunStatus());
    }

    private static String annotationOutput(Work work, DatasetProgress progress) {
        return output("annotation", work, progress.waveId(), progress.waveSelectionHash(), progress.readinessHash(),
            Integer.toString(progress.selectedSize()), Integer.toString(progress.adjudicatedSize()));
    }

    private static String adjudicationOutput(Work work, DatasetProgress progress) {
        return output("adjudication", work, progress.waveId(), progress.waveSelectionHash(),
            Integer.toString(progress.selectedSize()), Integer.toString(progress.adjudicatedSize()));
    }

    private static String controlOutput(Work work, ControlProgress progress) {
        return output("control", work, progress.controlId(), progress.nativeControlRunId(), progress.successorId());
    }

    private static String decisionOutput(Work work, ControlProgress progress) {
        return output("decision", work, progress.successorId(), progress.successorDecision());
    }

    private static String output(String kind, Work work, Object... facts) {
        StringBuilder value = new StringBuilder("golden-pipeline-stage-output-v1:")
            .append(kind).append(':').append(work.lease().runId()).append(':').append(work.goldenDatasetId());
        for (Object fact : facts) {
            value.append(':').append(fact);
        }
        return PushEvaluatorQualityPolicyService.sha256Text(value.toString());
    }

    private static String annotationTerminalFailure(DatasetProgress progress) {
        if (validFailure(progress.exhaustionFailureCode())) {
            return progress.exhaustionFailureCode();
        }
        return "FAILED".equals(progress.pipelineStatus())
            ? safeFailure(progress.pipelineFailureCode(), "GOLDEN_NATIVE_ANNOTATION_FAILED") : null;
    }

    private static String safeFailure(String code, String fallback) {
        return validFailure(code) ? code : fallback;
    }

    private static boolean validFailure(String code) {
        return code != null && FAILURE_CODE.matcher(code).matches();
    }

    private static boolean hash(String value) {
        return value != null && SHA256.matcher(value).matches();
    }

    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, code);
    }
}
