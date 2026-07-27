package com.svedentsov.qa.monitoring.domain;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.monitoring.api.dto.FeedbackRequest;
import com.svedentsov.qa.monitoring.model.FeedbackLog;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackService {

    private final FeedbackLogRepository feedbackLogRepository;
    private final RagAuditLogRepository auditLogRepository;
    private final FeedbackHandlerService feedbackHandlerService;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatSessionService chatSessionService;

    @Transactional
    public Mono<Void> processFeedback(FeedbackRequest request) {
        return feedbackTargetExists(request.requestId())
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new ResourceNotFoundException(
                                "Feedback target with ID " + request.requestId() + " not found."
                        ));
                    }

                    FeedbackLog feedbackLog = FeedbackLog.builder()
                            .requestId(request.requestId())
                            .isHelpful(request.isHelpful())
                            .userComment(request.comment())
                            .build();

                    return feedbackLogRepository.save(feedbackLog)
                            .doOnNext(savedFeedback ->
                                log.info("Фидбэк для requestId {} сохранен. Запуск асинхронного обработчика...", request.requestId())
                            )
                            .flatMap(savedFeedback -> feedbackHandlerService
                                    .generateTrainingDataFromFeedback(savedFeedback)
                                    .thenReturn(savedFeedback));
                })
                .then();
    }

    private Mono<Boolean> feedbackTargetExists(String requestId) {
        return auditLogRepository.existsByRequestId(requestId)
                .flatMap(exists -> exists ? Mono.just(true) : ownedAssistantMessageExists(requestId));
    }

    private Mono<Boolean> ownedAssistantMessageExists(String requestId) {
        final UUID messageId;
        try {
            messageId = UUID.fromString(requestId);
        } catch (IllegalArgumentException ignored) {
            return Mono.just(false);
        }
        return chatMessageRepository.findById(messageId)
                .filter(message -> message.getRole() == MessageRole.ASSISTANT)
                .flatMap(message -> chatSessionService.findAndVerifyOwnership(message.getSessionId())
                        .thenReturn(true))
                .defaultIfEmpty(false)
                .onErrorResume(AccessDeniedException.class, ignored -> Mono.just(false))
                .onErrorResume(ResourceNotFoundException.class, ignored -> Mono.just(false));
    }
}
