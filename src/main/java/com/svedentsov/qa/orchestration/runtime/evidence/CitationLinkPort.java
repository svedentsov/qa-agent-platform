package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingCitation;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/** Durable ordered citation-link writer owned by the evidence context. */
interface CitationLinkPort {

    Mono<List<GroundingCitation>> linkEvidenceCitations(
            UUID assistantMessageId,
            List<AgentRuntimeEvidenceRecord> evidence
    );

    Mono<List<GroundingCitation>> linkSelectedEvidenceCitations(
            UUID assistantMessageId,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    );
}
