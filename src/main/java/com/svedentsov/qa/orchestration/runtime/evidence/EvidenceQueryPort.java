package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/** Read boundary owned by the evidence context whose records it returns. */
interface EvidenceQueryPort {

    Flux<AgentRuntimeEvidenceRecord> evidenceForRun(UUID runId);

    Mono<Boolean> hasEvidenceForRun(UUID runId);

    Mono<Boolean> hasEvidenceForRun(AgentRuntimeCorrelationIds correlation);

    Mono<List<AgentRuntimeEvidenceRecord>> evidenceForSelection(
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    );
}
