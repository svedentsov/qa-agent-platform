package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.assistant.contract.AssistantEvidenceCitation;
import com.svedentsov.qa.rag.domain.model.SourceCitation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Chat presentation mapping for neutral evidence citations. */
final class AssistantCitationProjector {
    private static final String PROVENANCE = "EVIDENCE_LEDGER";

    private AssistantCitationProjector() {
    }

    static List<SourceCitation> project(List<AssistantEvidenceCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return List.of();
        }
        return citations.stream().map(AssistantCitationProjector::project).toList();
    }

    private static SourceCitation project(AssistantEvidenceCitation citation) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provenance", PROVENANCE);
        metadata.put("citationId", citation.citationId().toString());
        metadata.put("assistantMessageId", citation.assistantMessageId().toString());
        metadata.put("ordinal", citation.ordinal());
        metadata.put("evidenceId", citation.evidenceId().toString());
        metadata.put("sourceId", citation.sourceId().toString());
        metadata.put("versionId", citation.versionId().toString());
        metadata.put("contentHash", citation.contentHash());
        return new SourceCitation(
                citation.sourceName(),
                citation.excerpt(),
                metadata,
                citation.chunkId(),
                citation.score() == null ? null : citation.score().floatValue()
        );
    }
}
