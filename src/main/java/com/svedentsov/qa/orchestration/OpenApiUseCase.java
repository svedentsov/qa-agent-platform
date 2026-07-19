package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantOpenApiSource;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Typed OpenAPI query use case selected by the assistant router. */
@Service
@RequiredArgsConstructor
public class OpenApiUseCase implements AssistantIntentHandler {

    private final AgentPipelineExecutionService pipelineService;

    @Override
    public QueryIntent intent() {
        return QueryIntent.OPENAPI_QUERY;
    }

    @Override
    public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
        return run(request).map(this::answer).then();
    }

    @Override
    public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
        return run(request).flatMapMany(results -> Flux.just(
            new AssistantStreamEvent.Content(answer(results)),
            new AssistantStreamEvent.Done("Анализ спецификации завершен.")
        ));
    }

    private Mono<List<AgentResult>> run(AssistantTurnRequest request) {
        return pipelineService.runPipeline("openapi-pipeline", context(request));
    }

    private AgentContext context(AssistantTurnRequest request) {
        Map<String, Object> payload = new HashMap<>();
        if (request.query() != null) {
            payload.put("query", request.query());
        }
        if (request.openApiSource() != null) {
            payload.put("source", legacySource(request.openApiSource()));
        }
        return new AgentContext(payload);
    }

    private OpenApiSourceRequest legacySource(AssistantOpenApiSource source) {
        return switch (source) {
            case AssistantOpenApiSource.ByUrl value -> new OpenApiSourceRequest.ByUrl(value.value());
            case AssistantOpenApiSource.ByContent value -> new OpenApiSourceRequest.ByContent(value.value());
        };
    }

    private String answer(List<AgentResult> results) {
        return (String) results.getFirst().details().get("answer");
    }
}
