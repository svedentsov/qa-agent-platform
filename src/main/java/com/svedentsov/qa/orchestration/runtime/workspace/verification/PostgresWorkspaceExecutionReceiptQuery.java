package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.Objects;
import java.util.UUID;

@Component
final class PostgresWorkspaceExecutionReceiptQuery implements WorkspaceExecutionReceiptQuery {

    private final DatabaseClient databaseClient;

    PostgresWorkspaceExecutionReceiptQuery(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Flux<ReceiptReference> findReceipts(UUID runId) {
        return databaseClient.sql("""
                        SELECT receipt.receipt_id, receipt.capability_id
                        FROM agent_task_workspace_step_receipts receipt
                        JOIN agent_task_workspace_runs run
                          ON run.id = receipt.run_id
                         AND run.execution_kind = 'ROUTE'
                        JOIN agent_task_workspace_step_events terminal
                          ON terminal.receipt_id = receipt.receipt_id
                         AND terminal.step_id = receipt.step_id
                        WHERE receipt.run_id = :runId
                          AND terminal.step_status IN (
                              'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED')
                        ORDER BY terminal.sequence_no
                        """)
                .bind("runId", Objects.requireNonNull(runId, "runId"))
                .map((row, metadata) -> new ReceiptReference(
                        row.get("receipt_id", UUID.class),
                        row.get("capability_id", String.class)))
                .all();
    }
}
