package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.optimization.model.QueryProfile;
import com.svedentsov.qa.orchestration.RagApplicationService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdaptiveRagOrchestrator {

    private final QueryProfilerAgent profilerAgent;
    private final RagApplicationService ragApplicationService;

    public Mono<RagQueryResponse> processAdaptive(RagQueryRequest request, UUID projectId, UUID taskId) {
        return profilerAgent.execute(new AgentContext(Map.of("query", request.query())))
                .flatMap(profilerResult -> {
                    QueryProfile profile = (QueryProfile) profilerResult.details().get("queryProfile");
                    RagQueryRequest adjustedRequest = adjustRequestBasedOnProfile(request, profile);
                    return ragApplicationService.processRagRequestAsync(
                        adjustedRequest.toAssistantTurnRequest(projectId), taskId);
                });
    }

    private RagQueryRequest adjustRequestBasedOnProfile(RagQueryRequest originalRequest, QueryProfile profile) {
        if (profile.queryType() == QueryProfile.QueryType.FACTUAL && profile.searchScope() == QueryProfile.SearchScope.NARROW) {
            log.info("Применение 'Factual' RAG-стратегии: уменьшаем topK, повышаем threshold.");
            return new RagQueryRequest(
                    originalRequest.query(),
                    originalRequest.sessionId(),
                    originalRequest.parentMessageId(),
                    Math.max(1, originalRequest.topK() - 2),
                    Math.min(1.0, originalRequest.similarityThreshold() + 0.05),
                    originalRequest.fileIds(),
                    originalRequest.knowledgePageIds(),
                    originalRequest.promptUsages(),
                    originalRequest.modelName(),
                    originalRequest.clientTurnId()
            );
        }

        if (profile.queryType() == QueryProfile.QueryType.ANALYTICAL || profile.searchScope() == QueryProfile.SearchScope.BROAD) {
            log.info("Применение 'Analytical' RAG-стратегии: увеличиваем topK.");
            return new RagQueryRequest(
                    originalRequest.query(),
                    originalRequest.sessionId(),
                    originalRequest.parentMessageId(),
                    originalRequest.topK() + 3,
                    originalRequest.similarityThreshold(),
                    originalRequest.fileIds(),
                    originalRequest.knowledgePageIds(),
                    originalRequest.promptUsages(),
                    originalRequest.modelName(),
                    originalRequest.clientTurnId()
            );
        }
        log.info("Применение 'Default' RAG-стратегии.");
        return originalRequest;
    }
}
