package com.svedentsov.qa.orchestration.stream;

import com.svedentsov.qa.orchestration.config.AssistantEventStreamProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.journal.TurnJournalMaintenanceService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssistantEventStreamRetentionJobTest {

    @Mock TurnJournalMaintenanceService journalMaintenance;
    @Mock AssistantEventJournalRepository streamRepository;
    @Mock OrchestrationTimeSource timeSource;
    @Mock OrchestrationBackgroundProcessSupervisor supervisor;

    @Test
    void canonicalRetentionAlwaysPrecedesWireProjectionDeletion() {
        Instant now = Instant.parse("2026-07-11T10:15:30Z");
        Instant cutoff = Instant.parse("2026-06-11T10:15:30Z");
        when(timeSource.now()).thenReturn(now);
        when(journalMaintenance.retainResolvedProjectedBefore(cutoff, 25))
                .thenReturn(Mono.just(3L));
        when(streamRepository.deleteCanonicallyRetainedBefore(cutoff, 25))
                .thenReturn(Mono.just(2L));
        AssistantEventStreamRetentionJob job = new AssistantEventStreamRetentionJob(
                journalMaintenance,
                streamRepository,
                new AssistantEventStreamProperties(600, 60_000, 30, 25),
                timeSource,
                supervisor
        );

        StepVerifier.create(job.retainOnce())
                .assertNext(result -> {
                    assertThat(result.canonicalJournals()).isEqualTo(3);
                    assertThat(result.streamProjections()).isEqualTo(2);
                    assertThat(result.cutoff()).isEqualTo(cutoff);
                })
                .verifyComplete();

        var ordered = inOrder(journalMaintenance, streamRepository);
        ordered.verify(journalMaintenance).retainResolvedProjectedBefore(cutoff, 25);
        ordered.verify(streamRepository).deleteCanonicallyRetainedBefore(cutoff, 25);
    }

    @Test
    void scheduledBoundaryUsesSharedSupervisor() {
        AssistantEventStreamRetentionJob job = new AssistantEventStreamRetentionJob(
                journalMaintenance,
                streamRepository,
                new AssistantEventStreamProperties(600, 60_000, 30, 100),
                timeSource,
                supervisor
        );

        job.scheduledRetention();

        verify(supervisor).launch(
                org.mockito.ArgumentMatchers.eq("assistant-event-stream-retention"),
                org.mockito.ArgumentMatchers.any(Mono.class)
        );
    }
}
