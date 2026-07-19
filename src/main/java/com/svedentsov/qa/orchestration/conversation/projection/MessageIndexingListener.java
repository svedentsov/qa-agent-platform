package com.svedentsov.qa.orchestration.conversation.projection;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

@Component
class MessageIndexingListener implements ConversationProjectionListener {

    static final String CONSUMER_NAME = "conversation-message-index-v1";

    private final ChatMessageRepository chatMessageRepository;
    private final AgentSessionMemoryVectorService memoryVectorService;

    public MessageIndexingListener(
            ChatMessageRepository chatMessageRepository,
            AgentSessionMemoryVectorService memoryVectorService
    ) {
        this.chatMessageRepository = chatMessageRepository;
        this.memoryVectorService = memoryVectorService;
    }

    @Override
    public String consumerName() {
        return CONSUMER_NAME;
    }

    @Override
    public boolean supports(ConversationProjectionEventType eventType) {
        return eventType == ConversationProjectionEventType.USER_TURN_ACCEPTED_V1
                || eventType == ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1;
    }

    @Override
    public Mono<Void> project(ConversationProjectionEvent event) {
        ConversationProjectionEvent projection = Objects.requireNonNull(event, "event");
        return chatMessageRepository.findById(projection.projectedMessageId())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Projection references a missing chat message: " + projection.projectedMessageId())))
                .flatMap(message -> validate(message, projection))
                .flatMap(message -> memoryVectorService.indexMessages(List.of(message)));
    }

    private Mono<ChatMessage> validate(ChatMessage message, ConversationProjectionEvent event) {
        MessageRole expectedRole = event.eventType() == ConversationProjectionEventType.USER_TURN_ACCEPTED_V1
                ? MessageRole.USER
                : MessageRole.ASSISTANT;
        if (message.getRole() != expectedRole
                || !Objects.equals(message.getId(), event.projectedMessageId())
                || !Objects.equals(message.getSessionId(), event.sessionId())
                || !Objects.equals(message.getBranchId(), event.branchId())
                || !Objects.equals(message.getTurnId(), event.turnId())) {
            return Mono.error(new IllegalStateException(
                    "Projection message coordinates do not match the durable event"));
        }
        return Mono.just(message);
    }
}
