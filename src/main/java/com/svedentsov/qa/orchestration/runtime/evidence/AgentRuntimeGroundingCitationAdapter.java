package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.grounding.GroundingCitation;

import java.util.Objects;

/** Maps the neutral citation contract to the runtime compatibility record and back. */
public final class AgentRuntimeGroundingCitationAdapter {

    private AgentRuntimeGroundingCitationAdapter() {
    }

    public static GroundingCitation toGrounding(AgentRuntimeCitation citation) {
        AgentRuntimeCitation value = Objects.requireNonNull(citation, "citation");
        return new GroundingCitation(
                value.citationId(),
                value.assistantMessageId(),
                value.ordinal(),
                value.evidenceId(),
                value.sourceId(),
                value.versionId(),
                value.chunkId(),
                value.contentHash(),
                value.excerpt(),
                value.sourceName(),
                value.score()
        );
    }

    public static AgentRuntimeCitation toRuntime(GroundingCitation citation) {
        GroundingCitation value = Objects.requireNonNull(citation, "citation");
        return new AgentRuntimeCitation(
                value.citationId(),
                value.assistantMessageId(),
                value.ordinal(),
                value.evidenceId(),
                value.sourceId(),
                value.versionId(),
                value.chunkId(),
                value.contentHash(),
                value.excerpt(),
                value.sourceName(),
                value.score()
        );
    }
}
