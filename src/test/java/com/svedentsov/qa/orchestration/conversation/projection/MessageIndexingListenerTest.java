package com.svedentsov.qa.orchestration.conversation.projection;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessageIndexingListenerTest {

    @Test
    void composesReactiveIndexingWithoutSubscribing() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        AgentSessionMemoryVectorService memory = mock(AgentSessionMemoryVectorService.class);
        MessageIndexingListener listener = new MessageIndexingListener(messages, memory);
        ConversationProjectionEvent event = event(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1);
        ChatMessage message = ChatMessage.builder()
                .id(event.userMessageId())
                .sessionId(event.sessionId())
                .branchId(event.branchId())
                .turnId(event.turnId())
                .role(MessageRole.USER)
                .content("accepted request")
                .build();
        when(messages.findById(event.userMessageId())).thenReturn(Mono.just(message));
        when(memory.indexMessages(List.of(message))).thenReturn(Mono.empty());

        Mono<Void> work = listener.project(event);

        verify(memory, never()).indexMessages(List.of(message));
        StepVerifier.create(work).verifyComplete();
        verify(memory).indexMessages(List.of(message));
    }

    @Test
    void rejectsMessageWithDifferentDurableCoordinates() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        AgentSessionMemoryVectorService memory = mock(AgentSessionMemoryVectorService.class);
        MessageIndexingListener listener = new MessageIndexingListener(messages, memory);
        ConversationProjectionEvent event = event(ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1);
        ChatMessage message = ChatMessage.builder()
                .id(event.assistantMessageId())
                .sessionId(event.sessionId())
                .branchId(UUID.randomUUID())
                .turnId(event.turnId())
                .role(MessageRole.ASSISTANT)
                .content("response")
                .build();
        when(messages.findById(event.assistantMessageId())).thenReturn(Mono.just(message));

        StepVerifier.create(listener.project(event))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("coordinates"))
                .verify();
        verify(memory, never()).indexMessages(List.of(message));
    }

    private ConversationProjectionEvent event(ConversationProjectionEventType type) {
        Instant now = Instant.parse("2026-07-11T10:15:30Z");
        UUID turnId = UUID.randomUUID();
        UUID assistantId = type == ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1
                ? UUID.randomUUID()
                : null;
        return new ConversationProjectionEvent(
                UUID.randomUUID(), type + ":" + turnId, type, 1,
                UUID.randomUUID(), UUID.randomUUID(), turnId, turnId, assistantId, UUID.randomUUID(),
                "{\"schemaVersion\":1,\"eventType\":\"" + type + "\"}",
                ConversationProjectionStatus.CLAIMED, now, "worker", UUID.randomUUID(), now,
                now.plusSeconds(60), 1, 8, null, null, now, now, null, null, 1);
    }
}
