package com.svedentsov.qa.monitoring.domain;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.monitoring.api.dto.FeedbackRequest;
import com.svedentsov.qa.monitoring.model.FeedbackLog;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedbackServiceTest {

    @Mock
    private FeedbackLogRepository feedbackLogRepository;
    @Mock
    private RagAuditLogRepository auditLogRepository;
    @Mock
    private FeedbackHandlerService feedbackHandlerService;
    @Mock
    private ChatMessageRepository chatMessageRepository;
    @Mock
    private ChatSessionService chatSessionService;

    @Test
    void persistsFeedbackForOwnedAssistantMessageWithoutLegacyRagAudit() {
        UUID messageId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        ChatMessage assistant = ChatMessage.builder()
                .id(messageId)
                .sessionId(sessionId)
                .role(MessageRole.ASSISTANT)
                .content("Answer.")
                .createdAt(OffsetDateTime.now())
                .build();
        FeedbackLog saved = FeedbackLog.builder()
                .id(UUID.randomUUID())
                .requestId(messageId.toString())
                .isHelpful(true)
                .build();
        when(auditLogRepository.existsByRequestId(messageId.toString())).thenReturn(Mono.just(false));
        when(chatMessageRepository.findById(messageId)).thenReturn(Mono.just(assistant));
        when(chatSessionService.findAndVerifyOwnership(sessionId))
                .thenReturn(Mono.just(ChatSession.builder().sessionId(sessionId).build()));
        when(feedbackLogRepository.save(any(FeedbackLog.class))).thenReturn(Mono.just(saved));
        when(feedbackHandlerService.generateTrainingDataFromFeedback(saved)).thenReturn(Mono.just(0L));
        FeedbackService service = new FeedbackService(
                feedbackLogRepository,
                auditLogRepository,
                feedbackHandlerService,
                chatMessageRepository,
                chatSessionService
        );

        StepVerifier.create(service.processFeedback(new FeedbackRequest(messageId.toString(), true, null)))
                .verifyComplete();

        ArgumentCaptor<FeedbackLog> feedback = ArgumentCaptor.forClass(FeedbackLog.class);
        verify(feedbackLogRepository).save(feedback.capture());
        assertThat(feedback.getValue().getRequestId()).isEqualTo(messageId.toString());
        assertThat(feedback.getValue().getIsHelpful()).isTrue();
    }

    @Test
    void rejectsUnknownMessageTarget() {
        UUID messageId = UUID.randomUUID();
        when(auditLogRepository.existsByRequestId(messageId.toString())).thenReturn(Mono.just(false));
        when(chatMessageRepository.findById(messageId)).thenReturn(Mono.empty());
        FeedbackService service = new FeedbackService(
                feedbackLogRepository,
                auditLogRepository,
                feedbackHandlerService,
                chatMessageRepository,
                chatSessionService
        );

        StepVerifier.create(service.processFeedback(new FeedbackRequest(messageId.toString(), false, null)))
                .expectError(ResourceNotFoundException.class)
                .verify();
    }
}
