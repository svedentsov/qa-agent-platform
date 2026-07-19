package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.RunStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J3OfficialRunSourceUnitTest {

    private static final UUID RUN_ID = uuid("official-run");
    private static final UUID PROJECT_ID = uuid("project");
    private static final AssistantScope SCOPE = new AssistantScope(
        "tenant-qa", PROJECT_ID, uuid("session"), uuid("workspace"));
    private static final Instant STARTED = Instant.parse("2026-07-14T09:00:00Z");
    private static final Instant FINISHED = STARTED.plusSeconds(30);

    @Test
    void listsAndFreezesCompletedOfficialRunsWithExactEvidence() {
        FakeDatabase data = new FakeDatabase();
        PostgresJ3OfficialRunSource source = new PostgresJ3OfficialRunSource(
            data.database(), new ObjectMapper(), () -> FINISHED.plusSeconds(10));

        var options = source.list(SCOPE).collectList().block();
        assertThat(options).hasSize(3);
        assertThat(options.get(0).status()).isEqualTo(RunStatus.FAILED);
        assertThat(options.get(0).canAnalyze()).isTrue();
        assertThat(options.get(1).status()).isEqualTo(RunStatus.PASSED);
        assertThat(options.get(2).status()).isEqualTo(RunStatus.INCOMPLETE);
        assertThat(options.get(2).startedAt()).isEqualTo(Instant.EPOCH);

        var completed = source.readCompleted(SCOPE, RUN_ID).block();
        assertThat(completed).isNotNull();
        assertThat(completed.sourceDigest()).isEqualTo("9".repeat(64));
        assertThat(completed.authoritativeRun().executedTestIds())
            .containsExactly("test:checkout", "test:health");
        assertThat(completed.authoritativeRun().observations()).hasSize(2);
        assertThat(completed.authoritativeRun().evidence()).singleElement()
            .satisfies(evidence -> assertThat(evidence.contentHash()).isEqualTo("9".repeat(64)));
        assertThat(completed.authoritativeRun().binding().commitHash()).isEqualTo("a".repeat(40));

        var analyzable = source.read(SCOPE, RUN_ID).block();
        assertThat(analyzable).isNotNull();
        assertThat(analyzable.sourceRunId()).isEqualTo(RUN_ID);
        assertThat(analyzable.authoritativeRun()).isEqualTo(completed.authoritativeRun());
    }

    @Test
    void rejectsUnsupportedResultStateAndIncompleteFrozenRun() {
        FakeDatabase unsupported = new FakeDatabase();
        unsupported.resultStatus = "BROKEN";
        PostgresJ3OfficialRunSource source = new PostgresJ3OfficialRunSource(
            unsupported.database(), new ObjectMapper(), () -> FINISHED.plusSeconds(10));
        assertThatThrownBy(() -> source.readCompleted(SCOPE, RUN_ID).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("J3_RUN_RESULT_STATUS_UNSUPPORTED");

        FakeDatabase incomplete = new FakeDatabase();
        incomplete.runStatus = "RUNNING";
        PostgresJ3OfficialRunSource incompleteSource = new PostgresJ3OfficialRunSource(
            incomplete.database(), new ObjectMapper(), () -> FINISHED.plusSeconds(10));
        assertThatThrownBy(() -> incompleteSource.readCompleted(SCOPE, RUN_ID).block())
            .isInstanceOf(IllegalStateException.class);
    }

    private static final class FakeDatabase {
        private String resultStatus = "FAILED";
        private String runStatus = "COMPLETED";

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
            when(spec.map(any(BiFunction.class))).thenAnswer(invocation -> {
                BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
                RowsFetchSpec rows = mock(RowsFetchSpec.class);
                when(rows.one()).thenReturn(Mono.defer(() -> Mono.just(
                    mapper.apply(row(frozen()), mock(RowMetadata.class)))));
                when(rows.all()).thenReturn(Flux.defer(() -> Flux.fromIterable(listRows())
                    .map(values -> mapper.apply(row(values), mock(RowMetadata.class)))));
                return rows;
            });
            return spec;
        }

        private List<Map<String, Object>> listRows() {
            List<Map<String, Object>> rows = new ArrayList<>();
            Map<String, Object> failed = common();
            failed.put("public_status", "FAILED");
            failed.put("unavailable_reason", "");
            rows.add(failed);
            Map<String, Object> passed = common();
            passed.put("id", uuid("passed-run"));
            passed.put("name", "passed run");
            passed.put("public_status", "PASSED");
            passed.put("failed_count", 0);
            passed.put("passed_count", 2);
            passed.put("unavailable_reason", "");
            rows.add(passed);
            Map<String, Object> incomplete = common();
            incomplete.put("id", uuid("incomplete-run"));
            incomplete.put("name", "incomplete run");
            incomplete.put("public_status", "INCOMPLETE");
            incomplete.put("actual_start_date", null);
            incomplete.put("completed_at", null);
            incomplete.put("unavailable_reason", "still running");
            rows.add(incomplete);
            return rows;
        }

        private Map<String, Object> frozen() {
            Map<String, Object> values = common();
            values.put("status", runStatus);
            values.put("source_digest", "9".repeat(64));
            values.put("configuration", "{\"commitHash\":\"" + "a".repeat(40)
                + "\",\"sourceHash\":\"" + "b".repeat(64) + "\"}");
            values.put("results_json", results());
            values.put("actual_end_date", OffsetDateTime.ofInstant(FINISHED, ZoneOffset.UTC));
            values.put("build_number", "42");
            values.put("browser", "chromium");
            values.put("os", "linux");
            values.put("version", "1");
            return values;
        }

        private Map<String, Object> common() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("id", RUN_ID);
            values.put("name", "checkout run");
            values.put("environment", "ci");
            values.put("branch", "main");
            values.put("actual_start_date", STARTED);
            values.put("completed_at", FINISHED);
            values.put("total_cases", 2);
            values.put("passed_count", 1);
            values.put("failed_count", 1);
            return values;
        }

        private String results() {
            return "["
                + "{\"id\":\"" + uuid("failed-result") + "\","
                + "\"testCaseId\":\"test:checkout\",\"status\":\"" + resultStatus + "\","
                + "\"actualResult\":\"expected 200 but got 500\","
                + "\"stackTrace\":\"java.lang.AssertionError: checkout failed\","
                + "\"durationSeconds\":3,\"completedAt\":\"" + FINISHED + "\"},"
                + "{\"id\":\"" + uuid("passed-result") + "\","
                + "\"testCaseId\":\"test:health\",\"status\":\"PASSED\","
                + "\"actualResult\":\"ok\",\"stackTrace\":\"\","
                + "\"durationSeconds\":1,\"executedAt\":\"" + FINISHED + "\"}]";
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
