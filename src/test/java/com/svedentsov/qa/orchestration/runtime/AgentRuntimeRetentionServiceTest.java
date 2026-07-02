package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.repository.Query;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeRetentionServiceTest {

    @Mock
    private AgentTaskBoardService taskBoardService;

    @Mock
    private AgentRuntimeTrajectoryRepository trajectoryRepository;

    @Mock
    private AgentSessionLifecycleRepository lifecycleRepository;

    @Mock
    private AgentAsyncDelegationRepository asyncDelegationRepository;

    @Test
    void prunesRuntimeMaintenanceDataWithSeparateCutoffs() {
        Instant now = Instant.parse("2026-06-30T10:00:00Z");
        AgentRuntimeRetentionService service = new AgentRuntimeRetentionService(
                taskBoardService,
                trajectoryRepository,
                lifecycleRepository,
                asyncDelegationRepository
        );
        when(taskBoardService.reclaimStaleLeases(now)).thenReturn(Flux.just(new AgentTask(), new AgentTask()));
        when(trajectoryRepository.deleteByCreatedAtBefore(now.minus(Duration.ofDays(14)))).thenReturn(Mono.just(3));
        when(lifecycleRepository.deleteTerminalBefore(OffsetDateTime.ofInstant(now.minus(Duration.ofDays(30)), ZoneOffset.UTC)))
                .thenReturn(Mono.just(4));
        when(asyncDelegationRepository.deleteTerminalBefore(OffsetDateTime.ofInstant(now.minus(Duration.ofDays(7)), ZoneOffset.UTC)))
                .thenReturn(Mono.just(5));

        StepVerifier.create(service.prune(Duration.ofDays(14), Duration.ofDays(30), Duration.ofDays(7), now))
                .assertNext(result -> {
                    assertThat(result.reclaimedTaskLeases()).isEqualTo(2);
                    assertThat(result.deletedTrajectories()).isEqualTo(3);
                    assertThat(result.deletedLifecycleRecords()).isEqualTo(4);
                    assertThat(result.deletedAsyncDelegationRecords()).isEqualTo(5);
                    assertThat(result.trajectoryCutoff()).isEqualTo(Instant.parse("2026-06-16T10:00:00Z"));
                    assertThat(result.lifecycleCutoff()).isEqualTo(Instant.parse("2026-05-31T10:00:00Z"));
                    assertThat(result.asyncDelegationCutoff()).isEqualTo(Instant.parse("2026-06-23T10:00:00Z"));
                    assertThat(result.prunedAt()).isEqualTo(now);
                })
                .verifyComplete();

        verify(taskBoardService).reclaimStaleLeases(now);
        verify(trajectoryRepository).deleteByCreatedAtBefore(Instant.parse("2026-06-16T10:00:00Z"));
        verify(lifecycleRepository).deleteTerminalBefore(OffsetDateTime.parse("2026-05-31T10:00:00Z"));
        verify(asyncDelegationRepository).deleteTerminalBefore(OffsetDateTime.parse("2026-06-23T10:00:00Z"));
    }

    @Test
    void prunesAsyncDelegationsWithLifecycleTtlByDefault() {
        Instant now = Instant.parse("2026-06-30T10:00:00Z");
        AgentRuntimeRetentionService service = new AgentRuntimeRetentionService(
                taskBoardService,
                trajectoryRepository,
                lifecycleRepository,
                asyncDelegationRepository
        );
        OffsetDateTime sharedCutoff = OffsetDateTime.ofInstant(now.minus(Duration.ofDays(30)), ZoneOffset.UTC);
        when(taskBoardService.reclaimStaleLeases(now)).thenReturn(Flux.empty());
        when(trajectoryRepository.deleteByCreatedAtBefore(now.minus(Duration.ofDays(14)))).thenReturn(Mono.just(0));
        when(lifecycleRepository.deleteTerminalBefore(sharedCutoff)).thenReturn(Mono.just(0));
        when(asyncDelegationRepository.deleteTerminalBefore(sharedCutoff)).thenReturn(Mono.just(2));

        StepVerifier.create(service.prune(Duration.ofDays(14), Duration.ofDays(30), now))
                .assertNext(result -> {
                    assertThat(result.deletedAsyncDelegationRecords()).isEqualTo(2);
                    assertThat(result.asyncDelegationCutoff()).isEqualTo(Instant.parse("2026-05-31T10:00:00Z"));
                })
                .verifyComplete();
    }

    @Test
    void rejectsNonPositiveTtlBeforeDeletingAnything() {
        AgentRuntimeRetentionService service = new AgentRuntimeRetentionService(
                taskBoardService,
                trajectoryRepository,
                lifecycleRepository,
                asyncDelegationRepository
        );

        StepVerifier.create(service.prune(Duration.ZERO, Duration.ofDays(30), Instant.parse("2026-06-30T10:00:00Z")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("TTL траекторий"))
                .verify();

        verifyNoInteractions(taskBoardService, trajectoryRepository, lifecycleRepository, asyncDelegationRepository);
    }

    @Test
    void rejectsNonPositiveAsyncDelegationTtlBeforeDeletingAnything() {
        AgentRuntimeRetentionService service = new AgentRuntimeRetentionService(
                taskBoardService,
                trajectoryRepository,
                lifecycleRepository,
                asyncDelegationRepository
        );

        StepVerifier.create(service.prune(
                        Duration.ofDays(14),
                        Duration.ofDays(30),
                        Duration.ZERO,
                        Instant.parse("2026-06-30T10:00:00Z")
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("TTL фоновых делегаций"))
                .verify();

        verifyNoInteractions(taskBoardService, trajectoryRepository, lifecycleRepository, asyncDelegationRepository);
    }

    @Test
    void lifecycleRepositoryDeletesOnlyTerminalStatuses() throws NoSuchMethodException {
        Query query = AgentSessionLifecycleRepository.class
                .getMethod("deleteTerminalBefore", OffsetDateTime.class)
                .getAnnotation(Query.class);

        assertThat(query.value())
                .contains("'COMPLETED'", "'FAILED'", "'CANCELLED'")
                .doesNotContain("'RUNNING'", "'RESUME_PENDING'", "'SUSPENDED'")
                .contains("updated_at < :cutoff");
    }

    @Test
    void asyncDelegationRepositoryDeletesOnlyTerminalBackgroundHandles() throws NoSuchMethodException {
        Query query = AgentAsyncDelegationRepository.class
                .getMethod("deleteTerminalBefore", OffsetDateTime.class)
                .getAnnotation(Query.class);

        assertThat(query.value())
                .contains("'SUCCEEDED'", "'FAILED'", "'CANCELLED'", "'REJECTED'")
                .doesNotContain("'RUNNING'")
                .contains("updated_at < :cutoff");
    }
}
