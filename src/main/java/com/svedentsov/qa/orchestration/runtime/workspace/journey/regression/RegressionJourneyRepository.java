package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

import java.util.UUID;

/** Хранилище только на добавление для снимка J2 и проверенной CI-квитанции. */
public interface RegressionJourneyRepository {
    Mono<RegressionContracts.RegressionAssessment> appendAssessment(
        RegressionContracts.RegressionAssessment assessment
    );

    Mono<RegressionContracts.VerifiedCiReceipt> appendCiReceipt(
        UUID journeyId,
        String idempotencyKey,
        RegressionContracts.VerifiedCiReceipt receipt
    );
}
