package com.svedentsov.rag.orchestration;

import com.svedentsov.rag.agent.AgentOrchestratorService;
import com.svedentsov.rag.agent.routing.QueryIntent;
import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.rag.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OpenApiIntentHandler implements IntentHandler {

    private final AgentOrchestratorService orchestratorService;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.OPENAPI_QUERY;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return orchestratorService.invoke("openapi-pipeline", request.toAgentContext())
                .map(results -> {
                    String answer = (String) results.get(0).details().get("answer");
                    return UniversalSyncResponse.from(answer, canHandle());
                });
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return orchestratorService.invoke("openapi-pipeline", request.toAgentContext())
                .flatMapMany(results -> {
                    String answer = (String) results.get(0).details().get("answer");
                    return Flux.just(
                            new UniversalResponse.Content(answer),
                            new UniversalResponse.Done("Анализ спецификации завершен.")
                    );
                });
    }
}
