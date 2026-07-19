package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueInspection;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueSnapshotProbe;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;

/** Read-only, identifier-free aggregate view of the durable task-board queue. */
@Component
class TaskBoardQueueProbe implements DurableQueueSnapshotProbe {

    static final String QUERY = """
            SELECT
                count(*) FILTER (WHERE task.status = 'QUEUED') AS ready_depth,
                min(task.updated_at) FILTER (WHERE task.status = 'QUEUED') AS ready_oldest_at,
                count(*) FILTER (WHERE task.status IN ('CLAIMED', 'RUNNING')) AS claimed_depth,
                min(task.updated_at) FILTER (
                    WHERE task.status IN ('CLAIMED', 'RUNNING')
                ) AS claimed_oldest_at,
                count(*) FILTER (
                    WHERE task.status IN ('SUCCEEDED', 'FAILED', 'CANCELLED')
                ) AS completed_depth,
                min(task.updated_at) FILTER (
                    WHERE task.status IN ('SUCCEEDED', 'FAILED', 'CANCELLED')
                ) AS completed_oldest_at,
                count(*) FILTER (WHERE task.status = 'BLOCKED') AS isolated_depth,
                min(task.updated_at) FILTER (WHERE task.status = 'BLOCKED') AS isolated_oldest_at,
                count(*) FILTER (WHERE task.status = 'WAITING_APPROVAL') AS operator_action_depth,
                min(task.updated_at) FILTER (
                    WHERE task.status = 'WAITING_APPROVAL'
                ) AS operator_action_oldest_at,
                count(lease.task_id) FILTER (
                    WHERE lease.expires_at <= :observedAt
                ) AS expired_leases,
                count(*) FILTER (
                    WHERE (lease.task_id IS NOT NULL
                            AND task.status NOT IN ('CLAIMED', 'RUNNING'))
                       OR (task.status IN ('CLAIMED', 'RUNNING')
                            AND lease.task_id IS NULL)
                ) AS orphan_leases,
                count(*) FILTER (
                    WHERE lease.task_id IS NOT NULL
                      AND task.claim_version <> lease.fencing_token
                ) AS coordinate_mismatches
            FROM agent_runtime_tasks task
            LEFT JOIN agent_runtime_task_leases lease ON lease.task_id = task.id
            """;

    private final DatabaseClient databaseClient;
    private final TaskBoardQueueProbeRowMapper rowMapper = new TaskBoardQueueProbeRowMapper();

    TaskBoardQueueProbe(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public DurableQueueName queue() {
        return DurableQueueName.TASKBOARD;
    }

    @Override
    public Mono<DurableQueueInspection> inspect(Instant observedAt) {
        Instant observed = Objects.requireNonNull(observedAt, "observedAt");
        return databaseClient.sql(QUERY)
                .bind("observedAt", observed)
                .map((row, metadata) -> rowMapper.map(row, observed))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Task-board queue aggregate query returned no row")));
    }
}
