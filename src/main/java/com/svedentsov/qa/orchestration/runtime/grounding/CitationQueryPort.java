package com.svedentsov.qa.orchestration.runtime.grounding;

import reactor.core.publisher.Flux;

import java.util.List;
import java.util.UUID;

/** Read-only citation-link boundary. */
public interface CitationQueryPort {

    Flux<GroundingCitation> groundingCitationsForMessage(UUID assistantMessageId);

    Flux<GroundingCitation> groundingCitationsForMessages(List<UUID> assistantMessageIds);
}
