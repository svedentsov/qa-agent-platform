package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.assistant.contract.AssistantOpenApiSource;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OpenApiUseCaseTest {

    @Mock
    private AgentPipelineExecutionService pipelineService;

    @Test
    void streamsTypedAnswerAndConvertsSourceAtPipelineBoundary() {
        AssistantTurnRequest request = request(
            new AssistantOpenApiSource.ByUrl("https://example.test/openapi.json"));
        when(pipelineService.runPipeline(
            eq("openapi-pipeline"),
            argThat(context -> "Which endpoints exist?".equals(context.payload().get("query"))
                && context.payload().get("source") instanceof OpenApiSourceRequest.ByUrl source
                && "https://example.test/openapi.json".equals(source.value()))))
            .thenReturn(Mono.just(List.of(AgentResult.success(Map.of("answer", "GET /orders")))));

        OpenApiUseCase useCase = new OpenApiUseCase(pipelineService);

        StepVerifier.create(useCase.streamTurn(request, UUID.randomUUID()))
            .expectNext(new AssistantStreamEvent.Content("GET /orders"))
            .expectNext(new AssistantStreamEvent.Done("Анализ спецификации завершен."))
            .verifyComplete();
    }

    private AssistantTurnRequest request(AssistantOpenApiSource source) {
        return new AssistantTurnRequest(
            "Which endpoints exist?", UUID.randomUUID(), null, null, List.of(), null, source,
            List.of(), List.of(), List.of(), List.of(), null, null, UUID.randomUUID());
    }
}
