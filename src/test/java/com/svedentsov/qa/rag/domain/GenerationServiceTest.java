package com.svedentsov.qa.rag.domain;

import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.domain.generation.NoContextStrategy;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GenerationServiceTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private LlmRouterService llmRouterService;

    @Mock
    private NoContextStrategy noContextStrategy;

    @Mock
    private PiiRedactionService piiRedactionService;

    @Test
    void generatePassesSelectedModelToNoContextStrategy() {
        GenerationService service = service();
        Prompt prompt = new Prompt("hello");

        when(noContextStrategy.handle(prompt, "llama3.2:latest"))
                .thenReturn(Mono.just(new RagAnswer("fallback", List.of(), List.of(), null)));

        StepVerifier.create(service.generate(prompt, List.of(), List.of(), "llama3.2:latest"))
                .expectNextMatches(answer -> "fallback".equals(answer.answer()))
                .verifyComplete();

        verify(noContextStrategy).handle(prompt, "llama3.2:latest");
    }

    @Test
    void generateStructuredStreamReportsSelectedModelWhenNoContextIsAvailable() {
        GenerationService service = service();
        Prompt prompt = new Prompt("hello");

        when(noContextStrategy.handle(prompt, "llama3.2:latest"))
                .thenReturn(Mono.just(new RagAnswer(
                        "fallback",
                        List.of(),
                        List.of(),
                        null,
                        null,
                        null,
                        0,
                        0L,
                        "llama3.2:latest"
                )));

        StepVerifier.create(service.generateStructuredStream(prompt, List.of(), List.of(), "llama3.2:latest"))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Content content
                        && "fallback".equals(content.text()))
                .assertNext(part -> {
                    StreamingResponsePart.Statistics stats = (StreamingResponsePart.Statistics) part;
                    assertEquals("llama3.2:latest", stats.model());
                    assertEquals(0, stats.totalTokens());
                    assertEquals(0L, stats.durationMs());
                })
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Done)
                .verifyComplete();

        verify(noContextStrategy).handle(prompt, "llama3.2:latest");
    }

    private GenerationService service() {
        return new GenerationService(llmClient, llmRouterService, noContextStrategy, piiRedactionService);
    }
}
