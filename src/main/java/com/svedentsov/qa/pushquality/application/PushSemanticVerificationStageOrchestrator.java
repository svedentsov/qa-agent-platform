package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcome;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .MaterializedStagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StagePlan;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

/** Plans and executes only fresh candidate-verification stages. */
@Component
public final class PushSemanticVerificationStageOrchestrator {

    private static final String PLAN_INCOMPLETE =
            "SEMANTIC_VERIFICATION_PLAN_INCOMPLETE";
    private static final String MATERIALIZATION_FAILED =
            "SEMANTIC_VERIFICATION_MATERIALIZATION_FAILED";

    private final PushSemanticStagePlanner planner;
    private final PushSemanticStageAttemptExecutor attempts;
    private final Clock clock;

    @Autowired
    public PushSemanticVerificationStageOrchestrator(
            PushSemanticStagePlanner planner,
            PushSemanticStageAttemptExecutor attempts
    ) {
        this(planner, attempts, Clock.systemUTC());
    }

    PushSemanticVerificationStageOrchestrator(
            PushSemanticStagePlanner planner,
            PushSemanticStageAttemptExecutor attempts,
            Clock clock
    ) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    Mono<VerificationOutcome> verify(
            EvaluationCommand command,
            List<VerificationCandidate> candidates,
            PushSemanticPlanningBudget budget
    ) {
        return Mono.defer(() -> verifySafely(
                        command,
                        candidates,
                        budget
                ))
                .onErrorResume(ignored -> Mono.just(
                        PushRowSemanticInitialEvaluationService
                                .failedVerification(
                                        command,
                                        null,
                                        List.of(),
                                        candidates,
                                        MATERIALIZATION_FAILED,
                                        true
                                )
                ));
    }

    private Mono<VerificationOutcome> verifySafely(
            EvaluationCommand command,
            List<VerificationCandidate> candidates,
            PushSemanticPlanningBudget budget
    ) {
        StagePlan plan = planner.planVerificationStages(
                PushRowSemanticInitialEvaluationService.planningContext(
                        command
                ),
                command.item(),
                candidates,
                budget,
                clock.instant()
        );
        if (!PushRowSemanticInitialEvaluationService.validVerificationPlan(
                command,
                candidates,
                plan
        )) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService
                            .failedVerification(
                                    command,
                                    plan,
                                    List.of(),
                                    candidates,
                                    PLAN_INCOMPLETE,
                                    false
                            )
            );
        }
        if (plan.calls().isEmpty()) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService
                            .completeVerification(
                                    command,
                                    plan,
                                    List.of(),
                                    candidates
                            )
            );
        }
        return planner.materialize(plan)
                .flatMap(materialized -> invokeSequentially(
                        command,
                        materialized,
                        candidates
                ))
                .onErrorResume(ignored -> Mono.just(
                        PushRowSemanticInitialEvaluationService
                                .failedVerification(
                                        command,
                                        plan,
                                        List.of(),
                                        candidates,
                                        MATERIALIZATION_FAILED,
                                        true
                                )
                ));
    }

    private Mono<VerificationOutcome> invokeSequentially(
            EvaluationCommand command,
            MaterializedStagePlan materialized,
            List<VerificationCandidate> candidates
    ) {
        if (!PushRowSemanticInitialEvaluationService
                .validVerificationMaterialization(
                        command,
                        candidates,
                        materialized
                )) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService
                            .failedVerification(
                                    command,
                                    materialized.stagePlan(),
                                    List.of(),
                                    candidates,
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
                        .completeVerification(
                                command,
                                materialized.stagePlan(),
                                receipts,
                                candidates
                        ));
    }
}
