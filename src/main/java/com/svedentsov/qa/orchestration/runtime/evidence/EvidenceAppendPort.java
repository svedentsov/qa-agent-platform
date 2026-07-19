package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import reactor.core.publisher.Mono;

import java.util.List;

/** Append-only evidence writer owned by the context whose records it exposes. */
interface EvidenceAppendPort {

    Mono<AgentRuntimeEvidenceRecord> appendAuthorized(
            AuthorizedSource authorizedSource,
            AgentRuntimeEvidenceDraft draft
    );

    Mono<List<AgentRuntimeEvidenceRecord>> appendAuthorizedBatch(
            List<AgentRuntimeAuthorizedEvidenceAppend> batch
    );
}
