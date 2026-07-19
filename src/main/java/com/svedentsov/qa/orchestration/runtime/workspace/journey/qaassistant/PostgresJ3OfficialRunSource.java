package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunBinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunLocator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunOutcome;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunPurpose;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.TestObservation;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.TestOutcome;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.NO_HASH;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.*;

/** Freezes real completed TMS rows into the strict J3 run contract. */
@Component
public final class PostgresJ3OfficialRunSource implements J3OfficialRunSource {

    private static final String SOURCE_LABEL = "Прогоны проекта";
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final OrchestrationTimeSource timeSource;

    public PostgresJ3OfficialRunSource(
            DatabaseClient database,
            ObjectMapper mapper,
            OrchestrationTimeSource timeSource
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Override
    public Flux<OfficialRunOption> list(AssistantScope scope) {
        AssistantScope exact = Objects.requireNonNull(scope, "scope");
        return database.sql("""
                        SELECT run.id, run.name, run.status, run.environment, run.branch,
                               run.actual_start_date, COALESCE(run.completed_at, run.actual_end_date) AS completed_at,
                               COALESCE(run.total_cases, 0) AS total_cases,
                               COALESCE(run.passed_count, 0) AS passed_count,
                               COALESCE(run.failed_count, 0) AS failed_count,
                               CASE
                                 WHEN run.status = 'COMPLETED' AND COALESCE(run.failed_count, 0) > 0 THEN 'FAILED'
                                 WHEN run.status = 'COMPLETED' THEN 'PASSED'
                                 WHEN run.status = 'CANCELLED' THEN 'CANCELLED'
                                 ELSE 'INCOMPLETE'
                               END AS public_status,
                               CASE
                                 WHEN run.status <> 'COMPLETED' THEN 'Прогон ещё не завершён'
                                 WHEN COALESCE(run.failed_count, 0) = 0 THEN 'В прогоне нет падений'
                                 WHEN run.actual_start_date IS NULL
                                      OR COALESCE(run.completed_at, run.actual_end_date) IS NULL
                                      THEN 'Не зафиксировано время выполнения'
                                 WHEN LOWER(COALESCE(run.configuration::JSONB->>'commitHash', ''))
                                      !~ '^([0-9a-f]{40}|[0-9a-f]{64})$'
                                      THEN 'Не зафиксирован точный коммит'
                                 WHEN COALESCE(run.total_cases, 0) <> (
                                      SELECT COUNT(*) FROM test_run_results result
                                      WHERE result.test_run_id = run.id)
                                      THEN 'Состав результатов ещё не зафиксирован полностью'
                                 WHEN EXISTS (
                                      SELECT 1 FROM test_run_results result
                                      WHERE result.test_run_id = run.id
                                        AND (result.status = 'NOT_RUN'
                                          OR (result.status = 'FAILED' AND (
                                               NULLIF(BTRIM(COALESCE(result.actual_result, '')), '') IS NULL
                                               OR NULLIF(BTRIM(COALESCE(result.stack_trace, '')), '') IS NULL)))
                                      ) THEN 'Для падений не хватает результата или журнала'
                                 ELSE ''
                               END AS unavailable_reason
                        FROM test_runs run
                        WHERE run.project_id = :projectId
                        ORDER BY COALESCE(run.completed_at, run.actual_end_date, run.created_at) DESC, run.id
                        LIMIT 100
                        """)
                .bind("projectId", exact.projectId())
                .map((row, metadata) -> option(row))
                .all();
    }

    @Override
    public Mono<SourceRun> read(AssistantScope scope, UUID sourceRunId) {
        return readCompleted(scope, sourceRunId).map(completed -> {
            if (!completed.option().canAnalyze()) {
                throw new IllegalStateException(completed.option().unavailableReason().isBlank()
                        ? "J3_RUN_CONTEXT_NOT_ANALYZABLE"
                        : completed.option().unavailableReason());
            }
            return new SourceRun(completed.option(), completed.sourceRunId(),
                    completed.sourceDigest(), completed.authoritativeRun());
        });
    }

    @Override
    public Mono<CompletedRun> readCompleted(AssistantScope scope, UUID sourceRunId) {
        AssistantScope exact = Objects.requireNonNull(scope, "scope");
        UUID exactRunId = Objects.requireNonNull(sourceRunId, "sourceRunId");
        return database.sql("""
                        WITH exact_results AS (
                            SELECT result.*
                            FROM test_run_results result
                            WHERE result.test_run_id = :runId
                            ORDER BY result.test_case_id, result.id
                        ), frozen AS (
                            SELECT run.*,
                                   COALESCE(jsonb_agg(jsonb_build_object(
                                       'id', result.id,
                                       'testCaseId', result.test_case_id,
                                       'status', result.status,
                                       'actualResult', result.actual_result,
                                       'automatedLog', result.automated_log,
                                       'stackTrace', result.stack_trace,
                                       'durationSeconds', result.duration_seconds,
                                       'completedAt', result.completed_at,
                                       'executedAt', result.executed_at
                                   ) ORDER BY result.test_case_id, result.id)
                                   FILTER (WHERE result.id IS NOT NULL), '[]'::JSONB) AS results_json
                            FROM test_runs run
                            LEFT JOIN exact_results result ON TRUE
                            WHERE run.id = :runId AND run.project_id = :projectId
                            GROUP BY run.id
                        )
                        SELECT frozen.*,
                               encode(digest(convert_to(jsonb_build_object(
                                   'run', to_jsonb(frozen) - 'results_json',
                                   'results', frozen.results_json
                               )::TEXT, 'UTF8'), 'sha256'), 'hex') AS source_digest
                        FROM frozen
                        """)
                .bind("runId", exactRunId)
                .bind("projectId", exact.projectId())
                .map((row, metadata) -> completed(exact, row))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException("J3_OFFICIAL_RUN_NOT_FOUND")));
    }

    private OfficialRunOption option(Row row) {
        String reason = Objects.requireNonNullElse(row.get("unavailable_reason", String.class), "");
        Instant startedAt = instant(row, "actual_start_date");
        Instant completedAt = instant(row, "completed_at");
        if (startedAt == null) {
            startedAt = completedAt == null ? Instant.EPOCH : completedAt;
        }
        RunStatus status = RunStatus.valueOf(required(row, "public_status", String.class));
        return new OfficialRunOption(
                runRef(required(row, "id", UUID.class)),
                required(row, "name", String.class), SOURCE_LABEL, status,
                row.get("environment", String.class), row.get("branch", String.class),
                startedAt, completedAt,
                number(row, "total_cases"), number(row, "passed_count"),
                number(row, "failed_count"), reason.isBlank() && status == RunStatus.FAILED,
                reason);
    }

    private CompletedRun completed(AssistantScope scope, Row row) {
        OfficialRunOption option = optionFromFrozen(row);
        if (option.completedAt() == null
                || option.status() != RunStatus.PASSED && option.status() != RunStatus.FAILED
                || !option.unavailableReason().isBlank()) {
            throw new IllegalStateException(option.unavailableReason().isBlank()
                    ? "J3_COMPLETED_RUN_NOT_SELECTABLE" : option.unavailableReason());
        }
        UUID runId = required(row, "id", UUID.class);
        String digest = hash(required(row, "source_digest", String.class));
        JsonNode configuration = json(row.get("configuration", Object.class));
        String commitHash = configuration.path("commitHash").asText("").toLowerCase(Locale.ROOT);
        String sourceHash = configuration.path("sourceHash").asText("").toLowerCase(Locale.ROOT);
        if (!sourceHash.matches("[0-9a-f]{64}")) {
            sourceHash = sha256(String.join("|",
                    scope.projectId().toString(), optional(row, "branch"),
                    optional(row, "build_number"), optional(row, "version")));
        }
        String configurationHash = sha256(String.join("|",
                configuration.toString(), optional(row, "environment"),
                optional(row, "browser"), optional(row, "os"), optional(row, "version")));
        JsonNode results = json(row.get("results_json", Object.class));
        List<TestObservation> observations = new ArrayList<>();
        List<String> testIds = new ArrayList<>();
        Instant finishedAt = requiredCompletion(row);
        for (JsonNode result : results) {
            String testId = result.path("testCaseId").asText();
            testIds.add(testId);
            observations.add(observation(scope, runId, result, finishedAt));
        }
        testIds = testIds.stream().distinct().sorted().toList();
        DataScope dataScope = new DataScope(
                scope.tenantId(), scope.projectId().toString(), scope.workspaceId());
        RunBinding unhashed = new RunBinding(
                dataScope.scopeHash(), RunPurpose.ORIGINAL, commitHash,
                DefectJourneyHashing.selectedTestSetHash(testIds), configurationHash,
                sourceHash, NO_HASH);
        RunBinding binding = new RunBinding(
                unhashed.scopeHash(), unhashed.purpose(), unhashed.commitHash(),
                unhashed.selectedTestSetHash(), unhashed.configurationHash(),
                unhashed.sourceHash(), DefectJourneyHashing.runBindingHash(unhashed));
        Instant fetchedAt = timeSource.now().isBefore(finishedAt) ? finishedAt : timeSource.now();
        EvidenceRef runEvidence = new EvidenceRef(
                stableId("run-evidence", runId.toString()), dataScope.scopeHash(),
                EvidenceKind.RUN_RESULT, digest, EvidenceIntegrity.VERIFIED,
                "platform-tms", runId.toString(), finishedAt);
        RunLocator locator = new RunLocator(
                PROVIDER, scope.projectId().toString(), "test-runs", runId.toString(), 1);
        RunOutcome outcome = option.status() == RunStatus.PASSED
                ? RunOutcome.PASSED : RunOutcome.FAILED;
        AuthoritativeRun authoritative = new AuthoritativeRun(
                locator, binding, testIds, observations, outcome,
                outcome == RunOutcome.PASSED ? 0 : 1, digest,
                List.of(runEvidence), requiredInstant(row, "actual_start_date"),
                finishedAt, fetchedAt);
        return new CompletedRun(option, runId, digest, authoritative);
    }

    private OfficialRunOption optionFromFrozen(Row row) {
        String reason = "";
        int total = number(row, "total_cases");
        int failed = number(row, "failed_count");
        int passed = number(row, "passed_count");
        Instant start = instant(row, "actual_start_date");
        Instant end = completion(row);
        JsonNode configuration = json(row.get("configuration", Object.class));
        JsonNode results = json(row.get("results_json", Object.class));
        if (!"COMPLETED".equals(required(row, "status", String.class))) {
            reason = "Прогон ещё не завершён";
        } else if (start == null || end == null) {
            reason = "Не зафиксировано время выполнения";
        } else if (!configuration.path("commitHash").asText("")
                .toLowerCase(Locale.ROOT).matches("([0-9a-f]{40}|[0-9a-f]{64})")) {
            reason = "Не зафиксирован точный коммит";
        } else if (total != results.size()) {
            reason = "Состав результатов ещё не зафиксирован полностью";
        } else {
            for (JsonNode result : results) {
                String status = result.path("status").asText();
                if ("NOT_RUN".equals(status) || ("FAILED".equals(status)
                        && (result.path("actualResult").asText("").isBlank()
                        || result.path("stackTrace").asText("").isBlank()))) {
                    reason = "Для падений не хватает результата или журнала";
                    break;
                }
            }
        }
        if (start == null) start = end == null ? Instant.EPOCH : end;
        return new OfficialRunOption(
                runRef(required(row, "id", UUID.class)), required(row, "name", String.class),
                SOURCE_LABEL, failed > 0 ? RunStatus.FAILED : RunStatus.PASSED,
                row.get("environment", String.class), row.get("branch", String.class),
                start, end, total, passed, failed,
                reason.isBlank() && failed > 0, reason);
    }

    private TestObservation observation(
            AssistantScope scope,
            UUID runId,
            JsonNode result,
            Instant fallbackAt
    ) {
        UUID resultId = UUID.fromString(result.path("id").asText());
        String testId = result.path("testCaseId").asText();
        String state = result.path("status").asText();
        TestOutcome outcome = switch (state) {
            case "PASSED" -> TestOutcome.PASSED;
            case "FAILED" -> TestOutcome.FAILED;
            case "BLOCKED", "SKIPPED" -> TestOutcome.SKIPPED;
            default -> throw new IllegalStateException("J3_RUN_RESULT_STATUS_UNSUPPORTED:" + state);
        };
        Instant observedAt = instant(result.path("completedAt").asText(null));
        if (observedAt == null) observedAt = instant(result.path("executedAt").asText(null));
        if (observedAt == null) observedAt = fallbackAt;
        String actual = result.path("actualResult").asText("");
        String stack = result.path("stackTrace").asText("");
        String errorClass = "";
        String messageHash = "";
        String stackHash = "";
        List<EvidenceRef> evidence = List.of();
        if (outcome == TestOutcome.FAILED) {
            errorClass = errorClass(stack);
            messageHash = sha256(actual);
            stackHash = sha256(stack);
            DataScope dataScope = new DataScope(
                    scope.tenantId(), scope.projectId().toString(), scope.workspaceId());
            evidence = List.of(new EvidenceRef(
                    stableId("failure-evidence", resultId.toString()), dataScope.scopeHash(),
                    EvidenceKind.FAILURE_LOG, sha256(actual + "\n" + stack),
                    EvidenceIntegrity.VERIFIED, "platform-tms", resultId.toString(), observedAt));
        }
        long duration = Math.max(0L, result.path("durationSeconds").asLong(0L)) * 1_000L;
        return new TestObservation(
                stableId("observation", runId + ":" + resultId), testId, 1, outcome,
                errorClass, messageHash, stackHash, Math.min(duration, 86_400_000L),
                evidence, observedAt);
    }

    private String errorClass(String stack) {
        String first = stack.lines().findFirst().orElse("TestFailure");
        int separator = first.indexOf(':');
        String value = (separator < 0 ? first : first.substring(0, separator))
                .strip().replace('$', '.').replaceAll("[^A-Za-z0-9._/-]", "-");
        return value.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,255}") ? value : "TestFailure";
    }

    private JsonNode json(Object value) {
        if (value == null) return mapper.createObjectNode();
        try {
            return mapper.readTree(value.toString());
        } catch (Exception error) {
            throw new IllegalStateException("J3_OFFICIAL_RUN_JSON_INVALID", error);
        }
    }

    private static UUID stableId(String namespace, String value) {
        return UUID.nameUUIDFromBytes((namespace + ":" + value).getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static String hash(String value) {
        String result = Objects.requireNonNull(value, "hash").toLowerCase(Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) throw new IllegalStateException("J3 hash is invalid");
        return result;
    }

    private static int number(Row row, String field) {
        Number value = required(row, field, Number.class);
        return value.intValue();
    }

    private static Instant requiredInstant(Row row, String field) {
        Instant value = instant(row, field);
        if (value == null) throw new IllegalStateException("J3 database time is missing: " + field);
        return value;
    }

    private static Instant requiredCompletion(Row row) {
        Instant value = completion(row);
        if (value == null) throw new IllegalStateException("J3 completion time is missing");
        return value;
    }

    private static Instant completion(Row row) {
        Instant value = instant(row, "completed_at");
        return value == null ? instant(row, "actual_end_date") : value;
    }

    private static Instant instant(Row row, String field) {
        Object value = row.get(field);
        if (value instanceof Instant instant) return instant;
        if (value instanceof OffsetDateTime offset) return offset.toInstant();
        return value == null ? null : Instant.parse(value.toString());
    }

    private static Instant instant(String value) {
        return value == null || value.isBlank() ? null : Instant.parse(value);
    }

    private static String optional(Row row, String field) {
        Object value = row.get(field);
        return value == null ? "" : value.toString();
    }

    private static <T> T required(Row row, String field, Class<T> type) {
        T value = row.get(field, type);
        if (value == null) throw new IllegalStateException("J3 database value is missing: " + field);
        return value;
    }
}
