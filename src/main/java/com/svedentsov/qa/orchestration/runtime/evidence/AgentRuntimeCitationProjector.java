package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.grounding.GroundingCitation;
import com.svedentsov.qa.rag.domain.model.SourceCitation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Compatibility projection whose authority remains the durable citation/evidence link. */
public final class AgentRuntimeCitationProjector {

    public static final String PROVENANCE = "EVIDENCE_LEDGER";

    private AgentRuntimeCitationProjector() {
    }

    public static List<SourceCitation> project(List<AgentRuntimeCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return List.of();
        }
        return citations.stream()
                .map(AgentRuntimeCitationProjector::project)
                .toList();
    }

    public static SourceCitation project(AgentRuntimeCitation citation) {
        return project(AgentRuntimeGroundingCitationAdapter.toGrounding(citation));
    }

    public static List<SourceCitation> projectGrounding(List<GroundingCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return List.of();
        }
        return citations.stream()
                .map(AgentRuntimeCitationProjector::project)
                .toList();
    }

    /** Presentation adapter; the neutral citation contract itself has no RAG dependency. */
    public static SourceCitation project(GroundingCitation citation) {
        GroundingCitation value = Objects.requireNonNull(citation, "citation");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provenance", PROVENANCE);
        metadata.put("citationId", value.citationId().toString());
        metadata.put("assistantMessageId", value.assistantMessageId().toString());
        metadata.put("ordinal", value.ordinal());
        metadata.put("evidenceId", value.evidenceId().toString());
        metadata.put("sourceId", value.sourceId().toString());
        metadata.put("versionId", value.versionId().toString());
        metadata.put("contentHash", value.contentHash());
        return new SourceCitation(
                value.sourceName(),
                value.excerpt(),
                metadata,
                value.chunkId(),
                value.score() == null ? null : value.score().floatValue()
        );
    }
}
