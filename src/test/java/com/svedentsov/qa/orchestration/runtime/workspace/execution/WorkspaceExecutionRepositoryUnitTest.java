package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceExecutionRepositoryUnitTest {

    private static final Instant NOW = Instant.parse("2026-07-14T10:00:00Z");
    private static final UUID RUN_ID = uuid("run");
    private static final UUID EVENT_ID = uuid("event");
    private static final UUID CLAIM_TOKEN = uuid("claim");
    private static final Scope SCOPE = new Scope("tenant", uuid("project"), uuid("session"));
    private static final WorkspaceExecutionCodec.EncodedPayload PAYLOAD =
        new WorkspaceExecutionCodec.EncodedPayload("{}", "a".repeat(64));

    @Test
    void executesEveryRepositoryOperationAndMapsDurableRows() {
        FakeDatabase data = new FakeDatabase();
        PostgresWorkspaceExecutionRepository repository = repository(data);

        StartResult started = repository.start(startCommand(null), PAYLOAD).block();
        assertThat(started).isNotNull();
        assertThat(started.runId()).isEqualTo(RUN_ID);
        assertThat(started.createdNew()).isTrue();
        assertThat(started.queuedTaskIds()).containsExactly(uuid("queued-task"));

        StartResult replayed = repository.start(startCommand(NOW.plusSeconds(60)), PAYLOAD).block();
        assertThat(replayed).isEqualTo(started);

        CompletionResult completed = repository.complete(verifiedReceipt(), PAYLOAD).block();
        assertThat(completed).isNotNull();
        assertThat(completed.stepStatus()).isEqualTo(StepOutcome.SUCCEEDED);
        assertThat(completed.runStatus()).isEqualTo(StepOutcome.SUCCEEDED);
        assertThat(repository.completeContextCapture(verifiedReceipt(), PAYLOAD).block())
            .isEqualTo(completed);

        data.runStatus = null;
        assertThat(repository.complete(verifiedReceipt(), PAYLOAD).block().runStatus()).isNull();

        assertThat(repository.heartbeat(heartbeat(), Duration.ofSeconds(5)).block())
            .isEqualTo(NOW.plusSeconds(30));
        assertThat(repository.promoteCompletionOutbox(0).block()).isEqualTo(3);
        assertThat(repository.promoteCompletionOutbox(2_000).block()).isEqualTo(3);

        var messages = repository.claimCompletionInbox(" worker ", 5, Duration.ofMinutes(1))
            .collectList().block();
        assertThat(messages).singleElement().satisfies(message -> {
            assertThat(message.eventId()).isEqualTo(EVENT_ID);
            assertThat(message.claimToken()).isEqualTo(CLAIM_TOKEN);
            assertThat(message.eventType()).isEqualTo("RUN_COMPLETED");
        });
        assertThat(repository.acknowledgeCompletion(EVENT_ID, "worker", CLAIM_TOKEN).block())
            .isTrue();
        assertThat(repository.failCompletion(EVENT_ID, "worker", CLAIM_TOKEN, null,
            Duration.ofSeconds(1)).block()).isTrue();
        assertThat(repository.failCompletion(EVENT_ID, "worker", CLAIM_TOKEN,
            "x".repeat(3_000), Duration.ofHours(1)).block()).isTrue();
    }

    @Test
    void reportsEmptyDurableResultsAndValidatesBounds() {
        FakeDatabase empty = new FakeDatabase();
        empty.empty = true;
        PostgresWorkspaceExecutionRepository repository = repository(empty);

        assertCode(repository.start(startCommand(null), PAYLOAD),
            WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        assertCode(repository.complete(verifiedReceipt(), PAYLOAD),
            WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        assertCode(repository.completeContextCapture(verifiedReceipt(), PAYLOAD),
            WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        assertCode(repository.heartbeat(heartbeat(), Duration.ofSeconds(5)),
            WorkspaceExecutionFailureCode.STALE_LEASE);
        assertThat(repository.promoteCompletionOutbox(5).block()).isZero();
        assertThat(repository.claimCompletionInbox("worker", 5, Duration.ofSeconds(5))
            .collectList().block()).isEmpty();
        assertThat(repository.acknowledgeCompletion(EVENT_ID, "worker", CLAIM_TOKEN).block())
            .isFalse();
        assertThat(repository.failCompletion(EVENT_ID, "worker", CLAIM_TOKEN, "failed",
            Duration.ofSeconds(1)).block()).isFalse();

        assertInvalid(() -> repository.heartbeat(heartbeat(), null));
        assertInvalid(() -> repository.heartbeat(heartbeat(), Duration.ZERO));
        assertInvalid(() -> repository.heartbeat(heartbeat(), Duration.ofSeconds(4)));
        assertInvalid(() -> repository.heartbeat(heartbeat(), Duration.ofSeconds(3_601)));
        assertThatThrownBy(() -> repository.claimCompletionInbox(" ", 1,
            Duration.ofSeconds(5)).collectList().block())
            .isInstanceOfSatisfying(WorkspaceExecutionException.class,
                error -> assertThat(error.code()).isEqualTo(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND));
        assertThatThrownBy(() -> repository.claimCompletionInbox("x".repeat(161), 1,
            Duration.ofSeconds(5)).collectList().block())
            .isInstanceOf(WorkspaceExecutionException.class);
        assertThatThrownBy(() -> repository.failCompletion(EVENT_ID, "worker", CLAIM_TOKEN,
            "failed", Duration.ofMillis(500)).block())
            .isInstanceOfSatisfying(WorkspaceExecutionException.class,
                error -> assertThat(error.code()).isEqualTo(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND));
    }

    @Test
    void mapsDatabaseStatesToStableStartCompletionAndHeartbeatFailures() {
        Map<String, WorkspaceExecutionFailureCode> startCodes = Map.of(
            "22023", WorkspaceExecutionFailureCode.INVALID_COMMAND,
            "23505", WorkspaceExecutionFailureCode.IDEMPOTENCY_CONFLICT,
            "42501", WorkspaceExecutionFailureCode.SCOPE_MISMATCH,
            "P4201", WorkspaceExecutionFailureCode.ROUTE_REJECTED,
            "P4202", WorkspaceExecutionFailureCode.PROFILE_MISMATCH,
            "55000", WorkspaceExecutionFailureCode.BOARD_UNAVAILABLE,
            "ZZZZZ", WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        startCodes.forEach((state, code) -> {
            FakeDatabase data = failing(state);
            assertCode(repository(data).start(startCommand(null), PAYLOAD), code);
        });

        Map<String, WorkspaceExecutionFailureCode> completionCodes = Map.of(
            "22023", WorkspaceExecutionFailureCode.RECEIPT_REJECTED,
            "23505", WorkspaceExecutionFailureCode.IDEMPOTENCY_CONFLICT,
            "23514", WorkspaceExecutionFailureCode.IDEMPOTENCY_CONFLICT,
            "42501", WorkspaceExecutionFailureCode.SCOPE_MISMATCH,
            "55000", WorkspaceExecutionFailureCode.STALE_LEASE,
            "ZZZZZ", WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        completionCodes.forEach((state, code) -> {
            FakeDatabase data = failing(state);
            assertCode(repository(data).complete(verifiedReceipt(), PAYLOAD), code);
        });

        Map<String, WorkspaceExecutionFailureCode> heartbeatCodes = Map.of(
            "22023", WorkspaceExecutionFailureCode.INVALID_COMMAND,
            "55000", WorkspaceExecutionFailureCode.STALE_LEASE,
            "ZZZZZ", WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        heartbeatCodes.forEach((state, code) -> {
            FakeDatabase data = failing(state);
            assertCode(repository(data).heartbeat(heartbeat(), Duration.ofSeconds(5)), code);
        });

        WorkspaceExecutionException existing = new WorkspaceExecutionException(
            WorkspaceExecutionFailureCode.SCOPE_MISMATCH, "already mapped");
        FakeDatabase passthrough = new FakeDatabase();
        passthrough.failure = existing;
        assertThatThrownBy(() -> repository(passthrough)
            .start(startCommand(null), PAYLOAD).block()).isSameAs(existing);
        assertThatThrownBy(() -> repository(passthrough)
            .complete(verifiedReceipt(), PAYLOAD).block()).isSameAs(existing);
        assertThatThrownBy(() -> repository(passthrough)
            .heartbeat(heartbeat(), Duration.ofSeconds(5)).block()).isSameAs(existing);
    }

    @Test
    void mapsDispatcherFailuresAndNestedDatabaseCauses() {
        FakeDatabase data = failing("ZZZZZ");
        PostgresWorkspaceExecutionRepository repository = repository(data);
        assertCode(repository.promoteCompletionOutbox(5),
            WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        assertCode(repository.claimCompletionInbox("worker", 5, Duration.ofSeconds(5))
            .collectList(), WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        assertCode(repository.acknowledgeCompletion(EVENT_ID, "worker", CLAIM_TOKEN),
            WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);
        assertCode(repository.failCompletion(EVENT_ID, "worker", CLAIM_TOKEN, "failed",
            Duration.ofSeconds(1)), WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE);

        R2dbcException databaseError = databaseError("42501");
        FakeDatabase nested = new FakeDatabase();
        nested.failure = new IllegalStateException("wrapper", databaseError);
        assertCode(repository(nested).start(startCommand(null), PAYLOAD),
            WorkspaceExecutionFailureCode.SCOPE_MISMATCH);
    }

    private static PostgresWorkspaceExecutionRepository repository(FakeDatabase data) {
        return new PostgresWorkspaceExecutionRepository(data.database(), new ObjectMapper());
    }

    private static FakeDatabase failing(String state) {
        FakeDatabase data = new FakeDatabase();
        data.failure = databaseError(state);
        return data;
    }

    private static R2dbcException databaseError(String state) {
        R2dbcException error = mock(R2dbcException.class);
        when(error.getSqlState()).thenReturn(state);
        return error;
    }

    private static void assertCode(Mono<?> result, WorkspaceExecutionFailureCode code) {
        assertThatThrownBy(result::block)
            .isInstanceOfSatisfying(WorkspaceExecutionException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
            .isInstanceOfSatisfying(WorkspaceExecutionException.class,
                error -> assertThat(error.code()).isEqualTo(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND));
    }

    private static StartCommand startCommand(Instant deadline) {
        RouteBinding route = new RouteBinding(uuid("route"), WorkspaceJourney.J2_IMPACT_REGRESSION,
            1, "route-definition", 2, "1".repeat(64), "2".repeat(64));
        FrozenProfileBinding profile = new FrozenProfileBinding(
            "agent-mode", "mode-fingerprint", "3".repeat(64));
        StepPlan step = new StepPlan(uuid("step"), uuid("queued-task"), "impact",
            List.of(), "impact-analyzer", "1.0", AgentCapabilityType.SYSTEM_AGENT,
            "impact-analyzer", "AGENT", Map.of("revision", "abc"), "trace-1");
        return new StartCommand(RUN_ID, uuid("workspace"), "start-key", SCOPE,
            "qa-owner", deadline, new RunPlan(route, profile, List.of(step)));
    }

    private static VerifiedReceipt verifiedReceipt() {
        return mock(VerifiedReceipt.class);
    }

    private static HeartbeatCommand heartbeat() {
        return new HeartbeatCommand(RUN_ID, uuid("step"), uuid("queued-task"),
            uuid("board"), "worker", 7L, SCOPE);
    }

    private static final class FakeDatabase {
        private Throwable failure;
        private boolean empty;
        private String runStatus = "SUCCEEDED";

        private DatabaseClient database() {
            DatabaseClient database = mock(DatabaseClient.class);
            when(database.sql(anyString())).thenAnswer(invocation ->
                executeSpec(invocation.getArgument(0)));
            return database;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private DatabaseClient.GenericExecuteSpec executeSpec(String sql) {
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
            when(spec.bind(anyString(), any())).thenReturn(spec);
            when(spec.bindNull(anyString(), any(Class.class))).thenReturn(spec);
            when(spec.map(any(BiFunction.class))).thenAnswer(invocation -> {
                BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
                RowsFetchSpec rows = mock(RowsFetchSpec.class);
                if (failure != null) {
                    when(rows.one()).thenReturn(Mono.error(failure));
                    when(rows.all()).thenReturn(Flux.error(failure));
                } else if (empty) {
                    when(rows.one()).thenReturn(Mono.empty());
                    when(rows.all()).thenReturn(Flux.empty());
                } else {
                    Map<String, Object> values = values(sql);
                    when(rows.one()).thenReturn(Mono.defer(() -> Mono.just(
                        mapper.apply(row(values), mock(RowMetadata.class)))));
                    when(rows.all()).thenReturn(Flux.defer(() -> Flux.just(
                        mapper.apply(row(values), mock(RowMetadata.class)))));
                }
                return rows;
            });
            return spec;
        }

        private Map<String, Object> values(String sql) {
            Map<String, Object> row = new LinkedHashMap<>();
            if (sql.contains("start_agent_task_workspace_run")) {
                row.put("run_id", RUN_ID);
                row.put("created_new", true);
                row.put("queued_task_ids", "[\"" + uuid("queued-task") + "\"]");
            } else if (sql.contains("complete_agent_task_workspace")) {
                row.put("receipt_id", uuid("receipt"));
                row.put("accepted_new", true);
                row.put("step_status", "SUCCEEDED");
                row.put("opened_task_ids", "[\"" + uuid("next-task") + "\"]");
                row.put("run_status", runStatus);
                row.put("outbox_event_id", EVENT_ID);
            } else if (sql.contains("heartbeat_agent_task_workspace_step")) {
                row.put("expires_at", NOW.plusSeconds(30));
            } else if (sql.contains("promote_agent_task_workspace_completion_outbox")) {
                row.put("promoted", 3);
            } else if (sql.contains("claim_agent_task_workspace_completion_inbox")) {
                row.put("event_id", EVENT_ID);
                row.put("run_id", RUN_ID);
                row.put("workspace_id", uuid("workspace"));
                row.put("board_id", uuid("board"));
                row.put("event_type", "RUN_COMPLETED");
                row.put("payload_hash", "4".repeat(64));
                row.put("payload_json", "{}");
                row.put("claim_token", CLAIM_TOKEN);
            } else if (sql.contains("acknowledge_agent_task_workspace_completion_inbox")) {
                row.put("acknowledged", true);
            } else if (sql.contains("fail_agent_task_workspace_completion_inbox")) {
                row.put("released", true);
            } else {
                throw new AssertionError("Unexpected SQL: " + sql);
            }
            return row;
        }
    }

    private static Row row(Map<String, Object> values) {
        Row row = mock(Row.class);
        when(row.get(anyString())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
        when(row.get(anyString(), any(Class.class))).thenAnswer(invocation ->
            values.get(invocation.getArgument(0)));
        return row;
    }

    private static UUID uuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
