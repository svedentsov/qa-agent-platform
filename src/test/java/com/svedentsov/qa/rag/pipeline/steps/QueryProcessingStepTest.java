package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.rag.agent.QueryProcessingPipeline;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QueryProcessingStepTest {

    @Mock
    private QueryProcessingPipeline queryProcessingPipeline;

    @Mock
    private TaskLifecycleService taskLifecycleService;

    @Mock
    private AssistantTaskEventPort taskEventPort;

    @Test
    void progressLookupFailureStopsTheMainStepAndRemainsObservable() {
        UUID sessionId = UUID.randomUUID();
        IllegalStateException failure = new IllegalStateException("task lookup failed");
        when(taskLifecycleService.getActiveTaskForSession(sessionId)).thenReturn(Mono.error(failure));
        QueryProcessingStep step = new QueryProcessingStep(
                queryProcessingPipeline,
                taskLifecycleService,
                taskEventPort
        );
        RagFlowContext context = new RagFlowContext(
                "query",
                List.of(),
                5,
                0.7,
                sessionId,
                List.of(),
                List.of()
        );

        StepVerifier.create(step.process(context))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(failure))
                .verify();

        verifyNoInteractions(queryProcessingPipeline, taskEventPort);
    }
}
