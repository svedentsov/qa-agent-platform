package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskOrchestratorTest {

    @Mock
    private TaskLifecycleService taskService;

    @Mock
    private IntentHandler handler;

    @Test
    void executeStreamPropagatesClientCancelToHandlerStream() throws InterruptedException {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                null
        );
        AtomicBoolean handlerCancelled = new AtomicBoolean(false);
        CountDownLatch taskCancelLatch = new CountDownLatch(1);

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(Flux.empty()));
        when(taskService.cancel(taskId)).thenReturn(Mono.fromRunnable(taskCancelLatch::countDown));
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Flux.concat(
                        Flux.just((UniversalResponse) new UniversalResponse.Content("partial answer")),
                        Flux.never()
                ).doOnCancel(() -> handlerCancelled.set(true))
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(taskService);

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted started
                        && started.taskId().equals(taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("partial answer"))
                .thenCancel()
                .verify();

        assertTrue(handlerCancelled.get());
        assertTrue(taskCancelLatch.await(2, TimeUnit.SECONDS));
        verify(taskService).cancel(taskId);
        verify(taskService, never()).completeTask(taskId);
    }
}
