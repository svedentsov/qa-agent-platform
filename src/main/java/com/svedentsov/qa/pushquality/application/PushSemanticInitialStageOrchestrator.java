package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.Outcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .MaterializedStagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StagePlan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

/** Plans and executes only the initial semantic candidate stages. */
@Component
public final class PushSemanticInitialStageOrchestrator {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            PushSemanticInitialStageOrchestrator.class
    );

    private static final String PLAN_INCOMPLETE =
            "SEMANTIC_INITIAL_PLAN_INCOMPLETE";
    private static final String MATERIALIZATION_FAILED =
            "SEMANTIC_INITIAL_MATERIALIZATION_FAILED";

    private final PushSemanticStagePlanner planner;
    private final PushSemanticStageAttemptExecutor attempts;
    private final Clock clock;

    @Autowired
    public PushSemanticInitialStageOrchestrator(
            PushSemanticStagePlanner planner,
            PushSemanticStageAttemptExecutor attempts
    ) {
        this(planner, attempts, Clock.systemUTC());
    }

    PushSemanticInitialStageOrchestrator(
            PushSemanticStagePlanner planner,
            PushSemanticStageAttemptExecutor attempts,
            Clock clock
    ) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    Mono<Outcome> evaluate(
            EvaluationCommand command,
            PushSemanticPlanningBudget budget
    ) {
        return Mono.defer(() -> evaluateSafely(command, budget))
                .onErrorResume(error -> {
                    logMaterializationFailure(command, error);
                    return Mono.just(
                        PushRowSemanticInitialEvaluationService.failed(
                                command,
                                null,
                                List.of(),
                                MATERIALIZATION_FAILED,
                                true
                        )
                    );
                });
    }

    private Mono<Outcome> evaluateSafely(
            EvaluationCommand command,
            PushSemanticPlanningBudget budget
    ) {
        StagePlan plan = planner.planInitialStages(
                PushRowSemanticInitialEvaluationService.planningContext(
                        command
                ),
                List.of(command.item()),
                command.executionPlan(),
                budget,
                clock.instant()
        );
        if (!PushRowSemanticInitialEvaluationService.validInitialPlan(
                command,
                plan
        )) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService.failed(
                            command,
                            plan,
                            List.of(),
                            PLAN_INCOMPLETE,
                            false
                    )
            );
        }
        return planner.materialize(plan)
                .flatMap(materialized -> invokeSequentially(
                        command,
                        materialized
                ))
                .onErrorResume(error -> {
                    logMaterializationFailure(command, error);
                    return Mono.just(
                        PushRowSemanticInitialEvaluationService.failed(
                                command,
                                plan,
                                List.of(),
                                MATERIALIZATION_FAILED,
                                true
                        )
                    );
                });
    }

    private static void logMaterializationFailure(
            EvaluationCommand command,
            Throwable error
    ) {
        LOGGER.warn(
                "Semantic initial stage materialization failed: "
                        + "projectId={}, runId={}, rowEvaluationId={}, "
                        + "subjectType={}, subjectId={}",
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.evaluationSubjectType(),
                command.evaluationSubjectId(),
                error
        );
    }

    private Mono<Outcome> invokeSequentially(
            EvaluationCommand command,
            MaterializedStagePlan materialized
    ) {
        if (!PushRowSemanticInitialEvaluationService.validMaterialization(
                command,
                materialized
        )) {
            return Mono.just(
                    PushRowSemanticInitialEvaluationService.failed(
                            command,
                            materialized.stagePlan(),
                            List.of(),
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
                .map(receipts ->
                        PushRowSemanticInitialEvaluationService.complete(
                                command,
                                materialized.stagePlan(),
                                receipts
                        ));
    }
}
