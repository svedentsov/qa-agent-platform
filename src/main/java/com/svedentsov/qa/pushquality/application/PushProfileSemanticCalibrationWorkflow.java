package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus
        .CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus
        .CalibrationSplit;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness
        .CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness
        .CalibrationReport;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner
        .CalibrationSmokeRun;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner
        .CalibrationTaskRun;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner
        .ReactiveCalibrationProgressListener;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Executes calibration against one exact saved profile prompt instruction. */
final class PushProfileSemanticCalibrationWorkflow {

    private final PushSemanticCalibrationScheduler scheduler;
    private final PushSemanticCalibrationHarness harness;
    private final PushSemanticCalibrationDiagnostics diagnostics;

    PushProfileSemanticCalibrationWorkflow(
            PushSemanticCalibrationScheduler scheduler,
            PushSemanticCalibrationHarness harness,
            PushSemanticCalibrationDiagnostics diagnostics
    ) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.harness = Objects.requireNonNull(harness, "harness");
        this.diagnostics = Objects.requireNonNull(
                diagnostics,
                "diagnostics"
        );
    }

    Mono<CalibrationTaskRun> calibrate(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            Instant evaluatedAt,
            ProfileTaskInstruction profileInstruction,
            ReactiveCalibrationProgressListener progress
    ) {
        PushSemanticCalibrationCorpus requiredCorpus =
                Objects.requireNonNull(corpus, "corpus");
        SemanticTaskType requiredTask = Objects.requireNonNull(
                taskType,
                "taskType"
        );
        ProfileTaskInstruction requiredInstruction = Objects.requireNonNull(
                profileInstruction,
                "profileInstruction"
        );
        if (requiredInstruction.taskType() != requiredTask) {
            return Mono.error(new IllegalArgumentException(
                    "Profile instruction task does not match calibration task"
            ));
        }
        String requiredFingerprint = hash(modelFingerprint);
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
                PushSemanticCalibrationHarness.REQUIRED_REPEATS,
                requiredInstruction,
                Objects.requireNonNull(progress, "progress")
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

    Mono<CalibrationSmokeRun> developmentSmoke(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            int maximumCases,
            int repeats,
            ProfileTaskInstruction profileInstruction,
            ReactiveCalibrationProgressListener progress
    ) {
        PushSemanticCalibrationCorpus requiredCorpus =
                Objects.requireNonNull(corpus, "corpus");
        SemanticTaskType requiredTask = Objects.requireNonNull(
                taskType,
                "taskType"
        );
        ProfileTaskInstruction requiredInstruction = Objects.requireNonNull(
                profileInstruction,
                "profileInstruction"
        );
        if (requiredInstruction.taskType() != requiredTask) {
            return Mono.error(new IllegalArgumentException(
                    "Profile instruction task does not match calibration task"
            ));
        }
        String requiredFingerprint = hash(modelFingerprint);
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
                        CalibrationSplit.DEVELOPMENT
                ),
                requiredTask,
                maximumCases
        );
        return scheduler.execute(
                requiredCorpus,
                requiredTask,
                requiredFingerprint,
                cases,
                repeats,
                requiredInstruction,
                Objects.requireNonNull(progress, "progress")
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

    private static String hash(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    "modelFingerprint must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }
}
