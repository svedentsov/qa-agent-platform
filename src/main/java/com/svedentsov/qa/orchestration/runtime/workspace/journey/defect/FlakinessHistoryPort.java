package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Читает историю тестов только в переданной области данных.
 */
public interface FlakinessHistoryPort {

    Mono<List<DefectJourneyContracts.FlakinessProfile>> load(
        DefectJourneyContracts.DataScope scope,
        DefectJourneyContracts.VerifiedRunReceipt originalRun
    );
}
