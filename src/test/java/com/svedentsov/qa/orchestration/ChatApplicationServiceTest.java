package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.chat.domain.ChatHistoryFormatter;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.ChatService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatApplicationServiceTest {

    @Mock
    private ChatService chatService;

    @Mock
    private DialogManager dialogManager;

    @Mock
    private ChatHistoryService chatHistoryService;

    @Mock
    private LlmRouterService llmRouterService;

    @Test
    void streamingChatSavesTurnBeforeCompletingWithRequestIdentityContext() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        ChatRequest request = new ChatRequest("question", sessionId, null, null, null, null);
        AtomicBoolean saveSubscribed = new AtomicBoolean(false);

        ChatApplicationService service = new ChatApplicationService(
                chatService,
                dialogManager,
                chatHistoryService,
                new ChatHistoryFormatter(),
                llmRouterService
        );

        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenReturn(Flux.just(responseChunk("Hello "), responseChunk("world")));
        when(dialogManager.saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Hello world"),
                eq(taskId),
                anyString(),
                eq("test-model"),
                anyInt(),
                anyLong(),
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

        StepVerifier.create(service.processChatRequestStream(request, taskId)
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "igor", List.of(), List.of())
                        )))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("Hello "))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("world"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Statistics stats
                        && stats.model().equals("test-model"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources)
                .expectNextMatches(event -> event instanceof UniversalResponse.Done)
                .verifyComplete();

        assertTrue(saveSubscribed.get());
        verify(dialogManager).saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Hello world"),
                eq(taskId),
                anyString(),
                eq("test-model"),
                anyInt(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull()
        );
    }

    private static ChatResponse responseChunk(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
