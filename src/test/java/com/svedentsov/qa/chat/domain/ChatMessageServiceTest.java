package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatMessageServiceTest {

    private ChatMessageRepository messages;
    private ChatSessionRepository sessions;
    private ChatSessionService chatSessions;
    private ChatMessageService service;

    @BeforeEach
    void setUp() {
        messages = mock(ChatMessageRepository.class);
        sessions = mock(ChatSessionRepository.class);
        chatSessions = mock(ChatSessionService.class);
        service = new ChatMessageService(messages, sessions, chatSessions);
    }

    @Test
    void acceptedTurnCannotBeMutatedInPlace() {
        UUID sessionId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        ChatMessage accepted = ChatMessage.builder()
                .id(messageId)
                .sessionId(sessionId)
                .turnId(messageId)
                .content("immutable prompt")
                .build();
        ChatSession owned = ChatSession.builder().sessionId(sessionId).userName("alice").build();
        when(messages.findById(messageId)).thenReturn(Mono.just(accepted));
        when(chatSessions.findAndVerifyOwnership(sessionId)).thenReturn(Mono.just(owned));

        StepVerifier.create(service.updateMessage(messageId, "mutated prompt"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode())
                            .isEqualTo(HttpStatus.CONFLICT);
                })
                .verify();

        verify(messages, never()).save(any());
    }
}
