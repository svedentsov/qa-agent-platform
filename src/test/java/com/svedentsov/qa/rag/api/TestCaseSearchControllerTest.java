package com.svedentsov.qa.rag.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.rag.api.dto.ManualIndexRequest;
import com.svedentsov.qa.rag.domain.TestCaseService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestCaseSearchControllerTest {

    @Mock
    private TestCaseService testCaseService;

    @Mock
    private AgentPipelineExecutionService pipelineExecutionService;

    @Test
    void manualIndexRespondsOnlyAfterIndexingCompletes() {
        ManualIndexRequest request = request();
        Sinks.Empty<Void> completion = Sinks.empty();
        when(testCaseService.indexManualTestCase(request)).thenReturn(completion.asMono());
        TestCaseSearchController controller =
                new TestCaseSearchController(testCaseService, pipelineExecutionService);

        StepVerifier.create(controller.indexManually(request))
                .expectSubscription()
                .expectNoEvent(Duration.ofMillis(10))
                .then(() -> completion.tryEmitEmpty())
                .assertNext(response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT))
                .verifyComplete();
    }

    @Test
    void manualIndexPropagatesIndexingFailureInsteadOfAcknowledgingIt() {
        ManualIndexRequest request = request();
        IllegalStateException failure = new IllegalStateException("indexing failed");
        when(testCaseService.indexManualTestCase(request)).thenReturn(Mono.error(failure));
        TestCaseSearchController controller =
                new TestCaseSearchController(testCaseService, pipelineExecutionService);

        StepVerifier.create(controller.indexManually(request))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(failure))
                .verify();
    }

    private ManualIndexRequest request() {
        return new ManualIndexRequest(
                "src/test/java/example/ManualTest.java",
                "A sufficiently long manual test case body used to verify completion semantics."
        );
    }
}
