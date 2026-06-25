package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
public class FastRagEligibilityPolicy {

    private static final List<String> FACT_INTENTS = List.of(
            "what", "which", "who", "where", "when", "how many", "how much",
            "sla", "owner", "token", "code", "limit", "rate", "window", "policy", "flag",
            "\u043a\u0430\u043a\u043e\u0439", "\u043a\u0430\u043a\u0430\u044f", "\u043a\u0430\u043a\u043e\u0435",
            "\u0441\u043a\u043e\u043b\u044c\u043a\u043e", "\u043a\u0442\u043e", "\u0433\u0434\u0435",
            "\u043a\u043e\u0434", "\u0442\u043e\u043a\u0435\u043d", "\u043b\u0438\u043c\u0438\u0442",
            "\u0432\u043b\u0430\u0434\u0435\u043b", "\u043e\u043a\u043d\u043e", "\u043f\u043e\u043b\u0438\u0442\u0438\u043a"
    );
    private static final List<String> INDEXED_FACT_INTENTS = List.of(
            "sla", "owner", "token", "code", "limit", "rate", "window", "policy", "flag",
            "\u043a\u043e\u0434", "\u0442\u043e\u043a\u0435\u043d", "\u043b\u0438\u043c\u0438\u0442",
            "\u0432\u043b\u0430\u0434\u0435\u043b", "\u043e\u043a\u043d\u043e", "\u043f\u043e\u043b\u0438\u0442\u0438\u043a"
    );

    private static final List<String> EXPENSIVE_INTENTS = List.of(
            "compare", "analyze", "analysis", "create plan", "test plan", "roadmap",
            "generate", "create tests", "test cases", "reason", "why", "multi-hop", "summarize all",
            "\u0441\u0440\u0430\u0432\u043d", "\u0430\u043d\u0430\u043b\u0438\u0437",
            "\u0441\u043e\u0441\u0442\u0430\u0432\u044c \u043f\u043b\u0430\u043d", "\u043f\u043b\u0430\u043d \u0442\u0435\u0441\u0442", "\u0434\u043e\u0440\u043e\u0436\u043d",
            "\u0441\u0433\u0435\u043d\u0435\u0440",
            "\u0442\u0435\u0441\u0442-\u043a\u0435\u0439\u0441", "\u0442\u0435\u0441\u0442\u043a\u0435\u0439\u0441",
            "\u043f\u043e\u0447\u0435\u043c\u0443", "\u0440\u0430\u0441\u0441\u0443\u0436\u0434",
            "\u0441\u0443\u043c\u043c\u0430\u0440\u0438\u0437"
    );

    private final boolean enabled;
    private final int maxQueryLength;
    private final int maxTopK;

    public FastRagEligibilityPolicy(
            @Value("${app.rag.fast-path.enabled:true}") boolean enabled,
            @Value("${app.rag.fast-path.max-query-length:240}") int maxQueryLength,
            @Value("${app.rag.fast-path.max-top-k:4}") int maxTopK
    ) {
        this.enabled = enabled;
        this.maxQueryLength = maxQueryLength;
        this.maxTopK = maxTopK;
    }

    public boolean isEligible(RagQueryRequest request) {
        return isExplicitSourceEligible(request) || isIndexedLookupEligible(request);
    }

    public boolean isExplicitSourceEligible(RagQueryRequest request) {
        if (!enabled || request == null || request.query() == null || request.query().isBlank()) {
            return false;
        }
        if (request.modelName() != null && !request.modelName().isBlank()) {
            return false;
        }
        if (!hasExplicitSource(request)) {
            return false;
        }
        if (request.query().length() > maxQueryLength) {
            return false;
        }
        if (request.topK() != null && request.topK() > maxTopK) {
            return false;
        }

        String lower = request.query().toLowerCase(Locale.ROOT);
        if (EXPENSIVE_INTENTS.stream().anyMatch(lower::contains)) {
            return false;
        }
        return FACT_INTENTS.stream().anyMatch(lower::contains) || request.query().contains("?");
    }

    public boolean isIndexedLookupEligible(RagQueryRequest request) {
        if (!enabled || request == null || request.query() == null || request.query().isBlank()) {
            return false;
        }
        if (request.modelName() != null && !request.modelName().isBlank()) {
            return false;
        }
        if (hasExplicitSource(request)) {
            return false;
        }
        if (request.query().length() > maxQueryLength) {
            return false;
        }
        if (request.topK() != null && request.topK() > maxTopK) {
            return false;
        }

        String lower = request.query().toLowerCase(Locale.ROOT);
        if (EXPENSIVE_INTENTS.stream().anyMatch(lower::contains)) {
            return false;
        }
        return INDEXED_FACT_INTENTS.stream().anyMatch(lower::contains);
    }

    public boolean hasExplicitSource(RagQueryRequest request) {
        return (request.knowledgePageIds() != null && !request.knowledgePageIds().isEmpty())
                || (request.fileIds() != null && !request.fileIds().isEmpty());
    }
}
