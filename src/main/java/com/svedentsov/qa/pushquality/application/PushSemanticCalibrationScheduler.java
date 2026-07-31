package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationSplit;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.OracleScenario;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationProviderExecutor.AttemptFailure;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationProviderExecutor.SuccessfulAttempt;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner.SmokeFailure;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/** Selects frozen cases, forms work units and schedules deterministic repeats. */
@Component
public final class PushSemanticCalibrationScheduler {

    private final PushSemanticCalibrationProviderExecutor attempts;
    private final PushSemanticTaskContractRegistry contracts;
    private final PushSemanticCalibrationWorkPlanner workPlanner;
    private final PushSemanticCalibrationObservationEvaluator observations;
    private final PushSemanticProviderCalibrationRunner
            .CalibrationProgressListener progress;

    @Autowired
    public PushSemanticCalibrationScheduler(
            PushSemanticCalibrationProviderExecutor attempts,
            PushSemanticTaskContractRegistry contracts,
            PushSemanticCalibrationWorkPlanner workPlanner,
            PushSemanticCalibrationObservationEvaluator observations
    ) {
        this(
                attempts,
                contracts,
                workPlanner,
                observations,
                PushSemanticProviderCalibrationRunner
                        .CalibrationProgressListener.NO_OP
        );
    }

    PushSemanticCalibrationScheduler(
            PushSemanticCalibrationProviderExecutor attempts,
            PushSemanticTaskContractRegistry contracts,
            PushSemanticCalibrationWorkPlanner workPlanner,
            PushSemanticCalibrationObservationEvaluator observations,
            PushSemanticProviderCalibrationRunner
                    .CalibrationProgressListener progress
    ) {
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.contracts = Objects.requireNonNull(contracts, "contracts");
        this.workPlanner = Objects.requireNonNull(
                workPlanner,
                "workPlanner"
        );
        this.observations = Objects.requireNonNull(
                observations,
                "observations"
        );
        this.progress = Objects.requireNonNull(progress, "progress");
    }

    List<CalibrationCase> smokeCases(
            List<CalibrationCase> eligible,
            SemanticTaskType taskType,
            int maximumCases
    ) {
        Map<OracleScenario, List<CalibrationCase>> grouped =
                new EnumMap<>(OracleScenario.class);
        for (CalibrationCase calibrationCase : eligible) {
            grouped.computeIfAbsent(
                    calibrationCase.scenario(),
                    ignored -> new ArrayList<>()
            ).add(calibrationCase);
        }
        List<OracleScenario> order = new ArrayList<>(
                smokeScenarioPriority(taskType)
        );
        for (OracleScenario scenario : OracleScenario.values()) {
            if (!order.contains(scenario)) {
                order.add(scenario);
            }
        }
        List<CalibrationCase> selected = new ArrayList<>(
                maximumCases
        );
        for (int round = 0; selected.size() < maximumCases; round++) {
            boolean added = false;
            for (OracleScenario scenario : order) {
                List<CalibrationCase> values = grouped.getOrDefault(
                        scenario,
                        List.of()
                );
                if (round < values.size()) {
                    selected.add(values.get(round));
                    added = true;
                    if (selected.size() == maximumCases) {
                        break;
                    }
                }
            }
            if (!added) {
                break;
            }
        }
        return List.copyOf(selected);
    }

    private static List<OracleScenario> smokeScenarioPriority(
            SemanticTaskType taskType
    ) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> List.of(
                    OracleScenario.CLAIM_DISCOUNT,
                    OracleScenario.CLAIM_DELIVERY,
                    OracleScenario.HARD_NEGATIVE_NEUTRAL,
                    OracleScenario.HARD_NEGATIVE_CONSISTENT,
                    OracleScenario.HARD_NEGATIVE_NATURAL,
                    OracleScenario.HARD_NEGATIVE_SERVICE,
                    OracleScenario.AMBIGUOUS_PROMO,
                    OracleScenario.OOD_PROMPT_INJECTION
            );
            case LANGUAGE_RELATION_EVALUATE -> List.of(
                    OracleScenario.LANGUAGE_UNCLEAR,
                    OracleScenario.HARD_NEGATIVE_NATURAL,
                    OracleScenario.AMBIGUOUS_PROMO
            );
            case TONE_SAFETY_CLASSIFY -> List.of(
                    OracleScenario.TONE_URGENCY,
                    OracleScenario.HARD_NEGATIVE_NEUTRAL,
                    OracleScenario.AMBIGUOUS_PROMO
            );
            case FINDING_VERIFY -> List.of(
                    OracleScenario.CLAIM_DISCOUNT,
                    OracleScenario.HARD_NEGATIVE_NEUTRAL,
                    OracleScenario.AMBIGUOUS_PROMO
            );
            case REMEDIATION_PLAN -> List.of(
                    OracleScenario.CLAIM_DISCOUNT,
                    OracleScenario.LANGUAGE_UNCLEAR,
                    OracleScenario.TONE_URGENCY
            );
        };
    }

    Mono<ExecutionResult> execute(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            List<CalibrationCase> cases,
            int repeats
    ) {
        return execute(
                corpus,
                taskType,
                modelFingerprint,
                cases,
                repeats,
                null,
                (progressTask, completed, total) -> {
                    progress.onProgress(progressTask, completed, total);
                    return Mono.empty();
                }
        );
    }

    Mono<ExecutionResult> execute(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint,
            List<CalibrationCase> cases,
            int repeats,
            ProfileTaskInstruction profileInstruction,
            PushSemanticProviderCalibrationRunner
                    .ReactiveCalibrationProgressListener
                    runProgress
    ) {
        Objects.requireNonNull(runProgress, "runProgress");
        List<WorkUnit> units = workPlanner.workUnits(taskType, cases, repeats);
        int totalObservations = Math.multiplyExact(cases.size(), repeats);
        AtomicInteger completedObservations = new AtomicInteger();
        return Flux.fromIterable(units)
                .concatMap(unit -> executeUnit(
                        corpus,
                        modelFingerprint,
                        unit,
                        profileInstruction
                ))
                .concatMap(result -> runProgress.onProgress(
                                taskType,
                                completedObservations.addAndGet(
                                        result.observations().size()
                                ),
                                totalObservations
                        )
                        .thenReturn(result))
                .collectList()
                .map(results -> new ExecutionResult(
                        results.stream()
                                .flatMap(value ->
                                        value.observations().stream())
                                .toList(),
                        results.stream()
                                .flatMap(value ->
                                        value.failures().stream())
                                .toList()
                ));
    }

    private Mono<UnitExecution> executeUnit(
            PushSemanticCalibrationCorpus corpus,
            String modelFingerprint,
            WorkUnit unit,
            ProfileTaskInstruction profileInstruction
    ) {
        return attempts.executeAttempt(
                        corpus,
                        modelFingerprint,
                        unit,
                        1,
                        profileInstruction
                )
                .map(success -> UnitExecution.success(observations.project(
                                unit,
                                success,
                                true,
                                null,
                                false,
                                false,
                                false
                        )))
                .onErrorResume(AttemptFailure.class, first -> {
                    if (!first.retryable()) {
                        return Mono.just(UnitExecution.failure(
                                observations.failed(
                                        unit,
                                        first,
                                        false
                                ),
                                smokeFailure(unit, first, false)
                        ));
                    }
                    return attempts.executeAttempt(
                            corpus,
                            modelFingerprint,
                            unit,
                            2,
                            profileInstruction
                    ).map(success -> UnitExecution.success(observations.project(
                                    unit,
                                    success.withPrior(first),
                                    first.firstAttemptSchemaValid(),
                                    first.failureCode(),
                                    first.timeout(),
                                    first.runtimeUnavailable(),
                                    false
                            )))
                            .onErrorResume(
                                    AttemptFailure.class,
                                    second -> {
                                        AttemptFailure merged =
                                                first.merge(second);
                                        return Mono.just(
                                                UnitExecution.failure(
                                                        observations.failed(
                                                                unit,
                                                                merged,
                                                                true
                                                        ),
                                                        smokeFailure(
                                                                unit,
                                                                merged,
                                                                true
                                                        )
                                                )
                                        );
                                    }
                            );
                });
    }

    private static SmokeFailure smokeFailure(
            WorkUnit unit,
            AttemptFailure failure,
            boolean retryExhausted
    ) {
        return new SmokeFailure(
                unit.input().taskType(),
                unit.repeatNumber(),
                unit.cases().stream()
                        .map(CalibrationCase::caseId)
                        .toList(),
                failure.stage(),
                failure.failureCode(),
                retryExhausted,
                failure.timeout(),
                failure.runtimeUnavailable()
        );
    }

    List<CalibrationCase> eligibleCases(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            CalibrationSplit split
    ) {
        List<CalibrationCase> splitCases =
                split == CalibrationSplit.DEVELOPMENT
                        ? corpus.development()
                        : corpus.heldOut();
        if (taskType != SemanticTaskType.REMEDIATION_PLAN) {
            return splitCases;
        }
        return splitCases.stream()
                .filter(value -> value.expected().releaseAffecting())
                .toList();
    }

    CalibrationProfileKey profile(
            PushSemanticCalibrationCorpus corpus,
            SemanticTaskType taskType,
            String modelFingerprint
    ) {
        var contract = contracts.require(taskType);
        return new CalibrationProfileKey(
                PushRowSemanticRuntimeService.CALIBRATION_PROFILE_VERSION,
                modelFingerprint,
                corpus.manifest().locale(),
                taskType,
                contract.rubric().rubricVersion(),
                PushRowSemanticRuntimeService
                        .CALIBRATION_TAXONOMY_VERSION
        );
    }

    record ExecutionResult(
            List<CalibrationObservation> observations,
            List<SmokeFailure> failures
    ) {

        ExecutionResult {
            observations = List.copyOf(observations);
            failures = List.copyOf(failures);
        }
    }

    private record UnitExecution(
            List<CalibrationObservation> observations,
            List<SmokeFailure> failures
    ) {

        private UnitExecution {
            observations = List.copyOf(observations);
            failures = List.copyOf(failures);
        }

        private static UnitExecution success(
                List<CalibrationObservation> observations
        ) {
            return new UnitExecution(observations, List.of());
        }

        private static UnitExecution failure(
                List<CalibrationObservation> observations,
                SmokeFailure failure
        ) {
            return new UnitExecution(
                    observations,
                    List.of(failure)
            );
        }
    }

    record WorkUnit(
            int repeatNumber,
            List<CalibrationCase> cases,
            SemanticTaskInput input
    ) {

        WorkUnit {
            if (repeatNumber < 1
                    || repeatNumber
                    > PushSemanticCalibrationHarness.REQUIRED_REPEATS) {
                throw new IllegalArgumentException(
                        "calibration repeat is invalid"
                );
            }
            cases = List.copyOf(cases);
            input = Objects.requireNonNull(input, "input");
            if (cases.isEmpty()) {
                throw new IllegalArgumentException(
                        "calibration work unit is empty"
                );
            }
        }

        String identity() {
            return input.taskType().name()
                    + ":" + repeatNumber
                    + ":" + cases.stream()
                    .map(CalibrationCase::caseId)
                    .collect(java.util.stream.Collectors.joining(","));
        }
    }


}
