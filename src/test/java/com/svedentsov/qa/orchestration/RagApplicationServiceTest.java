package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.pipeline.steps.RagPipelineOrchestrator;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.Message;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagApplicationServiceTest {

    @Mock
    private RagPipelineOrchestrator ragPipelineOrchestrator;

    @Mock
    private DialogManager dialogManager;

    @Mock
    private ChatHistoryService chatHistoryService;

    @Mock
    private SemanticCacheService semanticCacheService;

    @Mock
    private RagResponseProcessor responseProcessor;

    @Test
    void streamingRagSavesTurnBeforeCompletingWithRequestIdentityContext() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        RagQueryRequest request = new RagQueryRequest(
                "question",
                sessionId,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null
        );
        AtomicBoolean saveSubscribed = new AtomicBoolean(false);

        RagApplicationService service = new RagApplicationService(
                ragPipelineOrchestrator,
                dialogManager,
                chatHistoryService,
                semanticCacheService,
                responseProcessor
        );

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(semanticCacheService.findCachedAnswer("question")).thenReturn(Mono.empty());
        when(chatHistoryService.getLastNMessages(sessionId, 10)).thenReturn(Mono.just(List.<Message>of()));
        when(ragPipelineOrchestrator.queryStream(
                eq("question"),
                anyList(),
                eq(4),
                eq(0.7),
                eq(sessionId),
                eq(taskId),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull()
        )).thenReturn(Flux.just(
                new StreamingResponsePart.Content("Hello "),
                new StreamingResponsePart.Content("world"),
                new StreamingResponsePart.Sources(List.of(), List.of(), "final prompt"),
                new StreamingResponsePart.Statistics("test-model", 12, 1_000L, 12.0)
        ));
        when(responseProcessor.extractFinalAnswer("Hello world")).thenReturn("Hello world");
        when(dialogManager.saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Hello world"),
                eq(taskId),
                eq("final prompt"),
                eq("test-model"),
                eq(12),
                eq(1_000L),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull()
        )).thenReturn(Mono.deferContextual(context -> {
            saveSubscribed.set(true);
            return context.hasKey(RequestIdentity.CONTEXT_KEY)
                    ? Mono.empty()
                    : Mono.error(new IllegalStateException("missing request identity"));
        }));

        StepVerifier.create(service.processRagRequestStream(request, taskId)
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "igor", List.of(), List.of())
                        )))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Content content
                        && content.text().equals("Hello "))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Content content
                        && content.text().equals("world"))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Sources)
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Statistics stats
                        && stats.model().equals("test-model"))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Done)
                .verifyComplete();

        assertTrue(saveSubscribed.get());
        verify(dialogManager).saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Hello world"),
                eq(taskId),
                eq("final prompt"),
                eq("test-model"),
                eq(12),
                eq(1_000L),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull()
        );
    }

    @Test
    void streamingRagSavesPartialTurnWhenClientCancels() throws InterruptedException {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        RagQueryRequest request = new RagQueryRequest(
                "question",
                sessionId,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null
        );
        CountDownLatch saveLatch = new CountDownLatch(1);

        RagApplicationService service = new RagApplicationService(
                ragPipelineOrchestrator,
                dialogManager,
                chatHistoryService,
                semanticCacheService,
                responseProcessor
        );

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(semanticCacheService.findCachedAnswer("question")).thenReturn(Mono.empty());
        when(chatHistoryService.getLastNMessages(sessionId, 10)).thenReturn(Mono.just(List.<Message>of()));
        when(ragPipelineOrchestrator.queryStream(
                eq("question"),
                anyList(),
                eq(4),
                eq(0.7),
                eq(sessionId),
                eq(taskId),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull()
        )).thenReturn(Flux.concat(
                Flux.just(new StreamingResponsePart.Content("Partial RAG")),
                Flux.never()
        ));
        when(responseProcessor.extractFinalAnswer("Partial RAG")).thenReturn("Partial RAG");
        when(dialogManager.saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Partial RAG"),
                eq(taskId),
                isNull(),
                isNull(),
                isNull(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull()
        )).thenReturn(Mono.fromRunnable(saveLatch::countDown));

        StepVerifier.create(service.processRagRequestStream(request, taskId))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Content content
                        && content.text().equals("Partial RAG"))
                .thenCancel()
                .verify();

        assertTrue(saveLatch.await(2, TimeUnit.SECONDS));
        verify(dialogManager).saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Partial RAG"),
                eq(taskId),
                isNull(),
                isNull(),
                isNull(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull()
        );
    }
}
