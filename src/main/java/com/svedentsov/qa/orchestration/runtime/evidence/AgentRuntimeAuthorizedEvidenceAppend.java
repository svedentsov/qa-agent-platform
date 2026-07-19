package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;

import java.util.List;
import java.util.Objects;

/** One pre-authorized source/evidence pair for an atomic ledger batch. */
public record AgentRuntimeAuthorizedEvidenceAppend(
        AuthorizedSource authorizedSource,
        AgentRuntimeEvidenceDraft draft,
        List<GroundingClaim> structuredClaims
) {

    public AgentRuntimeAuthorizedEvidenceAppend(
            AuthorizedSource authorizedSource,
            AgentRuntimeEvidenceDraft draft
    ) {
        this(authorizedSource, draft, List.of());
    }

    public AgentRuntimeAuthorizedEvidenceAppend {
        authorizedSource = Objects.requireNonNull(authorizedSource, "authorizedSource");
        draft = Objects.requireNonNull(draft, "draft");
        structuredClaims = List.copyOf(structuredClaims == null ? List.of() : structuredClaims);
    }
}
