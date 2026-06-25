package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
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

    @Mock
    private FastRagAnswerService fastRagAnswerService;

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
                responseProcessor,
                fastRagAnswerService
        );

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(semanticCacheService.findExactCachedAnswer(eq("question"), anyString())).thenReturn(Mono.empty());
        when(fastRagAnswerService.answer(eq(request))).thenReturn(Mono.empty());
        when(semanticCacheService.findCachedAnswer(eq("question"), anyString())).thenReturn(Mono.empty());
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
        when(responseProcessor.stabilizeFinalAnswerFromSources("Hello world", List.of(), "question")).thenReturn("Hello world");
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
                isNull(),
                isNull(),
                eq(List.<SourceCitation>of())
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
                isNull(),
                isNull(),
                eq(List.<SourceCitation>of())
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
                responseProcessor,
                fastRagAnswerService
        );

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(semanticCacheService.findExactCachedAnswer(eq("question"), anyString())).thenReturn(Mono.empty());
        when(fastRagAnswerService.answer(eq(request))).thenReturn(Mono.empty());
        when(semanticCacheService.findCachedAnswer(eq("question"), anyString())).thenReturn(Mono.empty());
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
                isNull(),
                isNull(),
                eq(List.<SourceCitation>of())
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
                isNull(),
                isNull(),
                eq(List.<SourceCitation>of())
        );
    }

    @Test
    void streamingRagUsesFastPathBeforeSemanticCacheAndPipeline() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        RagQueryRequest request = new RagQueryRequest(
                "What SLA does Gold plan have?",
                sessionId,
                null,
                null,
                null,
                List.of(),
                List.of(pageId),
                null,
                null
        );
        SourceCitation citation = new SourceCitation("Table", "plan Gold has SLA 1 hour", java.util.Map.of(), "kb-" + pageId, 1.0f);
        RagAnswer fastAnswer = new RagAnswer(
                "Gold plan: SLA 1 hour.",
                List.of(citation),
                List.of(),
                FastRagAnswerService.FAST_PROMPT_MARKER,
                null,
                null,
                0,
                12L,
                FastRagAnswerService.FAST_MODEL_NAME
        );

        RagApplicationService service = new RagApplicationService(
                ragPipelineOrchestrator,
                dialogManager,
                chatHistoryService,
                semanticCacheService,
                responseProcessor,
                fastRagAnswerService
        );

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(semanticCacheService.findExactCachedAnswer(eq(request.query()), anyString())).thenReturn(Mono.empty());
        when(fastRagAnswerService.answer(eq(request))).thenReturn(Mono.just(fastAnswer));
        when(dialogManager.saveTurnWithMetricsAndCitations(
                eq(session),
                eq(request.query()),
                eq(fastAnswer.answer()),
                eq(taskId),
                eq(FastRagAnswerService.FAST_PROMPT_MARKER),
                eq(FastRagAnswerService.FAST_MODEL_NAME),
                eq(0),
                eq(12L),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.of(pageId)),
                isNull(),
                eq(fastAnswer.sourceCitations())
        )).thenReturn(Mono.empty());
        when(semanticCacheService.cacheResponse(eq(request.query()), anyString(), eq(fastAnswer))).thenReturn(Mono.empty());

        StepVerifier.create(service.processRagRequestStream(request, taskId))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Content content
                        && content.text().equals("Gold plan: SLA 1 hour."))
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Sources sources
                        && sources.finalPrompt().equals(FastRagAnswerService.FAST_PROMPT_MARKER)
                        && sources.sources().size() == 1)
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Statistics stats
                        && FastRagAnswerService.FAST_MODEL_NAME.equals(stats.model())
                        && stats.durationMs() == 12L)
                .expectNextMatches(part -> part instanceof StreamingResponsePart.Done)
                .verifyComplete();

        verify(semanticCacheService, never()).findCachedAnswer(anyString(), anyString());
        verify(ragPipelineOrchestrator, never()).queryStream(anyString(), anyList(), anyInt(), anyDouble(), any(), any(), anyList(), anyList(), any());
    }
}

