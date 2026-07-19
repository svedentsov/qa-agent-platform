package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTranscriptOperationsTest {

    @Test
    void retentionUsesInjectedTimeAndSharedSupervisor() {
        AgentRuntimeRecoveryCoordinator recovery = mock(AgentRuntimeRecoveryCoordinator.class);
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentRuntimeTranscriptMetrics metrics = mock(AgentRuntimeTranscriptMetrics.class);
        OrchestrationBackgroundProcessSupervisor supervisor =
            mock(OrchestrationBackgroundProcessSupervisor.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setNativeToolTranscriptRetentionDays(30);
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        Instant cutoff = Instant.parse("2026-06-11T12:00:00Z");
        when(transcript.enabled()).thenReturn(true);
        when(transcript.deleteTerminalBefore(cutoff)).thenReturn(Mono.just(2L));
        AgentRuntimeTranscriptOperations operations = new AgentRuntimeTranscriptOperations(
            recovery, transcript, properties, metrics, () -> now, supervisor
        );

        operations.cleanupTerminalRuns();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Mono<Void>> work = ArgumentCaptor.forClass(Mono.class);
        verify(supervisor).launch(eq("native-transcript-retention"), work.capture());
        work.getValue().block();
        verify(transcript).deleteTerminalBefore(cutoff);
        verify(metrics).recordRetention(2L);
    }

    @Test
    void startupRecoveryRemainsDisabledByDefault() {
        AgentRuntimeRecoveryCoordinator recovery = mock(AgentRuntimeRecoveryCoordinator.class);
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentRuntimeTranscriptMetrics metrics = mock(AgentRuntimeTranscriptMetrics.class);
        OrchestrationBackgroundProcessSupervisor supervisor =
            mock(OrchestrationBackgroundProcessSupervisor.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        when(transcript.enabled()).thenReturn(true);
        AgentRuntimeTranscriptOperations operations = new AgentRuntimeTranscriptOperations(
            recovery, transcript, properties, metrics, Instant::now, supervisor
        );

        operations.recoverOnStartup();

        verify(supervisor, never()).launch(
            eq("native-transcript-startup-recovery"), org.mockito.ArgumentMatchers.any()
        );
    }
}
