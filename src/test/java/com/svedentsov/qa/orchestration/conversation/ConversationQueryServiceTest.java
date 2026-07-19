package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ConversationQueryServiceTest {

    private ChatHistoryService chatHistoryService;
    private AppProperties appProperties;
    private ConversationSessionService sessionService;
    private ConversationQueryService service;

    @BeforeEach
    void setUp() {
        chatHistoryService = mock(ChatHistoryService.class);
        appProperties = mock(AppProperties.class);
        sessionService = mock(ConversationSessionService.class);
        service = new ConversationQueryService(chatHistoryService, appProperties, sessionService);
    }

    @Test
    void nonEmptyRequestHistoryOverridesPersistence() {
        List<MessageDto> supplied = List.of(new MessageDto("USER", "request-local"));
        UniversalRequest request = request(UUID.randomUUID(), supplied);

        StepVerifier.create(service.getHistoryForRequest(request))
                .assertNext(history -> assertThat(history).isSameAs(request.history()))
                .verifyComplete();

        verifyNoInteractions(chatHistoryService, appProperties, sessionService);
    }

    @Test
    void absentSessionProducesEmptyHistoryWithoutPersistenceLookup() {
        UniversalRequest request = request(null, List.of());

        StepVerifier.create(service.getHistoryForRequest(request))
                .expectNext(List.of())
                .verifyComplete();

        verifyNoInteractions(chatHistoryService, appProperties, sessionService);
    }

    @Test
    void loadsOnlyConfiguredPersistedHistoryAndMapsMessages() {
        UUID sessionId = UUID.randomUUID();
        AppProperties.Chat chat = mock(AppProperties.Chat.class);
        AppProperties.Chat.History historyProperties = mock(AppProperties.Chat.History.class);
        Message user = message(MessageType.USER, "persisted question");
        Message assistant = message(MessageType.ASSISTANT, "persisted answer");
        when(appProperties.chat()).thenReturn(chat);
        when(chat.history()).thenReturn(historyProperties);
        when(historyProperties.maxMessages()).thenReturn(7);
        when(sessionService.findAndVerifyOwnership(sessionId)).thenReturn(Mono.just(
                ChatSession.builder().sessionId(sessionId).userName("qa-user").build()
        ));
        when(chatHistoryService.getLastNMessages(sessionId, 7))
                .thenReturn(Mono.just(List.of(user, assistant)));

        StepVerifier.create(service.getHistoryForRequest(request(sessionId, null)))
                .assertNext(messages -> {
                    assertThat(messages).containsExactly(
                            new MessageDto("USER", "persisted question"),
                            new MessageDto("ASSISTANT", "persisted answer")
                    );
                    assertThatThrownBy(() -> messages.add(new MessageDto("USER", "late")))
                            .isInstanceOf(UnsupportedOperationException.class);
                })
                .verifyComplete();

        var ownershipBeforeHistory = inOrder(sessionService, chatHistoryService);
        ownershipBeforeHistory.verify(sessionService).findAndVerifyOwnership(sessionId);
        ownershipBeforeHistory.verify(chatHistoryService).getLastNMessages(sessionId, 7);
        verify(chatHistoryService, never()).getLastNMessages(sessionId, 8);
    }

    @Test
    void ownershipFailurePreventsPersistedHistoryLookup() {
        UUID sessionId = UUID.randomUUID();
        IllegalStateException denied = new IllegalStateException("denied");
        when(sessionService.findAndVerifyOwnership(sessionId)).thenReturn(Mono.error(denied));

        StepVerifier.create(service.getHistoryForRequest(request(sessionId, null)))
                .expectErrorMatches(error -> error == denied)
                .verify();

        verify(sessionService).findAndVerifyOwnership(sessionId);
        verifyNoInteractions(chatHistoryService, appProperties);
    }

    private static Message message(MessageType type, String text) {
        Message message = mock(Message.class);
        when(message.getMessageType()).thenReturn(type);
        when(message.getText()).thenReturn(text);
        return message;
    }

    private static UniversalRequest request(UUID sessionId, List<MessageDto> history) {
        return new UniversalRequest(
                "query",
                sessionId,
                null,
                null,
                history,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}
