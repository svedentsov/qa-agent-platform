package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.CreateCommand;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J7ReleaseContextRepositoryUnitTest {

    private static final UUID CAPTURE_ID = uuid("capture");
    private static final UUID ASSISTANT_RUN_ID = uuid("assistant-run");
    private static final AssistantScope SCOPE = new AssistantScope(
        "tenant-j7", uuid("project"), uuid("session"), uuid("workspace"));
    private static final Instant AS_OF = Instant.parse("2026-07-14T09:30:00Z");

    @Test
    void listsCreatesFindsAndResolvesExactReleaseContext() {
        FakeDatabase data = new FakeDatabase();
        PostgresJ7ReleaseContextRepository repository = repository(data);

        var options = repository.eligibleRuns(SCOPE).collectList().block();
        assertThat(options).hasSize(JourneySource.values().length);
        assertThat(options).extracting(option -> option.source())
            .containsExactly(JourneySource.values());
        assertThat(options).allSatisfy(option -> {
            assertThat(option.sourceLabel()).isNotBlank();
            assertThat(option.completedAt()).isAfter(option.startedAt());
        });

        var created = repository.create(command(data.sourceRuns)).block();
        assertThat(created).isNotNull();
        assertThat(created.captureId()).isEqualTo(CAPTURE_ID);
        assertThat(created.sourceRuns()).hasSize(JourneySource.values().length);
        assertThat(created.contextClaims()).extracting(claim -> claim.kind().name())
            .containsExactly("RELEASE_CANDIDATE", "QUALITY_EVIDENCE");

        assertThat(repository.find(SCOPE, CAPTURE_ID).block()).isEqualTo(created);
        assertThat(repository.findByAssistantRun(SCOPE, ASSISTANT_RUN_ID).block())
            .isEqualTo(created);
    }

    @Test
    void failsClosedForMissingRowsAndTamperedContextPayloads() {
        FakeDatabase missing = new FakeDatabase();
        missing.capturePresent = false;
        assertThatThrownBy(() -> repository(missing).find(SCOPE, CAPTURE_ID).block())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("J7_RELEASE_CONTEXT_CAPTURE_NOT_FOUND");
        assertThatThrownBy(() -> repository(missing).create(command(missing.sourceRuns)).block())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("J7_RELEASE_CONTEXT_CAPTURE_NOT_FOUND");

        FakeDatabase noCreate = new FakeDatabase();
        noCreate.createPresent = false;
        assertThatThrownBy(() -> repository(noCreate).create(command(noCreate.sourceRuns)).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("J7_RELEASE_CONTEXT_CAPTURE_NOT_CREATED");

        FakeDatabase noAssistant = new FakeDatabase();
        noAssistant.assistantPresent = false;
        assertThatThrownBy(() -> repository(noAssistant)
            .findByAssistantRun(SCOPE, ASSISTANT_RUN_ID).block())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("J7_RELEASE_CONTEXT_FOR_ASSISTANT_RUN_NOT_FOUND");

        FakeDatabase bindingMismatch = new FakeDatabase();
        bindingMismatch.sourceRows.get(0).put("source_run_id", uuid("tampered-run"));
        assertThatThrownBy(() -> repository(bindingMismatch).find(SCOPE, CAPTURE_ID).block())
            .isInstanceOf(SecurityException.class)
            .hasMessageContaining("J7_RELEASE_CONTEXT_SOURCE_BINDING_MISMATCH");

        FakeDatabase candidateMismatch = new FakeDatabase();
        candidateMismatch.candidatePayload = candidateMismatch.candidatePayload
            .replace("candidate-1", "candidate-tampered");
        assertThatThrownBy(() -> repository(candidateMismatch).find(SCOPE, CAPTURE_ID).block())
            .isInstanceOf(SecurityException.class)
            .hasMessageContaining("J7_RELEASE_CANDIDATE_CONTEXT_MISMATCH");

        FakeDatabase qualityMismatch = new FakeDatabase();
        qualityMismatch.qualityPayload = qualityMismatch.qualityPayload
            .replace("J1_REQUIREMENTS", "J2_REGRESSION");
        assertThatThrownBy(() -> repository(qualityMismatch).find(SCOPE, CAPTURE_ID).block())
            .isInstanceOf(SecurityException.class)
            .hasMessageContaining("J7_QUALITY_EVIDENCE_CONTEXT_MISMATCH");

        FakeDatabase invalidJson = new FakeDatabase();
        invalidJson.sourceRunsJson = "not-json";
        assertThatThrownBy(() -> repository(invalidJson).find(SCOPE, CAPTURE_ID).block())
            .isInstanceOf(SecurityException.class)
            .hasMessageContaining("J7_RELEASE_CONTEXT_JSON_INVALID");
    }

    private static PostgresJ7ReleaseContextRepository repository(FakeDatabase data) {
        return new PostgresJ7ReleaseContextRepository(data.database(), new ObjectMapper());
    }

    private static CreateCommand command(Map<JourneySource, UUID> sourceRuns) {
        return new CreateCommand(
            CAPTURE_ID, uuid("workspace-run"),
            uuid("candidate-step"), uuid("candidate-task"), uuid("candidate-artifact"),
            uuid("candidate-receipt"), uuid("candidate-evidence"),
            uuid("quality-step"), uuid("quality-task"), uuid("quality-artifact"),
            uuid("quality-receipt"), uuid("quality-evidence"),
            SCOPE, "release-1", "1.2.3", "candidate-1", "staging",
            sourceRuns, "qa-owner", "j7-idempotency-key");
    }

    private static final class FakeDatabase {
        private final Map<JourneySource, UUID> sourceRuns = sourceRuns();
        private final List<Map<String, Object>> sourceRows = sourceRows(sourceRuns);
        private String sourceRunsJson = sourceRunsJson(sourceRuns);
        private String candidatePayload = candidatePayload();
        private String qualityPayload = qualityPayload(sourceRuns);
        private boolean createPresent = true;
        private boolean capturePresent = true;
        private boolean assistantPresent = true;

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
                List<Map<String, Object>> values = rows(sql);
                when(rows.one()).thenReturn(Mono.defer(() -> values.isEmpty()
                    ? Mono.empty()
                    : Mono.just(mapper.apply(row(values.get(0)), mock(RowMetadata.class)))));
                when(rows.all()).thenReturn(Flux.defer(() -> Flux.fromIterable(values)
                    .map(value -> mapper.apply(row(value), mock(RowMetadata.class)))));
                return rows;
            });
            return spec;
        }

        private List<Map<String, Object>> rows(String sql) {
            if (sql.contains("WITH candidates AS")) {
                return eligibleRows();
            }
            if (sql.contains("create_agent_j7_release_context_capture")) {
                return createPresent ? List.of(Map.of("capture_id", CAPTURE_ID)) : List.of();
            }
            if (sql.contains("SELECT DISTINCT capture.capture_id")) {
                return assistantPresent ? List.of(Map.of("capture_id", CAPTURE_ID)) : List.of();
            }
            if (sql.contains("SELECT binding.journey_source")) {
                return sourceRows;
            }
            if (sql.contains("SELECT capture.capture_id")) {
                return capturePresent ? List.of(captureRow()) : List.of();
            }
            throw new AssertionError("Unexpected SQL: " + sql);
        }

        private List<Map<String, Object>> eligibleRows() {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (JourneySource source : JourneySource.values()) {
                rows.add(Map.of(
                    "journey_source", source.name(),
                    "run_id", sourceRuns.get(source),
                    "started_at", AS_OF.minusSeconds(60),
                    "completed_at", AS_OF.minusSeconds(30)));
            }
            return rows;
        }

        private Map<String, Object> captureRow() {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("capture_id", CAPTURE_ID);
            row.put("workspace_id", SCOPE.workspaceId());
            row.put("release_id", "release-1");
            row.put("release_version", "1.2.3");
            row.put("candidate_id", "candidate-1");
            row.put("environment", "staging");
            row.put("source_revision", "a".repeat(40));
            row.put("as_of", AS_OF);
            row.put("source_runs_json", sourceRunsJson);
            row.put("source_receipt_set_hash", "b".repeat(64));
            row.put("requested_by", "qa-owner");
            row.put("candidate_artifact_id", uuid("candidate-artifact"));
            row.put("candidate_evidence_id", uuid("candidate-evidence"));
            row.put("quality_artifact_id", uuid("quality-artifact"));
            row.put("quality_evidence_id", uuid("quality-evidence"));
            row.put("candidate_payload", candidatePayload);
            row.put("quality_payload", qualityPayload);
            row.put("created_at", AS_OF);
            row.put("completed_at", AS_OF.plusSeconds(2));
            return row;
        }
    }

    private static Map<JourneySource, UUID> sourceRuns() {
        EnumMap<JourneySource, UUID> runs = new EnumMap<>(JourneySource.class);
        for (JourneySource source : JourneySource.values()) {
            runs.put(source, uuid("source-" + source.name()));
        }
        return Map.copyOf(runs);
    }

    private static List<Map<String, Object>> sourceRows(Map<JourneySource, UUID> runs) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JourneySource source : JourneySource.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("journey_source", source.name());
            row.put("source_run_id", runs.get(source));
            row.put("completed_at", AS_OF.minusSeconds(30));
            rows.add(row);
        }
        return rows;
    }

    private static String sourceRunsJson(Map<JourneySource, UUID> runs) {
        StringBuilder json = new StringBuilder("{");
        for (JourneySource source : JourneySource.values()) {
            if (json.length() > 1) json.append(',');
            json.append('"').append(source.name()).append("\":\"")
                .append(runs.get(source)).append('"');
        }
        return json.append('}').toString();
    }

    private static String candidatePayload() {
        return "{"
            + "\"schemaVersion\":\"qa-context-release-candidate-v1\","
            + "\"releaseId\":\"release-1\",\"releaseVersion\":\"1.2.3\","
            + "\"candidateId\":\"candidate-1\",\"environment\":\"staging\","
            + "\"sourceRevision\":\"" + "a".repeat(40) + "\","
            + "\"asOf\":\"" + AS_OF + "\"}";
    }

    private static String qualityPayload(Map<JourneySource, UUID> runs) {
        StringBuilder json = new StringBuilder(
            "{\"schemaVersion\":\"qa-context-quality-evidence-v1\",\"sourceRuns\":[");
        for (JourneySource source : JourneySource.values()) {
            if (json.charAt(json.length() - 1) == '}') json.append(',');
            json.append("{\"source\":\"").append(source.name())
                .append("\",\"runId\":\"").append(runs.get(source)).append("\"}");
        }
        return json.append("]}").toString();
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
