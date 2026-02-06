package com.example.ragollama.orchestration;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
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
