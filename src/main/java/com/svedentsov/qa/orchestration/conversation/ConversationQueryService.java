package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

/** Resolves request-local history or the configured bounded persisted transcript. */
@Service
public class ConversationQueryService {

    private final ChatHistoryService chatHistoryService;
    private final AppProperties appProperties;
    private final ConversationSessionService sessionService;

    public ConversationQueryService(
            ChatHistoryService chatHistoryService,
            AppProperties appProperties,
            ConversationSessionService sessionService
    ) {
        this.chatHistoryService = Objects.requireNonNull(chatHistoryService, "chatHistoryService");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties");
        this.sessionService = Objects.requireNonNull(sessionService, "sessionService");
    }

    @Transactional(readOnly = true)
    public Mono<List<MessageDto>> getHistoryForRequest(UniversalRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.history() != null && !request.history().isEmpty()) {
            return Mono.just(request.history());
        }
        if (request.sessionId() == null) {
            return Mono.just(List.of());
        }
        return sessionService.findAndVerifyOwnership(request.sessionId())
                .then(Mono.defer(() -> {
                    int maxHistory = appProperties.chat().history().maxMessages();
                    return chatHistoryService.getLastNMessages(request.sessionId(), maxHistory);
                }))
                .map(messages -> messages.stream()
                        .map(message -> new MessageDto(
                                message.getMessageType().name(),
                                message.getText()
                        ))
                        .toList());
    }
}
