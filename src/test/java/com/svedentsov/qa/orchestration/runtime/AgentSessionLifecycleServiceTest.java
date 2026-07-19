package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.admission.SessionTurnLease;
import com.svedentsov.qa.orchestration.runtime.admission.SessionTurnLeaseReader;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentSessionLifecycleServiceTest {

    @Test
    void liveAdmissionLeaseRemainsRunningAndIsNotAutoRecoveredOnStartup() {
        AgentSessionLifecycleRepository repository = mock(AgentSessionLifecycleRepository.class);
        SessionTurnLeaseReader leases = mock(SessionTurnLeaseReader.class);
        AgentSessionLifecycleService durableService = new AgentSessionLifecycleService(
                repository,
                new OrchestrationBackgroundProcessSupervisor(),
                leases);
        UUID sessionId = UUID.randomUUID();
        UUID staleProjectedTask = UUID.randomUUID();
        UUID liveTask = UUID.randomUUID();
        AgentSessionLifecycleRecord record = AgentSessionLifecycleRecord.builder()
                .sessionId(sessionId)
                .activeTaskId(staleProjectedTask)
                .status(AgentSessionLifecycleService.AgentSessionStatus.RUNNING.name())
                .resumeReason("runtime-started")
                .restartCount(0)
                .cleanShutdownMarker(false)
                .activeProcessGuard(true)
                .resumePending(false)
                .updatedAt(OffsetDateTime.now())
                .build();
        SessionTurnLease liveLease = mock(SessionTurnLease.class);
        when(liveLease.workId()).thenReturn(liveTask);
        when(repository.findRestartCandidates()).thenReturn(Flux.just(record));
        when(leases.findActive(sessionId)).thenReturn(Mono.just(liveLease));
        stubUpsert(repository);

        durableService.recoverDurableSessionsOnStartup();

        AgentSessionLifecycleService.AgentSessionLifecycleState state = durableService.snapshot(sessionId);
        assertThat(state.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RUNNING);
        assertThat(state.activeTaskId()).isEqualTo(liveTask);
        assertThat(state.resumeReason()).isEqualTo("live-runtime-admission-owner");
        assertThat(state.restartCount()).isZero();
        assertThat(state.resumePending()).isFalse();
        verify(leases).findActive(sessionId);
    }

    private final AgentSessionLifecycleService service = new AgentSessionLifecycleService(
            null,
            new OrchestrationBackgroundProcessSupervisor()
    );

    @Test
    void marksRunningAndCompletedSessionLifecycle() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        AgentSessionLifecycleService.AgentSessionLifecycleState running =
                service.markRunning(sessionId, taskId);

        assertThat(running.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RUNNING);
        assertThat(running.activeTaskId()).isEqualTo(taskId);
        assertThat(running.activeProcessGuard()).isTrue();

        AgentSessionLifecycleService.AgentSessionLifecycleState completed =
                service.markCompleted(sessionId, taskId);

        assertThat(completed.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.COMPLETED);
        assertThat(completed.cleanShutdownMarker()).isTrue();
        assertThat(completed.resumePending()).isFalse();
    }

    @Test
    void exportsTypedTraceSummaryContract() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        AgentSessionLifecycleService.AgentSessionLifecycleState running =
                service.markRunning(sessionId, taskId);

        assertThat(running.toTraceSummary())
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("activeTaskId", taskId.toString())
                .containsEntry("status", AgentSessionLifecycleService.AgentSessionStatus.RUNNING.name())
                .containsEntry("resumeReason", "runtime-started")
                .containsEntry("restartCount", 0)
                .containsEntry("cleanShutdownMarker", false)
                .containsEntry("activeProcessGuard", true)
                .containsEntry("resumePending", false)
                .containsKey("updatedAt");
        Map<String, Object> summary = AgentSessionLifecycleTraceSummary.from(running).toMap();
        assertThat(summary).isEqualTo(running.toTraceSummary());
        assertThatThrownBy(() -> summary.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsLifecycleTraceStatusAndResumeReasonBeforeExportingMap() {
        String secret = "TOKEN_SECRET_LIFECYCLE_TRACE_20260630";
        Map<String, Object> summary = new AgentSessionLifecycleTraceSummary(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "RUNNING token=" + secret,
                "resume password=" + secret,
                0,
                false,
                true,
                false,
                Instant.parse("2026-06-30T10:00:00Z")
        ).toMap();

        assertThat(summary.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(summary)
                .containsEntry("restartCount", 0)
                .containsEntry("activeProcessGuard", true);
    }

    @Test
    void storesRecoverableFailureAsResumePendingWithRedactedReason() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        AgentSessionLifecycleService.AgentSessionLifecycleState failed =
                service.markFailed(sessionId, taskId, true, "password=SECRET_VALUE_123");

        assertThat(failed.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RESUME_PENDING);
        assertThat(failed.resumePending()).isTrue();
        assertThat(failed.resumeReason()).doesNotContain("SECRET_VALUE_123");
        assertThat(failed.resumeReason()).contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void recoversActiveProcessesAfterRestartAndSuspendsStuckLoop() {
        UUID sessionId = UUID.randomUUID();
        UUID activeProcessId = UUID.randomUUID();

        AgentSessionLifecycleService.AgentSessionLifecycleState first =
                service.recoverAfterRestart(sessionId, List.of(activeProcessId), false);
        AgentSessionLifecycleService.AgentSessionLifecycleState second =
                service.recoverAfterRestart(sessionId, List.of(activeProcessId), false);
        AgentSessionLifecycleService.AgentSessionLifecycleState third =
                service.recoverAfterRestart(sessionId, List.of(activeProcessId), false);

        assertThat(first.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RESUME_PENDING);
        assertThat(first.resumePending()).isTrue();
        assertThat(second.restartCount()).isEqualTo(2);
        assertThat(third.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.SUSPENDED);
        assertThat(third.resumeReason()).isEqualTo("stuck-loop-detected");
    }

    @Test
    void persistsLifecycleTransitionsToDurableRepository() {
        AgentSessionLifecycleRepository repository = mock(AgentSessionLifecycleRepository.class);
        AgentSessionLifecycleService durableService = new AgentSessionLifecycleService(
                repository,
                new OrchestrationBackgroundProcessSupervisor()
        );
        stubUpsert(repository);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        durableService.markRunning(sessionId, taskId);

        verify(repository).upsert(
                any(UUID.class),
                nullable(UUID.class),
                any(String.class),
                nullable(String.class),
                anyInt(),
                anyBoolean(),
                anyBoolean(),
                anyBoolean(),
                any(OffsetDateTime.class)
        );
        AgentSessionLifecycleService.AgentSessionLifecycleState state = durableService.snapshot(sessionId);
        assertThat(state.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RUNNING);
    }

    @Test
    void recoversFreshDurableActiveProcessAsResumePending() {
        AgentSessionLifecycleRepository repository = mock(AgentSessionLifecycleRepository.class);
        AgentSessionLifecycleService durableService = new AgentSessionLifecycleService(
                repository,
                new OrchestrationBackgroundProcessSupervisor()
        );
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentSessionLifecycleRecord record = AgentSessionLifecycleRecord.builder()
                .sessionId(sessionId)
                .activeTaskId(taskId)
                .status(AgentSessionLifecycleService.AgentSessionStatus.RUNNING.name())
                .resumeReason("runtime-started")
                .restartCount(0)
                .cleanShutdownMarker(false)
                .activeProcessGuard(true)
                .resumePending(false)
                .updatedAt(OffsetDateTime.now())
                .build();
        when(repository.findRestartCandidates()).thenReturn(Flux.just(record));
        stubUpsert(repository);

        durableService.recoverDurableSessionsOnStartup();

        AgentSessionLifecycleService.AgentSessionLifecycleState state = durableService.snapshot(sessionId);
        assertThat(state.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RESUME_PENDING);
        assertThat(state.resumeReason()).isEqualTo("restart-with-active-process");
        assertThat(state.resumePending()).isTrue();
    }

    @Test
    void suspendsExpiredDurableActiveProcessAfterRestart() {
        AgentSessionLifecycleRepository repository = mock(AgentSessionLifecycleRepository.class);
        AgentSessionLifecycleService durableService = new AgentSessionLifecycleService(
                repository,
                new OrchestrationBackgroundProcessSupervisor()
        );
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentSessionLifecycleRecord record = AgentSessionLifecycleRecord.builder()
                .sessionId(sessionId)
                .activeTaskId(taskId)
                .status(AgentSessionLifecycleService.AgentSessionStatus.RUNNING.name())
                .resumeReason("runtime-started")
                .restartCount(0)
                .cleanShutdownMarker(false)
                .activeProcessGuard(true)
                .resumePending(false)
                .updatedAt(OffsetDateTime.now().minusHours(2))
                .build();
        when(repository.findRestartCandidates()).thenReturn(Flux.just(record));
        stubUpsert(repository);

        durableService.recoverDurableSessionsOnStartup();

        AgentSessionLifecycleService.AgentSessionLifecycleState state = durableService.snapshot(sessionId);
        assertThat(state.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.SUSPENDED);
        assertThat(state.resumeReason()).isEqualTo("active-process-expired");
    }

    private void stubUpsert(AgentSessionLifecycleRepository repository) {
        when(repository.upsert(
                any(UUID.class),
                nullable(UUID.class),
                any(String.class),
                nullable(String.class),
                anyInt(),
                anyBoolean(),
                anyBoolean(),
                anyBoolean(),
                any(OffsetDateTime.class)
        )).thenReturn(Mono.just(1));
    }
}
