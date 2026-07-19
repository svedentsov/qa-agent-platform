package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.prompt.application.service.PromptUserResolver;
import com.svedentsov.qa.prompt.application.service.UserPromptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PromptUsageRecorderTest {

    private UserPromptService userPromptService;
    private PromptUserResolver promptUserResolver;
    private PromptUsageRecorder recorder;

    @BeforeEach
    void setUp() {
        userPromptService = mock(UserPromptService.class);
        promptUserResolver = mock(PromptUserResolver.class);
        recorder = new PromptUsageRecorder(userPromptService, promptUserResolver);
    }

    @Test
    void lazilyRecordsEachDistinctNonNullPromptOnce() {
        UUID firstPromptId = UUID.randomUUID();
        UUID secondPromptId = UUID.randomUUID();
        AssistantPromptUsage first = usage(firstPromptId);
        AssistantPromptUsage duplicate = usage(firstPromptId);
        AssistantPromptUsage second = usage(secondPromptId);
        AssistantPromptUsage withoutId = usage(null);
        when(promptUserResolver.resolve()).thenReturn(Mono.just("qa-user"));
        when(userPromptService.incrementUsage(firstPromptId, "qa-user")).thenReturn(Mono.empty());
        when(userPromptService.incrementUsage(secondPromptId, "qa-user")).thenReturn(Mono.empty());

        Mono<Void> recording = recorder.recordForNewTurn(
                Arrays.asList(first, duplicate, null, withoutId, second)
        );
        verifyNoInteractions(promptUserResolver, userPromptService);

        StepVerifier.create(recording).verifyComplete();

        verify(promptUserResolver).resolve();
        verify(userPromptService).incrementUsage(firstPromptId, "qa-user");
        verify(userPromptService).incrementUsage(secondPromptId, "qa-user");
        verify(userPromptService, never()).incrementUsage(null, "qa-user");
    }

    @Test
    void emptyOrIdlessUsageSkipsUserResolution() {
        StepVerifier.create(recorder.recordForNewTurn(null)).verifyComplete();
        StepVerifier.create(recorder.recordForNewTurn(List.of())).verifyComplete();
        StepVerifier.create(recorder.recordForNewTurn(List.of(usage(null)))).verifyComplete();

        verifyNoInteractions(promptUserResolver, userPromptService);
    }

    @Test
    void usageFailureRemainsInTheAcceptanceReactiveChain() {
        UUID promptId = UUID.randomUUID();
        IllegalStateException failure = new IllegalStateException("usage write failed");
        when(promptUserResolver.resolve()).thenReturn(Mono.just("qa-user"));
        when(userPromptService.incrementUsage(promptId, "qa-user"))
                .thenReturn(Mono.error(failure));

        StepVerifier.create(recorder.recordForNewTurn(List.of(usage(promptId))))
                .expectErrorMatches(error -> error == failure)
                .verify();
    }

    private static AssistantPromptUsage usage(UUID promptId) {
        return new AssistantPromptUsage(promptId, "helper", Map.of(), "hash", "insert");
    }
}
