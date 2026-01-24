package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.optimization.model.QueryProfile;
import com.example.ragollama.orchestration.RagApplicationService;
import com.example.ragollama.rag.api.dto.RagQueryRequest;
import com.example.ragollama.rag.api.dto.RagQueryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Оркестратор для адаптивного RAG.
 * Сначала запускает профилирование, затем корректирует параметры запроса (topK, threshold) и вызывает основной RAG-сервис.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdaptiveRagOrchestrator {

    private final QueryProfilerAgent profilerAgent;
    private final RagApplicationService ragApplicationService;

    /**
     * Выполняет адаптивный RAG-запрос.
     */
    public Mono<RagQueryResponse> processAdaptive(RagQueryRequest request, UUID taskId) {
        return profilerAgent.execute(new AgentContext(Map.of("query", request.query())))
                .flatMap(profilerResult -> {
                    QueryProfile profile = (QueryProfile) profilerResult.details().get("queryProfile");
                    RagQueryRequest adjustedRequest = adjustRequestBasedOnProfile(request, profile);
                    return ragApplicationService.processRagRequestAsync(adjustedRequest, taskId);
                });
    }

    private RagQueryRequest adjustRequestBasedOnProfile(RagQueryRequest originalRequest, QueryProfile profile) {
        if (profile.queryType() == QueryProfile.QueryType.FACTUAL && profile.searchScope() == QueryProfile.SearchScope.NARROW) {
            log.info("Применение 'Factual' RAG-стратегии: уменьшаем topK, повышаем threshold.");
            return new RagQueryRequest(
                    originalRequest.query(),
                    originalRequest.sessionId(),
                    Math.max(1, originalRequest.topK() - 2), // Уменьшаем шум
                    Math.min(1.0, originalRequest.similarityThreshold() + 0.05), // Требуем большей точности
                    originalRequest.fileIds()
            );
        }

        if (profile.queryType() == QueryProfile.QueryType.ANALYTICAL || profile.searchScope() == QueryProfile.SearchScope.BROAD) {
            log.info("Применение 'Analytical' RAG-стратегии: увеличиваем topK.");
            return new RagQueryRequest(
                    originalRequest.query(),
                    originalRequest.sessionId(),
                    originalRequest.topK() + 3, // Больше контекста для анализа
                    originalRequest.similarityThreshold(),
                    originalRequest.fileIds()
            );
        }
        log.info("Применение 'Default' RAG-стратегии.");
        return originalRequest;
    }
}
