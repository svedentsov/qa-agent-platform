package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeRagServiceTest {

    @Mock
    private FastRagAnswerService fastRagAnswerService;

    @Test
    void returnsObservationFromFastRagAnswerWithoutSavingChatTurn() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(fastRagAnswerService);
        SourceCitation citation = new SourceCitation(
                "Checkout KB",
                "Retry PSP timeout once.",
                Map.of("docType", "knowledge_page"),
                "chunk-1",
                0.91f
        );
        RagAnswer answer = new RagAnswer(
                "Use retry coverage for temporary PSP failures.",
                List.of(citation),
                List.of(),
                "FAST_RAG",
                null,
                null,
                0,
                12L,
                "fast-rag"
        );

        when(fastRagAnswerService.answer(any(RagQueryRequest.class))).thenReturn(Mono.just(answer));

        StepVerifier.create(service.retrieve(AgentRuntimeDecision.callRag(Map.of(), "need docs"), state()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Use retry coverage for temporary PSP failures.");
                    assertThat(observation.details()).containsEntry("sourceCount", 1);
                    assertThat(observation.details()).containsEntry("modelName", "fast-rag");
                })
                .verifyComplete();
    }

    @Test
    void returnsUnsupportedWhenFastRagHasNoSideEffectFreeAnswer() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(fastRagAnswerService);
        when(fastRagAnswerService.answer(any(RagQueryRequest.class))).thenReturn(Mono.empty());

        StepVerifier.create(service.retrieve(AgentRuntimeDecision.callRag(Map.of(), "need docs"), state()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
                    assertThat(observation.capabilityName()).isEqualTo("CALL_RAG");
                    assertThat(observation.summary())
                            .contains("Локальная проверка базы знаний выполнена")
                            .doesNotContain("не найден быстрый RAG-ответ")
                            .doesNotContain("Я не нашел информации");
                })
                .verifyComplete();
    }

    @Test
    void usesDecisionQueryAndRagOptionsWhenProvided() {
        AgentRuntimeRagService service = new AgentRuntimeRagService(fastRagAnswerService);
        when(fastRagAnswerService.answer(any(RagQueryRequest.class))).thenReturn(Mono.empty());

        StepVerifier.create(service.retrieve(AgentRuntimeDecision.callRag(Map.of(
                "query", "Find checkout docs",
                "topK", 7,
                "similarityThreshold", 0.82
        ), "need docs"), state()))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<RagQueryRequest> requestCaptor = ArgumentCaptor.forClass(RagQueryRequest.class);
        verify(fastRagAnswerService).answer(requestCaptor.capture());
        assertThat(requestCaptor.getValue().query()).isEqualTo("Find checkout docs");
        assertThat(requestCaptor.getValue().topK()).isEqualTo(7);
        assertThat(requestCaptor.getValue().similarityThreshold()).isEqualTo(0.82);
    }

    private AgentRuntimeState state() {
        UniversalRequest request = new UniversalRequest(
                "Build regression tests",
                UUID.randomUUID(),
                null,
                null,
                null,
                new UniversalRequest.RagOptions(3, 0.7),
                null,
                List.of(UUID.randomUUID()),
                List.of(UUID.randomUUID()),
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", request.query())), null, List.of(), 0);
    }
}
