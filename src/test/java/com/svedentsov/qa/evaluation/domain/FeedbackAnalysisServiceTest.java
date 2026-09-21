package com.svedentsov.qa.evaluation.domain;

import com.svedentsov.qa.monitoring.domain.FeedbackLogRepository;
import com.svedentsov.qa.monitoring.domain.RagAuditLogRepository;
import com.svedentsov.qa.shared.exception.ProcessingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedbackAnalysisServiceTest {

    @Mock
    private FeedbackLogRepository feedbackLogRepository;
    @Mock
    private RagAuditLogRepository ragAuditLogRepository;

    @Test
    void rejectsMissingProjectScopeBeforeReadingFeedback() {
        FeedbackAnalysisService service = new FeedbackAnalysisService(
                feedbackLogRepository, ragAuditLogRepository);

        StepVerifier.create(service.getContextForFeedback(null, UUID.randomUUID()))
                .expectErrorSatisfies(error -> {
                    if (!(error instanceof ProcessingException)) {
                        throw new AssertionError("Expected a scoped feedback error", error);
                    }
                    if (!"RAG_FEEDBACK_PROJECT_SCOPE_REQUIRED".equals(error.getMessage())) {
                        throw new AssertionError("Unexpected error code: " + error.getMessage());
                    }
                })
                .verify();

        verifyNoInteractions(feedbackLogRepository, ragAuditLogRepository);
    }

    @Test
    void rejectsFeedbackWhenItIsNotOwnedByRequestedProject() {
        UUID feedbackId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(feedbackLogRepository.findByIdAndProjectId(feedbackId, projectId))
                .thenReturn(Mono.empty());

        FeedbackAnalysisService service = new FeedbackAnalysisService(
                feedbackLogRepository, ragAuditLogRepository);

        StepVerifier.create(service.getContextForFeedback(projectId, feedbackId))
                .expectErrorSatisfies(error -> {
                    if (!(error instanceof ProcessingException)) {
                        throw new AssertionError("Expected a project mismatch error", error);
                    }
                    if (!"RAG_FEEDBACK_PROJECT_SCOPE_MISMATCH".equals(error.getMessage())) {
                        throw new AssertionError("Unexpected error code: " + error.getMessage());
                    }
                })
                .verify();

        verify(feedbackLogRepository).findByIdAndProjectId(feedbackId, projectId);
        verifyNoInteractions(ragAuditLogRepository);
    }
}
