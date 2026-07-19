package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.FlakinessHistoryPort;
import io.r2dbc.spi.Row;
import org.springframework.stereotype.Component;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.NO_HASH;

/** Builds flakiness profiles only from earlier completed runs in the same project. */
@Component
public final class PostgresJ3FlakinessHistoryAdapter implements FlakinessHistoryPort {

    private final DatabaseClient database;

    public PostgresJ3FlakinessHistoryAdapter(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<List<FlakinessProfile>> load(DataScope scope, VerifiedRunReceipt originalRun) {
        DataScope exactScope = Objects.requireNonNull(scope, "scope");
        VerifiedRunReceipt original = Objects.requireNonNull(originalRun, "originalRun");
        UUID projectId;
        try {
            projectId = UUID.fromString(exactScope.projectId());
        } catch (IllegalArgumentException error) {
            return Mono.error(new SecurityException("J3_HISTORY_PROJECT_ID_INVALID", error));
        }
        Set<String> wanted = Set.copyOf(original.executedTestIds());
        return database.sql("""
                        SELECT result.test_case_id, result.test_run_id, result.status,
                               COALESCE(result.completed_at, result.executed_at,
                                        run.completed_at, run.actual_end_date) AS observed_at
                        FROM test_run_results result
                        JOIN test_runs run ON run.id = result.test_run_id
                        WHERE run.project_id = :projectId
                          AND run.status = 'COMPLETED'
                          AND COALESCE(run.completed_at, run.actual_end_date) < :before
                          AND result.status IN ('PASSED', 'FAILED', 'BLOCKED', 'SKIPPED')
                        ORDER BY result.test_case_id,
                                 COALESCE(result.completed_at, result.executed_at,
                                          run.completed_at, run.actual_end_date),
                                 result.test_run_id
                        LIMIT 20000
                        """)
                .bind("projectId", projectId)
                .bind("before", original.startedAt())
                .map((row, metadata) -> observation(row))
                .all()
                .filter(item -> wanted.contains(item.testId()))
                .collectList()
                .map(history -> profiles(exactScope, original, history));
    }

    private List<FlakinessProfile> profiles(
            DataScope scope,
            VerifiedRunReceipt original,
            List<HistoryObservation> history
    ) {
        Map<String, List<HistoryObservation>> byTest = new LinkedHashMap<>();
        history.forEach(item -> byTest.computeIfAbsent(item.testId(), ignored -> new ArrayList<>())
                .add(item));
        List<FlakinessProfile> result = new ArrayList<>();
        for (String testId : original.executedTestIds().stream().sorted().toList()) {
            List<HistoryObservation> values = byTest.getOrDefault(testId, List.of()).stream()
                    .sorted(Comparator.comparing(HistoryObservation::observedAt)
                            .thenComparing(item -> item.runId().toString()))
                    .toList();
            Map<UUID, HistoryObservation> perRun = new LinkedHashMap<>();
            values.forEach(item -> perRun.put(item.runId(), item));
            List<HistoryObservation> runs = List.copyOf(perRun.values());
            if (runs.isEmpty()) continue;
            int failed = (int) runs.stream().filter(HistoryObservation::failed).count();
            int transitions = 0;
            for (int index = 1; index < runs.size(); index++) {
                if (runs.get(index - 1).failed() != runs.get(index).failed()) transitions++;
            }
            String material = runs.stream()
                    .map(item -> item.runId() + ":" + item.status() + ":" + item.observedAt())
                    .reduce("j3-test-history-v1|" + scope.scopeHash() + "|" + testId,
                            (left, right) -> left + "|" + right);
            String contentHash = J3JourneyEvidenceHashing.sha256(material);
            Instant observedAt = runs.getLast().observedAt();
            EvidenceRef evidence = new EvidenceRef(
                    stableId("history-evidence", scope.scopeHash(), testId, contentHash),
                    scope.scopeHash(), EvidenceKind.TEST_HISTORY, contentHash,
                    EvidenceIntegrity.VERIFIED, "platform-tms-history", testId,
                    observedAt.isAfter(original.verifiedAt()) ? original.verifiedAt() : observedAt);
            FlakinessProfile unhashed = new FlakinessProfile(
                    scope.scopeHash(), testId, runs.size(), failed, transitions,
                    List.of(evidence), NO_HASH);
            result.add(new FlakinessProfile(
                    unhashed.scopeHash(), unhashed.testId(), unhashed.observedRuns(),
                    unhashed.failedRuns(), unhashed.outcomeTransitions(), unhashed.evidence(),
                    DefectJourneyHashing.flakinessProfileHash(unhashed)));
        }
        return List.copyOf(result);
    }

    private HistoryObservation observation(Row row) {
        String status = required(row, "status", String.class);
        return new HistoryObservation(
                required(row, "test_case_id", UUID.class).toString(),
                required(row, "test_run_id", UUID.class), status,
                instant(row, "observed_at"), "FAILED".equals(status));
    }

    private static UUID stableId(String namespace, Object... values) {
        StringBuilder text = new StringBuilder(namespace);
        for (Object value : values) text.append(':').append(value);
        return UUID.nameUUIDFromBytes(text.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static Instant instant(Row row, String field) {
        Object value = row.get(field);
        if (value instanceof Instant instant) return instant;
        if (value instanceof OffsetDateTime offset) return offset.toInstant();
        if (value == null) throw new IllegalStateException("J3 history time missing");
        return Instant.parse(value.toString());
    }

    private static <T> T required(Row row, String field, Class<T> type) {
        T value = row.get(field, type);
        if (value == null) throw new IllegalStateException("J3 history value missing: " + field);
        return value;
    }

    private record HistoryObservation(
            String testId, UUID runId, String status, Instant observedAt, boolean failed
    ) { }
}
