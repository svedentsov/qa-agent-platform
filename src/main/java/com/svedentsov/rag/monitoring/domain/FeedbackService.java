package com.svedentsov.rag.monitoring.domain;

import com.svedentsov.rag.monitoring.api.dto.FeedbackRequest;
import com.svedentsov.rag.monitoring.model.FeedbackLog;
import com.svedentsov.rag.shared.exception.ResourceNotFoundException;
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
        return auditLogRepository.existsByRequestId(request.requestId())
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new ResourceNotFoundException("RAG interaction with request ID " + request.requestId() + " not found."));
                    }

                    FeedbackLog feedbackLog = FeedbackLog.builder()
                            .requestId(request.requestId())
                            .isHelpful(request.isHelpful())
                            .userComment(request.comment())
                            .build();

                    return feedbackLogRepository.save(feedbackLog)
                            .doOnSuccess(savedFeedback -> {
                                log.info("Фидбэк для requestId {} сохранен. Запуск асинхронного обработчика...", request.requestId());
                                feedbackHandlerService.generateTrainingDataFromFeedback(savedFeedback);
                            });
                })
                .then();
    }
}
