package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskBoardApiDtosTest {

    @Test
    void snapshotProtectsTasksLeasesAndCountsFromLateMutation() {
        AgentTaskBoardApiDtos.Board board = new AgentTaskBoardApiDtos.Board(
                UUID.randomUUID(),
                "runtime-board",
                "tenant",
                UUID.randomUUID(),
                "workspace",
                UUID.randomUUID(),
                Instant.now(),
                Instant.now()
        );
        AgentTaskBoardApiDtos.Task task = new AgentTaskBoardApiDtos.Task(
                UUID.randomUUID(),
                board.id(),
                null,
                AgentTaskStatus.QUEUED,
                "qa-agent",
                "TASK_WORKER",
                "{}",
                null,
                0,
                null,
                "trace-1",
                Instant.now(),
                Instant.now()
        );
        AgentTaskBoardApiDtos.Lease lease = new AgentTaskBoardApiDtos.Lease(
                task.id(),
                "worker-1",
                Instant.now(),
                Instant.now(),
                Instant.now().plusSeconds(30)
        );
        List<AgentTaskBoardApiDtos.Task> tasks = new ArrayList<>(List.of(task));
        List<AgentTaskBoardApiDtos.Lease> leases = new ArrayList<>(List.of(lease));
        Map<AgentTaskStatus, Long> counts = new LinkedHashMap<>();
        counts.put(AgentTaskStatus.QUEUED, 1L);

        AgentTaskBoardApiDtos.Snapshot snapshot = new AgentTaskBoardApiDtos.Snapshot(
                board,
                tasks,
                leases,
                counts,
                Instant.now()
        );

        tasks.clear();
        leases.clear();
        counts.put(AgentTaskStatus.QUEUED, 99L);

        assertThat(snapshot.tasks()).containsExactly(task);
        assertThat(snapshot.leases()).containsExactly(lease);
        assertThat(snapshot.counts()).containsEntry(AgentTaskStatus.QUEUED, 1L);
        assertThatThrownBy(() -> snapshot.tasks().add(task))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> snapshot.leases().add(lease))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> snapshot.counts().put(AgentTaskStatus.RUNNING, 1L))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotPreservesNullableLegacyCountsWithoutMapCopyOfFailure() {
        Map<AgentTaskStatus, Long> counts = new LinkedHashMap<>();
        counts.put(AgentTaskStatus.RUNNING, null);

        AgentTaskBoardApiDtos.Snapshot snapshot = new AgentTaskBoardApiDtos.Snapshot(
                null,
                null,
                null,
                counts,
                Instant.now()
        );
        counts.put(AgentTaskStatus.RUNNING, 7L);

        assertThat(snapshot.tasks()).isEmpty();
        assertThat(snapshot.leases()).isEmpty();
        assertThat(snapshot.counts()).containsEntry(AgentTaskStatus.RUNNING, null);
        assertThatThrownBy(() -> snapshot.counts().put(AgentTaskStatus.FAILED, 1L))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
