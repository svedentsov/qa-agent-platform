package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationSplit;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.OracleMismatchDiagnostic;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Canonical entry facade for frozen-corpus calibration workflows.
 */
@Component
public final class PushSemanticProviderCalibrationRunner {

    public static final int MAX_ORACLE_MISMATCH_DIAGNOSTICS = 64;

    private final PushSemanticCalibrationScheduler scheduler;
    private final PushSemanticCalibrationHarness harness;
    private final PushSemanticCalibrationDiagnostics diagnostics;
    private final PushProfileSemanticCalibrationWorkflow profileWorkflow;

    public PushSemanticProviderCalibrationRunner(
            PushSemanticProviderRequestFactory requests,
            PushSemanticProviderPort provider,
            PushSemanticProviderResponseGuard responseGuard,
            PushSemanticTaskOutputDecoder decoder,
            PushSemanticOutputValidator outputValidator,
            PushEvidenceGroundingValidator groundingValidator,
            PushSemanticTaskContractRegistry contracts,
            PushSemanticCalibrationHarness harness
    ) {
        this(
                requests,
                provider,
                responseGuard,
                decoder,
                outputValidator,
                groundingValidator,
                contracts,
                harness,
                CalibrationProgressListener.NO_OP
        );
    }

    public PushSemanticProviderCalibrationRunner(
            PushSemanticProviderRequestFactory requests,
            PushSemanticProviderPort provider,
            PushSemanticProviderResponseGuard responseGuard,
            PushSemanticTaskOutputDecoder decoder,
            PushSemanticOutputValidator outputValidator,
            PushEvidenceGroundingValidator groundingValidator,
            PushSemanticTaskContractRegistry contracts,
            PushSemanticCalibrationHarness harness,
            CalibrationProgressListener progress
    ) {
        this(
                new PushSemanticCalibrationScheduler(
                        new PushSemanticCalibrationProviderExecutor(
                                requests,
                                provider,
                                responseGuard,
                                decoder,
                                outputValidator,
                                groundingValidator,
                                contracts
                        ),
                        contracts,
                        new PushSemanticCalibrationWorkPlanner(),
                        new PushSemanticCalibrationObservationEvaluator(),
                        progress
                ),
                harness
        );
    }

    @Autowired
    PushSemanticProviderCalibrationRunner(
            PushSemanticCalibrationScheduler scheduler,
            PushSemanticCalibrationHarness harness
    ) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.harness = Objects.requireNonNull(harness, "harness");
        this.diagnostics = new PushSemanticCalibrationDiagnostics(harness);
        this.profileWorkflow = new PushProfileSemanticCalibrationWorkflow(
                scheduler,
                harness,
                diagnostics
        );
    }

    public Mono<CalibrationTaskRun> calibrate(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            Instant evaluatedAt
    ) {
        PushSemanticCalibrationCorpus requiredCorpus =
                Objects.requireNonNull(corpus, "corpus");
        SemanticTaskType requiredTask = Objects.requireNonNull(
                taskType,
                "taskType"
        );
        String requiredFingerprint = hash(
                modelFingerprint,
                "modelFingerprint"
        );
        Instant requiredEvaluatedAt = Objects.requireNonNull(
                evaluatedAt,
                "evaluatedAt"
        );
        List<CalibrationCase> cases = scheduler.eligibleCases(
                requiredCorpus,
                requiredTask,
                CalibrationSplit.HELD_OUT
        );
        return scheduler.execute(
                requiredCorpus,
                requiredTask,
                requiredFingerprint,
                cases,
                PushSemanticCalibrationHarness.REQUIRED_REPEATS
        ).map(execution -> {
            CalibrationProfileKey profile = scheduler.profile(
                    requiredCorpus,
                    requiredTask,
                    requiredFingerprint
            );
            CalibrationReport report = harness.evaluate(
                    requiredCorpus,
                    profile,
                    execution.observations(),
                    requiredEvaluatedAt
            );
            return new CalibrationTaskRun(
                    profile,
                    report,
                    execution.observations(),
                    diagnostics.summarize(
                            requiredTask,
                            cases,
                            execution.observations()
                    ).diagnostics()
            );
        });
    }

    /** Runs held-out calibration with one exact saved profile instruction. */
    public Mono<CalibrationTaskRun> calibrate(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            Instant evaluatedAt,
            ProfileTaskInstruction profileInstruction,
            ReactiveCalibrationProgressListener progress
    ) {
        return profileWorkflow.calibrate(
                corpus,
                taskType,
                modelFingerprint,
                evaluatedAt,
                profileInstruction,
                progress
        );
    }

    public Mono<CalibrationSmokeRun> smoke(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            int maximumCases,
            int repeats
    ) {
        return smoke(
                corpus,
                taskType,
                modelFingerprint,
                maximumCases,
                repeats,
                CalibrationSplit.HELD_OUT
        );
    }

    /**
     * Runs a tuning-safe smoke over the development split only.
     *
     * <p>Prompt and runtime iteration must use this entry point. The held-out
     * split remains reserved for {@link #calibrate} and the explicit held-out
     * {@link #smoke} verification path.</p>
     */
    public Mono<CalibrationSmokeRun> developmentSmoke(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            int maximumCases,
            int repeats
    ) {
        return smoke(
                corpus,
                taskType,
                modelFingerprint,
                maximumCases,
                repeats,
                CalibrationSplit.DEVELOPMENT
        );
    }

    /** Runs repeatable development diagnostics for one exact profile prompt. */
    public Mono<CalibrationSmokeRun> developmentSmoke(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            int maximumCases,
            int repeats,
            ProfileTaskInstruction profileInstruction,
            ReactiveCalibrationProgressListener progress
    ) {
        return profileWorkflow.developmentSmoke(
                corpus,
                taskType,
                modelFingerprint,
                maximumCases,
                repeats,
                profileInstruction,
                progress
        );
    }

    private Mono<CalibrationSmokeRun> smoke(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            int maximumCases,
            int repeats,
            CalibrationSplit split
    ) {
        PushSemanticCalibrationCorpus requiredCorpus =
                Objects.requireNonNull(corpus, "corpus");
        SemanticTaskType requiredTask = Objects.requireNonNull(
                taskType,
                "taskType"
        );
        CalibrationSplit requiredSplit = Objects.requireNonNull(
                split,
                "split"
        );
        String requiredFingerprint = hash(
                modelFingerprint,
                "modelFingerprint"
        );
        if (maximumCases < 1 || maximumCases > 64
                || repeats < 1
                || repeats
                > PushSemanticCalibrationHarness.REQUIRED_REPEATS) {
            return Mono.error(new IllegalArgumentException(
                    "calibration smoke bounds are invalid"
            ));
        }
        List<CalibrationCase> cases = scheduler.smokeCases(
                scheduler.eligibleCases(
                        requiredCorpus,
                        requiredTask,
                        requiredSplit
                ),
                requiredTask,
                maximumCases
        );
        return scheduler.execute(
                requiredCorpus,
                requiredTask,
                requiredFingerprint,
                cases,
                repeats
        ).map(execution -> {
            var mismatches = diagnostics.summarize(
                    requiredTask,
                    cases,
                    execution.observations()
            );
            return new CalibrationSmokeRun(
                    scheduler.profile(
                            requiredCorpus,
                            requiredTask,
                            requiredFingerprint
                    ),
                    cases.size(),
                    repeats,
                    execution.observations(),
                    execution.failures(),
                    mismatches.caseIds(),
                    mismatches.diagnostics()
            );
        });
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }

    public record CalibrationTaskRun(
            CalibrationProfileKey profile,
            CalibrationReport report,
            List<CalibrationObservation> observations,
            OracleMismatchDiagnostics oracleMismatchDiagnostics
    ) {

        public CalibrationTaskRun {
            profile = Objects.requireNonNull(profile, "profile");
            report = Objects.requireNonNull(report, "report");
            observations = List.copyOf(observations);
            oracleMismatchDiagnostics = Objects.requireNonNull(
                    oracleMismatchDiagnostics,
                    "oracleMismatchDiagnostics"
            );
        }
    }

    @FunctionalInterface
    public interface CalibrationProgressListener {

        CalibrationProgressListener NO_OP = (
                taskType,
                completedObservations,
                totalObservations
        ) -> {
        };

        void onProgress(
                SemanticTaskType taskType,
                int completedObservations,
                int totalObservations
        );
    }

    /** Reactive progress boundary used by durable calibration jobs. */
    @FunctionalInterface
    public interface ReactiveCalibrationProgressListener {

        ReactiveCalibrationProgressListener NO_OP = (
                taskType,
                completedObservations,
                totalObservations
        ) -> Mono.empty();

        Mono<Void> onProgress(
                SemanticTaskType taskType,
                int completedObservations,
                int totalObservations
        );
    }

    public record CalibrationSmokeRun(
            CalibrationProfileKey profile,
            int caseCount,
            int repeatCount,
            List<CalibrationObservation> observations,
            List<SmokeFailure> failures,
            List<String> oracleMismatchCaseIds,
            OracleMismatchDiagnostics oracleMismatchDiagnostics
    ) {

        public CalibrationSmokeRun {
            profile = Objects.requireNonNull(profile, "profile");
            if (caseCount < 1 || repeatCount < 1
                    || observations.size() != caseCount * repeatCount) {
                throw new IllegalArgumentException(
                        "calibration smoke coverage is invalid"
                );
            }
            observations = List.copyOf(observations);
            failures = List.copyOf(failures);
            oracleMismatchCaseIds = List.copyOf(
                    oracleMismatchCaseIds
            );
            oracleMismatchDiagnostics = Objects.requireNonNull(
                    oracleMismatchDiagnostics,
                    "oracleMismatchDiagnostics"
            );
            List<String> mismatchIds = oracleMismatchCaseIds;
            if (oracleMismatchCaseIds.stream().distinct().count()
                    != oracleMismatchCaseIds.size()) {
                throw new IllegalArgumentException(
                        "calibration smoke oracle mismatches are invalid"
                );
            }
            if ((oracleMismatchDiagnostics.totalCount() == 0)
                    != oracleMismatchCaseIds.isEmpty()
                    || oracleMismatchDiagnostics.entries().stream()
                    .anyMatch(value -> !mismatchIds.contains(
                            value.caseId()
                    ))) {
                throw new IllegalArgumentException(
                        "calibration smoke diagnostics are inconsistent"
                );
            }
        }
    }

    /**
     * Per-run diagnostic receipt with a hard cap on retained observations.
     */
    public record OracleMismatchDiagnostics(
            int totalCount,
            List<OracleMismatchDiagnostic> entries
    ) {

        public OracleMismatchDiagnostics {
            entries = List.copyOf(entries).stream()
                    .sorted(Comparator
                            .comparing(
                                    OracleMismatchDiagnostic::caseId
                            )
                            .thenComparingInt(
                                    OracleMismatchDiagnostic::repeatNumber
                            ))
                    .toList();
            if (totalCount < 0
                    || totalCount < entries.size()
                    || (totalCount > 0 && entries.isEmpty())
                    || entries.size()
                    > MAX_ORACLE_MISMATCH_DIAGNOSTICS
                    || entries.stream().distinct().count()
                    != entries.size()) {
                throw new IllegalArgumentException(
                        "oracle mismatch diagnostics exceed safe bounds"
                );
            }
        }

        public boolean truncated() {
            return totalCount > entries.size();
        }
    }

    public record SmokeFailure(
            SemanticTaskType taskType,
            int repeatNumber,
            List<String> caseIds,
            FailureStage stage,
            String failureCode,
            boolean retryExhausted,
            boolean timeout,
            boolean runtimeUnavailable
    ) {

        public SmokeFailure {
            taskType = Objects.requireNonNull(taskType, "taskType");
            caseIds = List.copyOf(caseIds);
            stage = Objects.requireNonNull(stage, "stage");
            if (failureCode == null
                    || !failureCode.matches("[A-Z][A-Z0-9_]{1,95}")) {
                throw new IllegalArgumentException(
                        "calibration smoke failure code is invalid"
                );
            }
            if (repeatNumber < 1
                    || repeatNumber
                    > PushSemanticCalibrationHarness.REQUIRED_REPEATS
                    || caseIds.isEmpty()) {
                throw new IllegalArgumentException(
                        "calibration smoke failure binding is invalid"
                );
            }
        }
    }

    public enum FailureStage {
        REQUEST,
        PROVIDER,
        RESPONSE_GUARD,
        DECODE,
        REFERENCE_VALIDATION,
        GROUNDING
    }

}
