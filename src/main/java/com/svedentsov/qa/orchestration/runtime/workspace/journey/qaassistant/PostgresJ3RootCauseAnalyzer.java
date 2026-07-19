package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.RootCauseAnalyzerPort;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.NO_HASH;

/** Conservative evidence-based root-cause classifier over the frozen official failure logs. */
@Component
public final class PostgresJ3RootCauseAnalyzer implements RootCauseAnalyzerPort {

    private final DatabaseClient database;
    private final OrchestrationTimeSource timeSource;

    public PostgresJ3RootCauseAnalyzer(
            DatabaseClient database,
            OrchestrationTimeSource timeSource
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Override
    public Mono<Optional<RootCauseAssessment>> assess(
            DataScope scope,
            VerifiedRunReceipt originalRun,
            List<FailureCluster> clusters
    ) {
        DataScope exactScope = Objects.requireNonNull(scope, "scope");
        VerifiedRunReceipt original = Objects.requireNonNull(originalRun, "originalRun");
        List<FailureCluster> exactClusters = List.copyOf(Objects.requireNonNull(clusters, "clusters"));
        if (!J3RunContextContracts.PROVIDER.equals(original.locator().provider())) {
            return Mono.just(Optional.of(notEvaluated(
                    exactScope, original, exactClusters, "ROOT_CAUSE_SOURCE_UNSUPPORTED", List.of())));
        }
        UUID captureId;
        try {
            captureId = UUID.fromString(original.locator().externalRunId());
        } catch (IllegalArgumentException error) {
            return Mono.error(new SecurityException("J3_ROOT_CAUSE_CAPTURE_ID_INVALID", error));
        }
        Set<String> failedTests = exactClusters.stream()
                .flatMap(cluster -> cluster.testIds().stream())
                .collect(java.util.stream.Collectors.toSet());
        return database.sql("""
                        SELECT result.id, result.test_case_id, result.actual_result,
                               result.stack_trace, capture.source_digest
                        FROM agent_j3_run_context_captures capture
                        JOIN test_run_results result
                          ON result.test_run_id = capture.source_run_id
                        WHERE capture.capture_id = :captureId
                          AND result.status = 'FAILED'
                        """)
                .bind("captureId", captureId)
                .map((row, metadata) -> failure(row))
                .all()
                .filter(failure -> failedTests.contains(failure.testId()))
                .collectList()
                .map(failures -> Optional.of(assessment(
                        exactScope, original, exactClusters, failures)));
    }

    private RootCauseAssessment assessment(
            DataScope scope,
            VerifiedRunReceipt original,
            List<FailureCluster> clusters,
            List<FailureText> failures
    ) {
        List<FailureText> verified = failures.stream()
                .filter(value -> matchesReceipt(original, value))
                .sorted(Comparator.comparing(FailureText::testId)
                        .thenComparing(value -> value.id().toString()))
                .toList();
        if (verified.isEmpty()) {
            return notEvaluated(scope, original, clusters,
                    "ROOT_CAUSE_LOG_EVIDENCE_MISSING", List.of());
        }
        CauseDecision classification = classify(clusters, verified);
        Instant assessedAt = timeSource.now().isBefore(original.verifiedAt())
                ? original.verifiedAt() : timeSource.now();
        String material = verified.stream()
                .map(value -> value.id() + ":" + value.messageHash() + ":" + value.stackHash())
                .reduce("j3-root-cause-evidence-v1|" + classification.kind()
                                + "|" + classification.reason() + "|"
                                + verified.getFirst().sourceDigest(),
                        (left, right) -> left + "|" + right);
        String contentHash = J3JourneyEvidenceHashing.sha256(material);
        EvidenceRef evidence = new EvidenceRef(
                stableId("root-cause-evidence", original.receiptHash(), contentHash),
                scope.scopeHash(), EvidenceKind.ROOT_CAUSE, contentHash,
                EvidenceIntegrity.VERIFIED, "platform-tms-root-cause",
                original.locator().externalRunId(), assessedAt);
        RootCauseAssessment unhashed = new RootCauseAssessment(
                scope.scopeHash(), original.receiptHash(),
                clusters.stream().map(FailureCluster::clusterHash).sorted().toList(),
                classification.established() ? CauseStatus.ESTABLISHED : CauseStatus.NOT_EVALUATED,
                classification.reason(), classification.kind(), classification.confidence(),
                verified.stream().map(FailureText::stackHash).distinct().sorted().toList(),
                List.of(evidence), assessedAt, NO_HASH);
        return new RootCauseAssessment(
                unhashed.scopeHash(), unhashed.originalRunReceiptHash(),
                unhashed.clusterHashes(), unhashed.status(), unhashed.reasonCode(),
                unhashed.cause(), unhashed.confidenceBasisPoints(),
                unhashed.suspectedArtifactHashes(), unhashed.evidence(),
                unhashed.assessedAt(), DefectJourneyHashing.rootCauseHash(unhashed));
    }

    private RootCauseAssessment notEvaluated(
            DataScope scope,
            VerifiedRunReceipt original,
            List<FailureCluster> clusters,
            String reason,
            List<String> suspectedHashes
    ) {
        Instant assessedAt = timeSource.now().isBefore(original.verifiedAt())
                ? original.verifiedAt() : timeSource.now();
        String contentHash = J3JourneyEvidenceHashing.sha256(String.join("|",
                "j3-root-cause-not-evaluated-v1", scope.scopeHash(),
                original.receiptHash(), reason));
        EvidenceRef evidence = new EvidenceRef(
                stableId("root-cause-evidence", original.receiptHash(), contentHash),
                scope.scopeHash(), EvidenceKind.ROOT_CAUSE, contentHash,
                EvidenceIntegrity.VERIFIED, "platform-tms-root-cause",
                original.locator().externalRunId(), assessedAt);
        RootCauseAssessment unhashed = new RootCauseAssessment(
                scope.scopeHash(), original.receiptHash(),
                clusters.stream().map(FailureCluster::clusterHash).sorted().toList(),
                CauseStatus.NOT_EVALUATED, reason, CauseKind.UNKNOWN, 0,
                suspectedHashes, List.of(evidence), assessedAt, NO_HASH);
        return new RootCauseAssessment(
                unhashed.scopeHash(), unhashed.originalRunReceiptHash(),
                unhashed.clusterHashes(), unhashed.status(), unhashed.reasonCode(),
                unhashed.cause(), unhashed.confidenceBasisPoints(),
                unhashed.suspectedArtifactHashes(), unhashed.evidence(),
                unhashed.assessedAt(), DefectJourneyHashing.rootCauseHash(unhashed));
    }

    private boolean matchesReceipt(VerifiedRunReceipt original, FailureText failure) {
        return original.observations().stream().anyMatch(observation ->
                observation.testId().equals(failure.testId())
                        && observation.outcome() == TestOutcome.FAILED
                        && observation.failureMessageHash().equals(failure.messageHash())
                        && observation.stackTraceHash().equals(failure.stackHash()));
    }

    private CauseDecision classify(List<FailureCluster> clusters, List<FailureText> failures) {
        if (!clusters.isEmpty() && clusters.stream().allMatch(
                cluster -> cluster.kind() == ClusterKind.FLAKY)) {
            return new CauseDecision(true, CauseKind.INTERMITTENT_BEHAVIOR,
                    "FLAKY_HISTORY_CONFIRMED", 8_500);
        }
        if (failures.isEmpty()) return CauseDecision.unknown("ROOT_CAUSE_TEXT_NOT_VERIFIED");
        List<CauseKind> kinds = failures.stream().map(this::classify).toList();
        CauseKind first = kinds.getFirst();
        if (first == CauseKind.UNKNOWN || kinds.stream().anyMatch(kind -> kind != first)) {
            return CauseDecision.unknown("ROOT_CAUSE_SIGNALS_AMBIGUOUS");
        }
        return new CauseDecision(true, first, "ROOT_CAUSE_SIGNAL_CONFIRMED", 7_500);
    }

    private CauseKind classify(FailureText failure) {
        String text = (failure.actualResult() + "\n" + failure.stackTrace())
                .toLowerCase(Locale.ROOT);
        if (containsAny(text, "test data", "fixture", "unique constraint", "foreign key",
                "constraint violation", "invalid test input")) return CauseKind.TEST_DATA;
        if (containsAny(text, "connection refused", "connection reset", "host unreachable",
                "browser disconnected", "environment unavailable")) return CauseKind.ENVIRONMENT;
        if (containsAny(text, "upstream", "third-party", "third party", "external service",
                "http 502", "http 503", "http 504")) return CauseKind.EXTERNAL_DEPENDENCY;
        if (containsAny(text, "src/test/", "src\\test\\", ".tests.", "test fixture failed",
                "mockito", "wiremock")) return CauseKind.TEST_CODE;
        return CauseKind.UNKNOWN;
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) if (value.contains(needle)) return true;
        return false;
    }

    private FailureText failure(Row row) {
        String actual = required(row, "actual_result", String.class);
        String stack = required(row, "stack_trace", String.class);
        return new FailureText(
                required(row, "id", UUID.class),
                required(row, "test_case_id", UUID.class).toString(), actual, stack,
                J3JourneyEvidenceHashing.sha256(actual),
                J3JourneyEvidenceHashing.sha256(stack),
                required(row, "source_digest", String.class));
    }

    private static UUID stableId(String namespace, Object... values) {
        StringBuilder text = new StringBuilder(namespace);
        for (Object value : values) text.append(':').append(value);
        return UUID.nameUUIDFromBytes(text.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static <T> T required(Row row, String field, Class<T> type) {
        T value = row.get(field, type);
        if (value == null) throw new IllegalStateException("J3 root cause value missing: " + field);
        return value;
    }

    private record FailureText(
            UUID id, String testId, String actualResult, String stackTrace,
            String messageHash, String stackHash, String sourceDigest
    ) { }

    private record CauseDecision(
            boolean established, CauseKind kind, String reason, int confidence
    ) {
        static CauseDecision unknown(String reason) {
            return new CauseDecision(false, CauseKind.UNKNOWN, reason, 0);
        }
    }
}
