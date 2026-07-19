package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;

/**
 * Строит безопасный план воспроизведения из ссылок на защищённые артефакты.
 */
public interface ReproductionPlannerPort {

    Mono<Optional<DefectJourneyContracts.ReproductionRecipe>> plan(
        DefectJourneyContracts.DataScope scope,
        DefectJourneyContracts.VerifiedRunReceipt originalRun,
        List<DefectJourneyContracts.FailureCluster> clusters,
        DefectJourneyContracts.RootCauseAssessment rootCause
    );
}
