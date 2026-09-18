package com.svedentsov.qa.audit.release;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Native replacement for the former PowerShell operator-evidence self-test.
 *
 * <p>The gate deliberately keeps its fixtures in memory.  It verifies the
 * fail-closed, aggregate-only boundaries that the old orchestration script
 * exercised without creating evidence files, invoking a shell, or persisting
 * any test payload.</p>
 */
class AuditOperatorEvidenceContractTest {

    private static final String SHA = "a".repeat(64);
    private static final String OTHER_SHA = "b".repeat(64);
    private static final Instant FROM = Instant.parse("2026-07-17T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-07-17T01:00:00Z");
    private static final Instant GENERATED_AT = Instant.parse("2026-07-17T01:01:00Z");

    @Test
    void runtimeConcurrencyEvidenceIsCompleteAndBounded() {
        RuntimeConcurrency valid = validConcurrency();

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("status must be COMPLETE", () -> Contracts.validate(
                new RuntimeConcurrency("PENDING", valid.environment(), valid.source(),
                        valid.from(), valid.to(), valid.generatedAt(), valid.querySha256(),
                        valid.sampleCount(), valid.sampleIntervalSeconds(), valid.coveredInstances(),
                        valid.peakConcurrentAppends(), valid.coverageComplete(), valid.containsIdentifiers())));
    }

    @Test
    void volumeBaselineBindsRuntimeConcurrencyWithoutIdentifiers() {
        VolumeBaseline valid = validBaseline(validConcurrency());

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("runtime concurrency evidence is required", () -> Contracts.validate(
                new VolumeBaseline(valid.datasetKind(), valid.status(), valid.synthetic(),
                        valid.productionMeasurement(), valid.from(), valid.to(), valid.windowSeconds(),
                        valid.totalEvents(), valid.concurrencySha256(), null, valid.containsIdentifiers())));
    }

    @Test
    void investigationEvidenceRequiresZeroStructuralViolations() {
        Investigation valid = new Investigation("STAGE", "COMPLETE", FROM, TO,
                12, 20, 8, 0, 0, 0, 0, 0, 0, 0, 0, 0, false);

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("missingActor must be zero", () -> Contracts.validate(
                new Investigation(valid.environment(), valid.status(), valid.from(), valid.to(),
                        valid.iamEvents(), valid.agentEvents(), valid.systemEvents(), 1,
                        valid.iamMissingTarget(), valid.iamMissingCorrelation(), valid.agentNonAgentExecutor(),
                        valid.agentMissingTarget(), valid.agentMissingCorrelation(), valid.agentMissingRun(),
                        valid.systemUnexpectedActor(), valid.systemMissingCorrelation(), false)));
    }

    @Test
    void targetUiJourneyEvidenceCoversBothOperatorsAllDomainsAndActions() {
        TargetUi valid = validTargetUi();

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("targetBaseUrl must be exactly http://localhost:8080", () -> Contracts.validate(
                new TargetUi("https://localhost:8080", valid.roles(), valid.domains(), valid.actions(),
                        valid.blockingFindings(), valid.privacyFindings(), valid.operatorAuthenticityVerified(),
                        valid.containsIdentifiers())));
        rejects("actions must contain exactly", () -> Contracts.validate(
                new TargetUi(valid.targetBaseUrl(), valid.roles(), valid.domains(),
                        Set.of("LIST", "DETAIL", "RELATED"), valid.blockingFindings(),
                        valid.privacyFindings(), valid.operatorAuthenticityVerified(), valid.containsIdentifiers())));
    }

    @Test
    void accessibilityEvidenceCoversEveryRequiredStateAndMode() {
        Accessibility valid = validAccessibility();

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("checks must contain exactly", () -> Contracts.validate(
                new Accessibility(valid.states(), valid.modes(), valid.keyboardChecks(),
                        Set.of("LANDMARKS", "NAMES_ROLES_VALUES", "READING_ORDER"),
                        valid.reviewerAuthenticityVerified(), valid.containsIdentifiers())));
    }

    @Test
    void shadowRuntimeEvidenceRequiresPassAndCompleteCoverage() {
        ShadowRuntime valid = new ShadowRuntime("STAGE", "COMPLETE", "PASS", SHA,
                240, 15, 2, 2, true, 0, 0, 0, 0, 0, 0, 0, 0, false);

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("rejectedEventsIncrease must be zero", () -> Contracts.validate(
                new ShadowRuntime(valid.environment(), valid.status(), valid.verdict(), valid.querySetSha256(),
                        valid.sampleCount(), valid.sampleIntervalSeconds(), valid.expectedInstances(),
                        valid.coveredInstances(), valid.coverageComplete(), 0, 1, valid.outboxPollFailuresIncrease(),
                        valid.queryFailuresIncrease(), valid.maxRuntimeMissing(), valid.maxRuntimeDuplicates(),
                        valid.maxRuntimeEventTypeMismatches(), valid.maxRuntimeIntegrityMismatches(),
                        valid.containsIdentifiers())));
    }

    @Test
    void shadowQueryPlansRequireApprovalAndIndexedQueries() {
        QueryPlans valid = validQueryPlans();

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("reviewStatus must be APPROVED", () -> Contracts.validate(
                new QueryPlans("PENDING", valid.querySetSha256(), valid.queryNames(),
                        valid.sequentialScans(), valid.planHashesMatch(), valid.containsIdentifiers())));
        rejects("sequential scan detected", () -> Contracts.validate(
                new QueryPlans(valid.reviewStatus(), valid.querySetSha256(), valid.queryNames(),
                        Map.of("LIST", true, "DETAIL", false, "RELATED", false, "FACETS", false),
                        valid.planHashesMatch(), valid.containsIdentifiers())));
    }

    @Test
    void shadowReadinessBindsBaselineRuntimeAndPlans() {
        ShadowReadiness valid = new ShadowReadiness("STAGE", "COMPLETE", "PASS", SHA, OTHER_SHA,
                3, 3, 0, 0, 0, 0, 1.0, 1.5, 2.0, false);

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("coverage must be complete", () -> Contracts.validate(
                new ShadowReadiness(valid.environment(), valid.status(), valid.verdict(), valid.runtimeQuerySetSha256(),
                        valid.planQuerySetSha256(), valid.expectedEvents(), 2, 1, valid.duplicateEvents(),
                        valid.eventTypeMismatches(), valid.integrityMismatches(), 2.0, valid.p95LagSeconds(),
                        valid.maxLagSeconds(), valid.containsIdentifiers())));
    }

    @Test
    void darkLaunchEvidenceRequiresSafeDisabledSurface() {
        DarkLaunch valid = validDarkLaunch();

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        Map<String, Boolean> unsafe = withFlag(valid.flags(), "uiEnabled", true);
        rejects("uiEnabled must be false", () -> Contracts.validate(
                new DarkLaunch(valid.stateValid(), unsafe, valid.sourceBindingsValid(), valid.containsIdentifiers())));
        rejects("source bindings must be valid", () -> Contracts.validate(
                new DarkLaunch(valid.stateValid(), valid.flags(), false, valid.containsIdentifiers())));
    }

    @Test
    void backfillExecutionRequiresExplicitSnapshotAndConsistentCounts() {
        BackfillExecution valid = new BackfillExecution(false, true, true, true, false,
                2, 2, 0, 2, 2, 2, false, false);

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("explicit snapshot is required", () -> Contracts.validate(
                new BackfillExecution(valid.dryRun(), false, valid.exhausted(), valid.healthy(),
                        valid.resumeRequired(), valid.expectedEvents(), valid.actualEvents(), valid.missingEvents(),
                        valid.eligibleEvents(), valid.writtenEvents(), valid.skippedExistingEvents(),
                        valid.containsRawIdentifier(), valid.containsIdentifiers())));
        rejects("raw identifier", () -> Contracts.validate(
                new BackfillExecution(valid.dryRun(), valid.explicitSnapshotBound(), valid.exhausted(), valid.healthy(),
                        valid.resumeRequired(), valid.expectedEvents(), valid.actualEvents(), valid.missingEvents(),
                        valid.eligibleEvents(), valid.writtenEvents(), valid.skippedExistingEvents(), true,
                        valid.containsIdentifiers())));
    }

    @Test
    void backfillReconciliationRequiresExactArithmeticAndCoverage() {
        BackfillReconciliation valid = new BackfillReconciliation(true, true, 2, 2, 0,
                2, 2, 2, 0, 0, 0);

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("expected/actual/missing arithmetic is inconsistent", () -> Contracts.validate(
                new BackfillReconciliation(valid.complete(), valid.healthy(), 2, 1, 0,
                        valid.backfilledEvents(), valid.canonicalEvents(), valid.canonicalSourceRows(),
                        valid.sourceRowsWithoutCanonical(), valid.duplicateSourceIdentities(), valid.integrityMismatches())));
    }

    @Test
    void rollbackSnapshotsRequireExactBeforeAndAfterMarkers() {
        RollbackSnapshot before = new RollbackSnapshot("BEFORE", "QUARANTINED", 0, 0, 0,
                0, false, false, 0, 0, 99, 100, 1, 0, 0);
        RollbackSnapshot after = new RollbackSnapshot("AFTER", "PUBLISHED", 1, 1, 1,
                0, true, true, 1, 1, 100, 100, 0, 0, 0);

        assertThatCode(() -> Contracts.validate(before, after)).doesNotThrowAnyException();
        rejects("timestamp/operator markers are inconsistent", () -> Contracts.validate(
                before, new RollbackSnapshot("AFTER", "PUBLISHED", 1, 1, 1, 0, true,
                        false, 1, 1, 100, 100, 0, 0, 0)));
        rejects("do not prove an exact healthy replay", () -> Contracts.validate(
                before, new RollbackSnapshot("AFTER", "PUBLISHED", 1, 1, 1, 0, true,
                        true, 2, 1, 100, 100, 0, 0, 0)));
    }

    @Test
    void rollbackRuntimeStateDisablesAllMutatingSurfaces() {
        RollbackState valid = validRollbackState();

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        Map<String, Boolean> unsafe = withFlag(valid.flags(), "outboxProjectorEnabled", true);
        rejects("outboxProjectorEnabled must be false", () -> Contracts.validate(
                new RollbackState(valid.rolloutPhase(), unsafe)));
    }

    @Test
    void rollbackCompositeBindsSnapshotsAndKeepsRestrictedDataOut() {
        RollbackSnapshot before = new RollbackSnapshot("BEFORE", "QUARANTINED", 0, 0, 0,
                0, false, false, 0, 0, 99, 100, 1, 0, 0);
        RollbackSnapshot after = new RollbackSnapshot("AFTER", "PUBLISHED", 1, 1, 1,
                0, true, true, 1, 1, 100, 100, 0, 0, 0);
        RollbackEvidence valid = new RollbackEvidence(before, after, true, true, false);

        assertThatCode(() -> Contracts.validate(valid)).doesNotThrowAnyException();
        rejects("restricted snapshots must not be included", () -> Contracts.validate(
                new RollbackEvidence(before, after, true, true, true)));
        rejects("source bindings must be valid", () -> Contracts.validate(
                new RollbackEvidence(before, after, true, false, false)));
    }

    private static RuntimeConcurrency validConcurrency() {
        return new RuntimeConcurrency("COMPLETE", "STAGE", "PROMETHEUS", FROM, TO,
                GENERATED_AT, SHA, 240, 15, 2, 7, true, false);
    }

    private static VolumeBaseline validBaseline(RuntimeConcurrency concurrency) {
        return new VolumeBaseline("STAGE", "COMPLETE", false, false, FROM, TO,
                3600, 100, SHA, concurrency, false);
    }

    private static TargetUi validTargetUi() {
        return new TargetUi("http://localhost:8080", Set.of("PRODUCT", "SECURITY"),
                Set.of("IAM", "AGENT", "SYSTEM"), Set.of("LIST", "DETAIL", "RELATED", "DEEP_LINK"),
                0, 0, true, false);
    }

    private static Accessibility validAccessibility() {
        return new Accessibility(
                Set.of("NORMAL_LIST", "DETAIL_DRAWER", "ROLLOUT_DISABLED", "ACCESS_DENIED",
                        "DEGRADED_SOURCE", "EXPORT_CONFIRMATION"),
                Set.of("KEYBOARD", "SCREEN_READER"),
                Set.of("FOCUS_ORDER", "VISIBLE_FOCUS", "NO_KEYBOARD_TRAP", "OPERABLE_CONTROLS"),
                Set.of("LANDMARKS", "NAMES_ROLES_VALUES", "READING_ORDER", "STATE_COMMUNICATION"),
                true, false);
    }

    private static QueryPlans validQueryPlans() {
        return new QueryPlans("APPROVED", OTHER_SHA,
                Set.of("LIST", "DETAIL", "RELATED", "FACETS"),
                Map.of("LIST", false, "DETAIL", false, "RELATED", false, "FACETS", false),
                true, false);
    }

    private static DarkLaunch validDarkLaunch() {
        return new DarkLaunch(true, Map.ofEntries(
                Map.entry("schemaReady", true),
                Map.entry("canonicalWriterEnabled", true),
                Map.entry("legacyReadsEnabled", true),
                Map.entry("uiEnabled", false),
                Map.entry("exportEnabled", false),
                Map.entry("outboxProjectorEnabled", true),
                Map.entry("agentRuntimeProjectorEnabled", true),
                Map.entry("agentOpsLegacyProjectorEnabled", true),
                Map.entry("legacyAgentHistoryProjectorEnabled", true),
                Map.entry("scheduleProjectorEnabled", true),
                Map.entry("retentionCommandEnabled", false),
                Map.entry("replayCommandEnabled", false),
                Map.entry("repairCommandEnabled", false),
                Map.entry("backfillCommandEnabled", false),
                Map.entry("reconciliationCommandEnabled", false)), true, false);
    }

    private static RollbackState validRollbackState() {
        return new RollbackState("ROLLBACK", Map.of(
                "uiEnabled", false,
                "exportEnabled", false,
                "outboxProjectorEnabled", false,
                "agentRuntimeProjectorEnabled", false,
                "agentOpsLegacyProjectorEnabled", false,
                "legacyAgentHistoryProjectorEnabled", false,
                "scheduleProjectorEnabled", false));
    }

    private static Map<String, Boolean> withFlag(Map<String, Boolean> flags, String name, boolean value) {
        java.util.HashMap<String, Boolean> copy = new java.util.HashMap<>(flags);
        copy.put(name, value);
        return Map.copyOf(copy);
    }

    private static void rejects(String message, Executable executable) {
        assertThatThrownBy(() -> executable.execute())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(message);
    }

    private record RuntimeConcurrency(
            String status,
            String environment,
            String source,
            Instant from,
            Instant to,
            Instant generatedAt,
            String querySha256,
            int sampleCount,
            int sampleIntervalSeconds,
            int coveredInstances,
            int peakConcurrentAppends,
            boolean coverageComplete,
            boolean containsIdentifiers
    ) {
    }

    private record VolumeBaseline(
            String datasetKind,
            String status,
            boolean synthetic,
            boolean productionMeasurement,
            Instant from,
            Instant to,
            int windowSeconds,
            long totalEvents,
            String concurrencySha256,
            RuntimeConcurrency concurrency,
            boolean containsIdentifiers
    ) {
    }

    private record Investigation(
            String environment,
            String status,
            Instant from,
            Instant to,
            int iamEvents,
            int agentEvents,
            int systemEvents,
            int iamMissingActor,
            int iamMissingTarget,
            int iamMissingCorrelation,
            int agentNonAgentExecutor,
            int agentMissingTarget,
            int agentMissingCorrelation,
            int agentMissingRun,
            int systemUnexpectedActor,
            int systemMissingCorrelation,
            boolean containsIdentifiers
    ) {
    }

    private record TargetUi(
            String targetBaseUrl,
            Set<String> roles,
            Set<String> domains,
            Set<String> actions,
            int blockingFindings,
            int privacyFindings,
            boolean operatorAuthenticityVerified,
            boolean containsIdentifiers
    ) {
    }

    private record Accessibility(
            Set<String> states,
            Set<String> modes,
            Set<String> keyboardChecks,
            Set<String> screenReaderChecks,
            boolean reviewerAuthenticityVerified,
            boolean containsIdentifiers
    ) {
    }

    private record ShadowRuntime(
            String environment,
            String status,
            String verdict,
            String querySetSha256,
            int sampleCount,
            int sampleIntervalSeconds,
            int expectedInstances,
            int coveredInstances,
            boolean coverageComplete,
            int appendFailuresIncrease,
            int rejectedEventsIncrease,
            int outboxPollFailuresIncrease,
            int queryFailuresIncrease,
            int maxRuntimeMissing,
            int maxRuntimeDuplicates,
            int maxRuntimeEventTypeMismatches,
            int maxRuntimeIntegrityMismatches,
            boolean containsIdentifiers
    ) {
    }

    private record QueryPlans(
            String reviewStatus,
            String querySetSha256,
            Set<String> queryNames,
            Map<String, Boolean> sequentialScans,
            boolean planHashesMatch,
            boolean containsIdentifiers
    ) {
    }

    private record ShadowReadiness(
            String environment,
            String status,
            String verdict,
            String runtimeQuerySetSha256,
            String planQuerySetSha256,
            int expectedEvents,
            int actualEvents,
            int missingEvents,
            int duplicateEvents,
            int eventTypeMismatches,
            int integrityMismatches,
            double coverageRatio,
            double p95LagSeconds,
            double maxLagSeconds,
            boolean containsIdentifiers
    ) {
    }

    private record DarkLaunch(
            boolean stateValid,
            Map<String, Boolean> flags,
            boolean sourceBindingsValid,
            boolean containsIdentifiers
    ) {
    }

    private record BackfillExecution(
            boolean dryRun,
            boolean explicitSnapshotBound,
            boolean exhausted,
            boolean healthy,
            boolean resumeRequired,
            int expectedEvents,
            int actualEvents,
            int missingEvents,
            int eligibleEvents,
            int writtenEvents,
            int skippedExistingEvents,
            boolean containsRawIdentifier,
            boolean containsIdentifiers
    ) {
    }

    private record BackfillReconciliation(
            boolean complete,
            boolean healthy,
            int expectedEvents,
            int actualEvents,
            int missingEvents,
            int backfilledEvents,
            int canonicalEvents,
            int canonicalSourceRows,
            int sourceRowsWithoutCanonical,
            int duplicateSourceIdentities,
            int integrityMismatches
    ) {
    }

    private record RollbackSnapshot(
            String phase,
            String terminalStatus,
            int replayCount,
            int canonicalRows,
            int canonicalTypeMatches,
            int canonicalIntegrityMismatches,
            boolean replayTimestampRecorded,
            boolean replayOperatorRecorded,
            int databaseReplayCount,
            int rowsWithReplay,
            int canonicalEvents,
            int outboxRows,
            int quarantinedOutbox,
            int claimableOutbox,
            int processingOutbox
    ) {
    }

    private record RollbackState(String rolloutPhase, Map<String, Boolean> flags) {
    }

    private record RollbackEvidence(
            RollbackSnapshot before,
            RollbackSnapshot after,
            boolean exactReplay,
            boolean sourceBindingsValid,
            boolean restrictedSnapshotsIncluded
    ) {
    }

    private static final class Contracts {

        private static void validate(RuntimeConcurrency value) {
            require(value != null, "runtime concurrency evidence is required");
            require("COMPLETE".equals(value.status()), "status must be COMPLETE");
            require("STAGE".equals(value.environment()), "environment must be STAGE");
            require("PROMETHEUS".equals(value.source()), "source must be PROMETHEUS");
            require(value.from().isBefore(value.to()) && value.to().isBefore(value.generatedAt()),
                    "time window is invalid");
            require(value.querySha256().matches("[0-9a-f]{64}"), "querySha256 must be lowercase SHA-256");
            require(value.sampleCount() > 0 && value.sampleIntervalSeconds() > 0,
                    "runtime samples must be positive");
            require(value.coveredInstances() > 0 && value.peakConcurrentAppends() >= 0,
                    "runtime coverage is invalid");
            require(value.coverageComplete(), "runtime coverage must be complete");
            require(!value.containsIdentifiers(), "runtime evidence must not contain identifiers");
        }

        private static void validate(VolumeBaseline value) {
            require(value != null, "volume baseline evidence is required");
            require("STAGE".equals(value.datasetKind()), "datasetKind must be STAGE");
            require("COMPLETE".equals(value.status()), "status must be COMPLETE");
            require(!value.synthetic() && !value.productionMeasurement(),
                    "volume baseline must be a non-production aggregate");
            require(value.from().isBefore(value.to()) && value.windowSeconds() > 0,
                    "volume baseline window is invalid");
            require(value.totalEvents() >= 0, "totalEvents must not be negative");
            validate(value.concurrency());
            require(value.concurrencySha256().equals(SHA),
                    "volume baseline must bind the exact runtime concurrency artifact");
            require(!value.containsIdentifiers(), "volume baseline must not contain identifiers");
        }

        private static void validate(Investigation value) {
            require(value != null, "investigation evidence is required");
            require("STAGE".equals(value.environment()) && "COMPLETE".equals(value.status()),
                    "investigation environment/status is invalid");
            require(value.from().isBefore(value.to()), "investigation window is invalid");
            require(value.iamEvents() > 0 && value.agentEvents() > 0 && value.systemEvents() > 0,
                    "investigation event counts must be positive");
            require(value.iamMissingActor() == 0, "missingActor must be zero");
            require(value.iamMissingTarget() == 0 && value.iamMissingCorrelation() == 0,
                    "IAM structural violations must be zero");
            require(value.agentNonAgentExecutor() == 0 && value.agentMissingTarget() == 0
                            && value.agentMissingCorrelation() == 0 && value.agentMissingRun() == 0,
                    "Agent structural violations must be zero");
            require(value.systemUnexpectedActor() == 0 && value.systemMissingCorrelation() == 0,
                    "System structural violations must be zero");
            require(!value.containsIdentifiers(), "investigation evidence must not contain identifiers");
        }

        private static void validate(TargetUi value) {
            require(value != null, "target UI evidence is required");
            require("http://localhost:8080".equals(value.targetBaseUrl()),
                    "targetBaseUrl must be exactly http://localhost:8080");
            require(value.roles().equals(Set.of("PRODUCT", "SECURITY")),
                    "roles must contain exactly PRODUCT and SECURITY");
            require(value.domains().equals(Set.of("IAM", "AGENT", "SYSTEM")),
                    "domains must contain exactly IAM, AGENT and SYSTEM");
            require(value.actions().equals(Set.of("LIST", "DETAIL", "RELATED", "DEEP_LINK")),
                    "actions must contain exactly LIST, DETAIL, RELATED and DEEP_LINK");
            require(value.blockingFindings() == 0 && value.privacyFindings() == 0,
                    "UI findings must be zero");
            require(value.operatorAuthenticityVerified(), "operator authenticity must be verified externally");
            require(!value.containsIdentifiers(), "target UI evidence must not contain identifiers");
        }

        private static void validate(Accessibility value) {
            require(value != null, "accessibility evidence is required");
            require(value.states().equals(Set.of("NORMAL_LIST", "DETAIL_DRAWER", "ROLLOUT_DISABLED",
                            "ACCESS_DENIED", "DEGRADED_SOURCE", "EXPORT_CONFIRMATION")),
                    "states must contain exactly the required accessibility states");
            require(value.modes().equals(Set.of("KEYBOARD", "SCREEN_READER")),
                    "modes must contain exactly KEYBOARD and SCREEN_READER");
            require(value.keyboardChecks().equals(Set.of("FOCUS_ORDER", "VISIBLE_FOCUS",
                            "NO_KEYBOARD_TRAP", "OPERABLE_CONTROLS")),
                    "checks must contain exactly the keyboard checks");
            require(value.screenReaderChecks().equals(Set.of("LANDMARKS", "NAMES_ROLES_VALUES",
                            "READING_ORDER", "STATE_COMMUNICATION")),
                    "checks must contain exactly the screen-reader checks");
            require(value.reviewerAuthenticityVerified(), "reviewer authenticity must be verified externally");
            require(!value.containsIdentifiers(), "accessibility evidence must not contain identifiers");
        }

        private static void validate(ShadowRuntime value) {
            require(value != null, "shadow runtime evidence is required");
            require("STAGE".equals(value.environment()) && "COMPLETE".equals(value.status()),
                    "shadow runtime environment/status is invalid");
            require("PASS".equals(value.verdict()), "shadow runtime verdict must be PASS");
            require(value.querySetSha256().matches("[0-9a-f]{64}"), "query set must be lowercase SHA-256");
            require(value.sampleCount() > 0 && value.sampleIntervalSeconds() > 0,
                    "shadow runtime samples must be positive");
            require(value.expectedInstances() == value.coveredInstances() && value.coverageComplete(),
                    "shadow runtime coverage must be complete");
            require(value.appendFailuresIncrease() == 0, "appendFailuresIncrease must be zero");
            require(value.rejectedEventsIncrease() == 0, "rejectedEventsIncrease must be zero");
            require(value.outboxPollFailuresIncrease() == 0, "outboxPollFailuresIncrease must be zero");
            require(value.queryFailuresIncrease() == 0, "queryFailuresIncrease must be zero");
            require(value.maxRuntimeMissing() == 0 && value.maxRuntimeDuplicates() == 0
                            && value.maxRuntimeEventTypeMismatches() == 0
                            && value.maxRuntimeIntegrityMismatches() == 0,
                    "shadow runtime completeness counters must be zero");
            require(!value.containsIdentifiers(), "shadow runtime evidence must not contain identifiers");
        }

        private static void validate(QueryPlans value) {
            require(value != null, "query-plan evidence is required");
            require("APPROVED".equals(value.reviewStatus()), "reviewStatus must be APPROVED");
            require(value.querySetSha256().matches("[0-9a-f]{64}"), "query set must be lowercase SHA-256");
            require(value.queryNames().equals(Set.of("LIST", "DETAIL", "RELATED", "FACETS")),
                    "query plans must cover LIST, DETAIL, RELATED and FACETS exactly once");
            require(value.sequentialScans().size() == value.queryNames().size()
                            && value.sequentialScans().values().stream().noneMatch(Boolean.TRUE::equals),
                    "sequential scan detected");
            require(value.planHashesMatch(), "query plans must share the reviewed plan hash");
            require(!value.containsIdentifiers(), "query-plan evidence must not contain identifiers");
        }

        private static void validate(ShadowReadiness value) {
            require(value != null, "shadow readiness evidence is required");
            require("STAGE".equals(value.environment()) && "COMPLETE".equals(value.status()),
                    "shadow readiness environment/status is invalid");
            require("PASS".equals(value.verdict()), "shadow readiness verdict must be PASS");
            require(value.runtimeQuerySetSha256().matches("[0-9a-f]{64}")
                            && value.planQuerySetSha256().matches("[0-9a-f]{64}"),
                    "shadow readiness query bindings must be lowercase SHA-256");
            require(value.expectedEvents() == value.actualEvents() && value.missingEvents() == 0
                            && value.duplicateEvents() == 0 && value.eventTypeMismatches() == 0
                            && value.integrityMismatches() == 0 && value.coverageRatio() == 1.0,
                    "coverage must be complete");
            require(value.p95LagSeconds() >= 0 && value.maxLagSeconds() >= value.p95LagSeconds(),
                    "projection lag is invalid");
            require(!value.containsIdentifiers(), "shadow readiness evidence must not contain identifiers");
        }

        private static void validate(DarkLaunch value) {
            require(value != null && value.stateValid(), "dark-launch runtime state is invalid");
            require(Boolean.TRUE.equals(value.flags().get("schemaReady"))
                            && Boolean.TRUE.equals(value.flags().get("canonicalWriterEnabled"))
                            && Boolean.TRUE.equals(value.flags().get("legacyReadsEnabled")),
                    "dark-launch write/read state is invalid");
            for (String flag : List.of("uiEnabled", "exportEnabled", "retentionCommandEnabled",
                    "replayCommandEnabled", "repairCommandEnabled", "backfillCommandEnabled",
                    "reconciliationCommandEnabled")) {
                require(Boolean.FALSE.equals(value.flags().get(flag)), flag + " must be false");
            }
            for (String flag : List.of("outboxProjectorEnabled", "agentRuntimeProjectorEnabled",
                    "agentOpsLegacyProjectorEnabled", "legacyAgentHistoryProjectorEnabled",
                    "scheduleProjectorEnabled")) {
                require(Boolean.TRUE.equals(value.flags().get(flag)), flag + " must be true");
            }
            require(value.sourceBindingsValid(), "source bindings must be valid");
            require(!value.containsIdentifiers(), "dark-launch evidence must not contain identifiers");
        }

        private static void validate(BackfillExecution value) {
            require(value != null, "backfill execution report is required");
            require(value.explicitSnapshotBound(), "explicit snapshot is required");
            require(value.exhausted() && value.healthy() && !value.resumeRequired(),
                    "backfill execution must be exhausted and healthy");
            require(value.expectedEvents() == value.actualEvents() + value.missingEvents(),
                    "expected/actual/missing arithmetic is inconsistent");
            require(value.eligibleEvents() >= 0 && value.writtenEvents() >= 0 && value.skippedExistingEvents() >= 0,
                    "backfill counts must not be negative");
            require(!value.containsRawIdentifier(), "backfill report contains a raw identifier");
            require(!value.containsIdentifiers(), "backfill evidence must not contain identifiers");
            if (value.dryRun()) {
                require(value.writtenEvents() == 0, "dry-run backfill must not write events");
            }
        }

        private static void validate(BackfillReconciliation value) {
            require(value != null && value.complete() && value.healthy(),
                    "backfill reconciliation must be complete and healthy");
            require(value.expectedEvents() == value.actualEvents() + value.missingEvents(),
                    "expected/actual/missing arithmetic is inconsistent");
            require(value.missingEvents() == 0 && value.backfilledEvents() == value.canonicalEvents()
                            && value.canonicalEvents() == value.canonicalSourceRows()
                            && value.sourceRowsWithoutCanonical() == 0
                            && value.duplicateSourceIdentities() == 0
                            && value.integrityMismatches() == 0,
                    "backfill reconciliation coverage is not exact");
        }

        private static void validate(RollbackSnapshot before, RollbackSnapshot after) {
            require(before != null && after != null, "rollback snapshots are required");
            require("BEFORE".equals(before.phase()) && before.replayCount() == 0
                            && "QUARANTINED".equals(before.terminalStatus())
                            && !before.replayTimestampRecorded() && !before.replayOperatorRecorded(),
                    "before snapshot is not a quarantined unreplayed target");
            require("AFTER".equals(after.phase()) && after.replayCount() == 1
                            && "PUBLISHED".equals(after.terminalStatus())
                            && after.replayTimestampRecorded() && after.replayOperatorRecorded(),
                    "timestamp/operator markers are inconsistent");
            require(after.databaseReplayCount() - before.databaseReplayCount() == 1
                            && after.rowsWithReplay() - before.rowsWithReplay() == 1
                            && after.canonicalRows() == 1 && after.canonicalTypeMatches() == 1
                            && after.canonicalIntegrityMismatches() == 0
                            && after.claimableOutbox() == 0 && after.processingOutbox() == 0,
                    "do not prove an exact healthy replay");
        }

        private static void validate(RollbackState value) {
            require(value != null && "ROLLBACK".equals(value.rolloutPhase()),
                    "rollback runtime state is invalid");
            for (String flag : List.of("uiEnabled", "exportEnabled", "outboxProjectorEnabled",
                    "agentRuntimeProjectorEnabled", "agentOpsLegacyProjectorEnabled",
                    "legacyAgentHistoryProjectorEnabled", "scheduleProjectorEnabled")) {
                require(Boolean.FALSE.equals(value.flags().get(flag)), flag + " must be false");
            }
        }

        private static void validate(RollbackEvidence value) {
            require(value != null && value.exactReplay(), "rollback evidence does not prove an exact healthy replay");
            require(value.sourceBindingsValid(), "source bindings must be valid");
            require(!value.restrictedSnapshotsIncluded(), "restricted snapshots must not be included");
            validate(value.before(), value.after());
        }

        private static void require(boolean condition, String message) {
            if (!condition) {
                throw new IllegalArgumentException(message);
            }
        }
    }
}
