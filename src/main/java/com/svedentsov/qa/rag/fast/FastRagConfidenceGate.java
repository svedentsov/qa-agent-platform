package com.svedentsov.qa.rag.fast;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.LinkedHashSet;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class FastRagConfidenceGate {

    private static final int INDEXED_MIN_SCORE = 2;
    private static final double INDEXED_MIN_CONFIDENCE = 0.55;

    private final FastRagFactAnswerBuilder factAnswerBuilder;

    public boolean isIndexedDraftConfident(String query, FastRagAnswerDraft draft) {
        if (draft.conflicting()) {
            return false;
        }
        Set<String> requestedAttributes = factAnswerBuilder.requestedFactAttributes(query);
        if (!requestedAttributes.isEmpty()) {
            return (draft.structured() && draft.attributes().containsAll(requestedAttributes))
                || (draft.termScore() >= 2
                && draft.confidence() >= INDEXED_MIN_CONFIDENCE
                && supportsRequestedAttributes(query, draft.text(), requestedAttributes));
        }
        return draft.structured()
            || (draft.score() >= INDEXED_MIN_SCORE && draft.confidence() >= INDEXED_MIN_CONFIDENCE);
    }

    private boolean supportsRequestedAttributes(String query, String text, Set<String> requestedAttributes) {
        return coveredRequestedAttributes(query, text).containsAll(requestedAttributes);
    }

    Set<String> coveredRequestedAttributes(String query, String text) {
        Set<String> requestedAttributes = factAnswerBuilder.requestedFactAttributes(query);
        Set<String> covered = new LinkedHashSet<>();
        String queryLower = query == null ? "" : query.toLowerCase(Locale.ROOT);
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        for (String attribute : requestedAttributes) {
            boolean supported = switch (attribute) {
                case "sla" -> lower.contains("sla");
                case "owner" -> lower.contains("owner")
                    || lower.contains("владел")
                    || lower.contains("ответств")
                    || lower.contains("команд");
                case "rate_limit" -> lower.contains("rate") && lower.contains("limit");
                case "rollback_code" -> (lower.contains("rollback") && lower.contains("code"))
                    || (lower.contains("код") && lower.contains("откат"));
                case "code" -> (lower.contains("code") || lower.contains("код"))
                    && (!queryLower.contains("cache") || lower.contains("cache"))
                    && (!queryLower.contains("rollback") || lower.contains("rollback"))
                    && (!queryLower.contains("откат") || lower.contains("откат"))
                    && (!queryLower.contains("launch") || lower.contains("launch"));
                case "token" -> lower.contains("token");
                case "feature_flag" -> lower.contains("flag");
                case "window" -> lower.contains("window") || lower.contains("окно");
                case "support_tier" -> lower.contains("tier");
                case "data_retention" -> lower.contains("retention") || lower.contains("хран");
                case "maintenance_window" -> (lower.contains("maintenance") && lower.contains("window"))
                    || (lower.contains("окно") && lower.contains("поддерж"));
                case "support_channel" -> lower.contains("channel") || lower.contains("канал");
                case "checklist" -> lower.contains("checklist");
                default -> lower.contains(attribute.replace('_', ' '));
            };
            if (supported) {
                covered.add(attribute);
            }
        }
        return Set.copyOf(covered);
    }
}
