package com.svedentsov.qa.monitoring.api;

import com.svedentsov.qa.monitoring.api.dto.FeedbackRequest;
import com.svedentsov.qa.monitoring.domain.FeedbackService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedbackControllerTest {

    @Mock
    private FeedbackService feedbackService;

    @Test
    void waitsForReactivePersistenceBeforeReturningAccepted() {
        FeedbackRequest request = new FeedbackRequest("request-1", true, null);
        when(feedbackService.processFeedback(request)).thenReturn(Mono.empty());

        StepVerifier.create(new FeedbackController(feedbackService).submitFeedback(request))
                .assertNext(response -> {
                    if (response.getStatusCode() != HttpStatus.ACCEPTED) {
                        throw new AssertionError("Expected 202 Accepted");
                    }
                })
                .verifyComplete();
    }

    @Test
    void propagatesPersistenceFailureInsteadOfReturningFalseAccepted() {
        FeedbackRequest request = new FeedbackRequest("request-2", false, null);
        when(feedbackService.processFeedback(request)).thenReturn(Mono.error(new IllegalStateException("db down")));

        StepVerifier.create(new FeedbackController(feedbackService).submitFeedback(request))
                .expectErrorMessage("db down")
                .verify();
    }
}
