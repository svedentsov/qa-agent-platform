package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.summarization.SummarizationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SummarizationUseCaseTest {

    @Mock
    private SummarizationService summarizationService;

    @Mock
    private ChatApplicationService chatApplicationService;

    @Test
    void streamsTypedContentFromContext() {
        AssistantTurnRequest request = request("source text");
        when(summarizationService.summarizeAsync("source text", null))
            .thenReturn(Mono.just("short summary"));

        SummarizationUseCase useCase = new SummarizationUseCase(
            summarizationService, chatApplicationService);

        StepVerifier.create(useCase.streamTurn(request, UUID.randomUUID()))
            .expectNext(new AssistantStreamEvent.Content("short summary"))
            .verifyComplete();

        verifyNoInteractions(chatApplicationService);
    }

    @Test
    void delegatesMissingContextToNeutralChatBoundary() {
        AssistantTurnRequest request = request("  ");
        UUID taskId = UUID.randomUUID();
        when(chatApplicationService.streamTurn(request, taskId))
            .thenReturn(Flux.just(new AssistantStreamEvent.Content("chat answer")));

        SummarizationUseCase useCase = new SummarizationUseCase(
            summarizationService, chatApplicationService);

        StepVerifier.create(useCase.streamTurn(request, taskId))
            .expectNext(new AssistantStreamEvent.Content("chat answer"))
            .verifyComplete();

        verify(summarizationService, never()).summarizeAsync("  ", null);
    }

    @Test
    void executesTypedSummarizationWithoutLegacyResponse() {
        AssistantTurnRequest request = request("source text");
        when(summarizationService.summarizeAsync("source text", null))
            .thenReturn(Mono.just("short summary"));

        SummarizationUseCase useCase = new SummarizationUseCase(
            summarizationService, chatApplicationService);

        StepVerifier.create(useCase.execute(request, UUID.randomUUID()))
            .verifyComplete();

        verify(summarizationService).summarizeAsync("source text", null);
    }

    private AssistantTurnRequest request(String context) {
        return new AssistantTurnRequest(
            "summarize",
            UUID.randomUUID(),
            null,
            context,
            List.of(),
            null,
            null,
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null,
            null,
            UUID.randomUUID()
        );
    }
}
