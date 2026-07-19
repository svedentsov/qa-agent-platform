package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;

/**
 * Возвращает типизированную причину; отсутствие надёжного вывода представляется Optional.empty().
 */
public interface RootCauseAnalyzerPort {

    Mono<Optional<DefectJourneyContracts.RootCauseAssessment>> assess(
        DefectJourneyContracts.DataScope scope,
        DefectJourneyContracts.VerifiedRunReceipt originalRun,
        List<DefectJourneyContracts.FailureCluster> clusters
    );
}
