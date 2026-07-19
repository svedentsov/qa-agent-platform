package com.svedentsov.qa.orchestration.improvement.contract;

import reactor.core.publisher.Mono;

/** Outbound boundary from review logic to candidate storage. */
public interface ImprovementCandidateSink {

    Mono<ImprovementCandidateReceipt> createOrReuse(ImprovementCandidateDraft draft);
}
