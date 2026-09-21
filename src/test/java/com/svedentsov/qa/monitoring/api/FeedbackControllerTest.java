package com.svedentsov.qa.monitoring.api;

import com.svedentsov.qa.monitoring.api.dto.FeedbackRequest;
import com.svedentsov.qa.monitoring.domain.FeedbackService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedbackControllerTest {

    @Mock
    private FeedbackService feedbackService;

    @Mock
    private ProjectAccessPolicy projectAccessPolicy;

    @Test
    void waitsForReactivePersistenceBeforeReturningAccepted() {
        FeedbackRequest request = new FeedbackRequest(UUID.randomUUID(), "request-1", true, null);
        when(projectAccessPolicy.requireProjectAccess(request.projectId(), "RAG_FEEDBACK_PROJECT_SCOPE"))
                .thenReturn(Mono.empty());
        when(feedbackService.processFeedback(request)).thenReturn(Mono.empty());

        StepVerifier.create(new FeedbackController(feedbackService, projectAccessPolicy).submitFeedback(request))
                .assertNext(response -> {
                    if (response.getStatusCode() != HttpStatus.ACCEPTED) {
                        throw new AssertionError("Expected 202 Accepted");
                    }
                })
                .verifyComplete();
    }

    @Test
    void propagatesPersistenceFailureInsteadOfReturningFalseAccepted() {
        FeedbackRequest request = new FeedbackRequest(UUID.randomUUID(), "request-2", false, null);
        when(projectAccessPolicy.requireProjectAccess(request.projectId(), "RAG_FEEDBACK_PROJECT_SCOPE"))
                .thenReturn(Mono.empty());
        when(feedbackService.processFeedback(request)).thenReturn(Mono.error(new IllegalStateException("db down")));

        StepVerifier.create(new FeedbackController(feedbackService, projectAccessPolicy).submitFeedback(request))
                .expectErrorMessage("db down")
                .verify();
    }

    @Test
    void rejectsFeedbackBeforePersistenceWhenProjectIsNotAccessible() {
        FeedbackRequest request = new FeedbackRequest(UUID.randomUUID(), "request-3", true, null);
        when(projectAccessPolicy.requireProjectAccess(request.projectId(), "RAG_FEEDBACK_PROJECT_SCOPE"))
                .thenReturn(Mono.error(new IllegalStateException("project denied")));

        StepVerifier.create(new FeedbackController(feedbackService, projectAccessPolicy).submitFeedback(request))
                .expectErrorMessage("project denied")
                .verify();
    }
}
