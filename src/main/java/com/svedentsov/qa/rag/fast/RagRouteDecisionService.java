package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.observability.RagFastRouteMetrics;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class RagRouteDecisionService {

    public boolean shouldUseCache(RagQueryRequest request) {
        return !hasModelOverride(request) && !hasExplicitSource(request);
    }

    public String cacheMissReason(RagQueryRequest request) {
        return hasModelOverride(request)
                ? RagFastRouteMetrics.REASON_MODEL_OVERRIDE
                : RagFastRouteMetrics.REASON_MISS;
    }

    public String routeForFastAnswer(RagAnswer answer) {
        if (answer == null || answer.finalPrompt() == null) {
            return RagFastRouteMetrics.ROUTE_FAST_EXTRACTIVE;
        }
        return switch (answer.finalPrompt()) {
            case FastRagAnswerService.FAST_FACT_PROMPT_MARKER -> RagFastRouteMetrics.ROUTE_FAST_FACT_INDEX;
            case FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER -> RagFastRouteMetrics.ROUTE_FAST_INDEXED_EXTRACTIVE;
            default -> RagFastRouteMetrics.ROUTE_FAST_EXTRACTIVE;
        };
    }

    public String cacheNamespace(RagQueryRequest request) {
        return "rag-v2"
                + "|topK=" + request.topK()
                + "|threshold=" + request.similarityThreshold()
                + "|files=" + sortedIds(request.fileIds())
                + "|knowledge=" + sortedIds(request.knowledgePageIds());
    }

    public boolean hasModelOverride(RagQueryRequest request) {
        return request != null && request.modelName() != null && !request.modelName().isBlank();
    }

    private boolean hasExplicitSource(RagQueryRequest request) {
        return request != null
                && ((request.fileIds() != null && !request.fileIds().isEmpty())
                || (request.knowledgePageIds() != null && !request.knowledgePageIds().isEmpty()));
    }

    private String sortedIds(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return "-";
        }
        return ids.stream()
                .map(UUID::toString)
                .sorted()
                .collect(Collectors.joining(","));
    }
}
