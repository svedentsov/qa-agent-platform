package com.svedentsov.qa.monitoring.domain;

import com.svedentsov.qa.monitoring.api.dto.FeedbackRequest;
import com.svedentsov.qa.monitoring.model.FeedbackLog;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackService {

    private final FeedbackLogRepository feedbackLogRepository;
    private final RagAuditLogRepository auditLogRepository;
    private final FeedbackHandlerService feedbackHandlerService;

    @Transactional
    public Mono<Void> processFeedback(FeedbackRequest request) {
        if (request == null || request.projectId() == null) {
            return Mono.error(new ProcessingException("RAG_FEEDBACK_PROJECT_SCOPE_REQUIRED"));
        }
        return feedbackTargetExists(request.requestId(), request.projectId())
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new ResourceNotFoundException(
                                "Feedback target with ID " + request.requestId() + " not found."
                        ));
                    }

                    FeedbackLog feedbackLog = FeedbackLog.builder()
                        .requestId(request.requestId())
                        .projectId(request.projectId())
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

    private Mono<Boolean> feedbackTargetExists(String requestId, java.util.UUID projectId) {
        return auditLogRepository.existsByRequestIdAndProjectId(requestId, projectId);
    }
}
