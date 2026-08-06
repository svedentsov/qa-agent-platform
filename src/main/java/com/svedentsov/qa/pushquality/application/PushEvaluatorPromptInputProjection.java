package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.DictionaryEntry;

import java.util.LinkedHashMap;
import java.util.Map;

/** One canonical visible projection shared by prompt and task fingerprint. */
final class PushEvaluatorPromptInputProjection {

    static final String PROMPT_PROJECTION_VERSION =
            "push-evaluator-prompt-input-projection-v1";
    private static final String REFERENCE_SELECTION_VERSION =
            "push-evaluator-reference-selection-v1";

    private PushEvaluatorPromptInputProjection() {
    }

    static Map<String, Object> reference(
            EvaluatorReferenceMaterial material
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("contentState", material.contentState().name());
        value.put("entries", material.entries().stream()
                .map(PushEvaluatorPromptInputProjection::entry)
                .toList());
        value.put("matchedEntryCount", material.matchedEntryCount());
        value.put("referenceDigest", material.referenceDigest());
        value.put("selectionVersion", REFERENCE_SELECTION_VERSION);
        value.put("source", material.source().name());
        value.put("sourceEntryCount", material.sourceEntryCount());
        value.put("truncated", material.truncated());
        value.put("type", material.type().name());
        value.put("versionRef", material.versionRef());
        return value;
    }

    /** Decision-relevant prompt view; immutable digests stay in lineage. */
    static Map<String, Object> promptReference(
            EvaluatorReferenceMaterial material
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("contentState", material.contentState().name());
        value.put("entries", material.entries().stream()
                .map(PushEvaluatorPromptInputProjection::entry)
                .toList());
        value.put("source", material.source().name());
        value.put("truncated", material.truncated());
        value.put("type", material.type().name());
        value.put("versionRef", material.versionRef());
        return value;
    }

    private static Map<String, Object> entry(DictionaryEntry entry) {
        Map<String, Object> value = new LinkedHashMap<>();
        if (entry.note() != null) {
            value.put("note", entry.note());
        }
        value.put("term", entry.term());
        if (entry.value() != null) {
            value.put("value", entry.value());
        }
        return value;
    }
}
