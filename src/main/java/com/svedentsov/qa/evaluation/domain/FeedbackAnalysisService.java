package com.svedentsov.qa.evaluation.domain;

import com.svedentsov.qa.monitoring.domain.FeedbackLogRepository;
import com.svedentsov.qa.monitoring.domain.RagAuditLogRepository;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FeedbackAnalysisService {

    private final FeedbackLogRepository feedbackLogRepository;
    private final RagAuditLogRepository ragAuditLogRepository;

    @Builder
    public record FeedbackContext(
            UUID projectId,
            String originalQuery,
            String badAnswer,
            String userComment,
            List<String> retrievedDocumentIds
    ) {
    }

    @Transactional(readOnly = true)
    public Mono<FeedbackContext> getContextForFeedback(UUID projectId, UUID feedbackId) {
        if (feedbackId == null || projectId == null) {
            return Mono.error(new ProcessingException("RAG_FEEDBACK_PROJECT_SCOPE_REQUIRED"));
        }
        return feedbackLogRepository.findByIdAndProjectId(feedbackId, projectId)
                .switchIfEmpty(Mono.error(new ProcessingException("RAG_FEEDBACK_PROJECT_SCOPE_MISMATCH")))
                .flatMap(feedbackLog -> ragAuditLogRepository.findByRequestIdAndProjectId(
                                feedbackLog.getRequestId(), projectId)
                        .switchIfEmpty(Mono.error(new ProcessingException(
                                "RAG_AUDIT_PROJECT_SCOPE_MISSING_OR_MISMATCH")))
                        .map(auditLog -> FeedbackContext.builder()
                                .projectId(projectId)
                                .originalQuery(auditLog.getOriginalQuery())
                                .badAnswer(auditLog.getLlmAnswer())
                                .userComment(feedbackLog.getUserComment())
                                .retrievedDocumentIds(
                                        Optional.ofNullable(auditLog.getSourceCitations())
                                                .orElse(Collections.emptyList())
                                                .stream()
                                                .map(SourceCitation::chunkId)
                                                .collect(Collectors.toList())
                                )
                                .build()));
    }
}
