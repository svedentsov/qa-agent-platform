package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticResultReducer
        .AcceptedCandidate;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .MaterializedStagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StagePlan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

/** Plans and executes only bounded remediation-selection stages. */
@Component
public final class PushSemanticRemediationStageOrchestrator {

    private static final String PLAN_INCOMPLETE =
            "SEMANTIC_REMEDIATION_PLAN_INCOMPLETE";
    private static final String MATERIALIZATION_FAILED =
            "SEMANTIC_REMEDIATION_MATERIALIZATION_FAILED";

    private final PushSemanticStagePlanner planner;
    private final PushSemanticStageAttemptExecutor attempts;
    private final Clock clock;

    @Autowired
    public PushSemanticRemediationStageOrchestrator(
            PushSemanticStagePlanner planner,
            PushSemanticStageAttemptExecutor attempts
    ) {
        this(planner, attempts, Clock.systemUTC());
    }

    PushSemanticRemediationStageOrchestrator(
            PushSemanticStagePlanner planner,
            PushSemanticStageAttemptExecutor attempts,
            Clock clock
    ) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    Mono<RemediationOutcome> remediate(
            EvaluationCommand command,
            List<AcceptedCandidate> accepted,
            PushSemanticPlanningBudget budget
    ) {
        return Mono.defer(() -> remediateSafely(
                        command,
                        accepted,
                        budget
                ))
                .onErrorResume(ignored -> Mono.just(
                        PushRowSemanticInitialEvaluationService
                                .failedRemediation(
                                        command,
                                        null,
                                        List.of(),
                                        accepted,
                                        MATERIALIZATION_FAILED,
                                        true
                                )
                ));
    }

    private Mono<RemediationOutcome> remediateSafely(
            EvaluationCommand command,
            List<AcceptedCandidate> accepted,
            PushSemanticPlanningBudget budget
    ) {
        StagePlan plan = planner.planRemediationStages(
                PushRowSemanticInitialEvaluationService.planningContext(
                        command
                ),
                command.item(),
                accepted.stream()
                        .map(AcceptedCandidate::validatedFinding)
                        .toList(),
                budget,
                clock.instant()
        );
        if (!PushRowSemanticInitialEvaluationService.validRemediationPlan(
                command,
                accepted,
                plan
        )) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService
                            .failedRemediation(
                                    command,
                                    plan,
                                    List.of(),
                                    accepted,
                                    PLAN_INCOMPLETE,
                                    false
                            )
            );
        }
        if (plan.calls().isEmpty()) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService
                            .completeRemediation(
                                    command,
                                    plan,
                                    List.of(),
                                    accepted
                            )
            );
        }
        return planner.materialize(plan)
                .flatMap(materialized -> invokeSequentially(
                        command,
                        materialized,
                        accepted
                ))
                .onErrorResume(ignored -> Mono.just(
                        PushRowSemanticInitialEvaluationService
                                .failedRemediation(
                                        command,
                                        plan,
                                        List.of(),
                                        accepted,
                                        MATERIALIZATION_FAILED,
                                        true
                                )
                ));
    }

    private Mono<RemediationOutcome> invokeSequentially(
            EvaluationCommand command,
            MaterializedStagePlan materialized,
            List<AcceptedCandidate> accepted
    ) {
        if (!PushRowSemanticInitialEvaluationService
                .validRemediationMaterialization(
                        command,
                        accepted,
                        materialized
                )) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService
                            .failedRemediation(
                                    command,
                                    materialized.stagePlan(),
                                    List.of(),
                                    accepted,
                                    MATERIALIZATION_FAILED,
                                    false
                            )
            );
        }
        return Flux.range(0, materialized.stagePlan().calls().size())
                .concatMap(index -> attempts.execute(
                        command,
                        materialized.stagePlan().calls().get(index),
                        materialized.batches().get(index)
                ).map(PushRowSemanticInitialEvaluationService.StageReceipt
                        ::from))
                .takeUntil(receipt -> receipt.status() == StageStatus.FAILED)
                .collectList()
                .map(receipts -> PushRowSemanticInitialEvaluationService
                        .completeRemediation(
                                command,
                                materialized.stagePlan(),
                                receipts,
                                accepted
                        ));
    }
}
