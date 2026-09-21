package com.svedentsov.qa.monitoring.domain;

import com.svedentsov.qa.monitoring.model.FeedbackLog;
import com.svedentsov.qa.monitoring.model.TrainingDataPair;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackHandlerService {

    private final RagAuditLogRepository auditLogRepository;
    private final TrainingDataRepository trainingDataRepository;

    @Transactional
    public Mono<Long> generateTrainingDataFromFeedback(FeedbackLog feedbackLog) {
        if (feedbackLog == null || feedbackLog.getProjectId() == null) {
            return Mono.error(new ProcessingException("RAG_FEEDBACK_PROJECT_SCOPE_REQUIRED"));
        }
        return auditLogRepository.findByRequestIdAndProjectId(
                        feedbackLog.getRequestId(), feedbackLog.getProjectId())
                .switchIfEmpty(Mono.fromRunnable(() ->
                        log.warn("Не найден аудит для requestId {}. Обучающие данные не будут сгенерированы.", feedbackLog.getRequestId())
                ))
                .flatMapMany(auditLog -> {
                    if (auditLog.getSourceCitations() == null || auditLog.getSourceCitations().isEmpty()) {
                        return Flux.empty();
                    }
                    String query = auditLog.getOriginalQuery();
                    String label = feedbackLog.getIsHelpful() ? "positive" : "negative";
                    return Flux.fromIterable(Optional.ofNullable(auditLog.getSourceCitations()).orElse(Collections.emptyList()))
                            .flatMap(citation -> {
                                try {
                                    String documentIdStr = citation.chunkId().split(":")[0];
                                    UUID documentId = UUID.fromString(documentIdStr);
                                    TrainingDataPair trainingPair = TrainingDataPair.builder()
                                            .queryText(query)
                                            .documentId(documentId)
                                            .label(label)
                                            .sourceFeedbackId(feedbackLog.getId())
                                            .build();
                                    return trainingDataRepository.save(trainingPair);
                                } catch (Exception e) {
                                    log.error("Не удалось обработать citation '{}' для requestId {}", citation.chunkId(), feedbackLog.getRequestId(), e);
                                    return Mono.empty();
                                }
                            });
                })
                .count()
                .doOnSuccess(createdPairs -> log.info(
                        "Сгенерировано {} обучающих пар для requestId {}",
                        createdPairs,
                        feedbackLog.getRequestId()
                ));
    }
}
