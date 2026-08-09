package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationReactiveBoundaryTest {

    private static final Pattern DIRECT_REACTIVE_TERMINAL =
            Pattern.compile("\\.(?:subscribe|block)\\s*\\(");

    @Test
    void directReactiveTerminalsExistOnlyAtExplicitSupervisionBoundaries() throws Exception {
        Path productionSources = Path.of("src/main/java");
        Set<Path> explicitSupervisionBoundaries = Set.of(
                productionSources.resolve(
                        "com/svedentsov/qa/orchestration/runtime/OrchestrationBackgroundProcessSupervisor.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/iam/bootstrap/IamBootstrapInitializer.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/iam/bootstrap/IamEmergencyRecoveryRunner.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/audit/application/AuditOutboxReplayCommand.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/audit/application/AuditReconciliationCommand.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/audit/application/AuditRetentionCommand.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/audit/application/AuditRetentionRepairCommand.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/audit/application/IamAuditBackfillCommand.java"),
                productionSources.resolve(
                        "com/svedentsov/qa/audit/export/AuditExportProcessor.java"),
                // Synchronous ApplicationRunner fail-closed startup probe.
                productionSources.resolve(
                        "com/svedentsov/qa/audit/config/AuditDatabasePrivilegeStartupValidator.java"),
                // DocumentParserClient is a deliberately synchronous isolation-process bridge.
                productionSources.resolve(
                        "com/svedentsov/qa/ingestion/TikaServerDocumentParserClient.java"),
                // Owns and fences processor, heartbeat and cleanup subscriptions as one lifecycle.
                productionSources.resolve(
                        "com/svedentsov/qa/pushquality/application/FencedLeaseRunner.java")
        );
        try (var productionFiles = Files.walk(productionSources)) {
            var violations = productionFiles
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !explicitSupervisionBoundaries.contains(path))
                    .filter(path -> DIRECT_REACTIVE_TERMINAL.matcher(read(path)).find())
                    .toList();

            assertThat(violations).as("direct reactive subscribe/block calls").isEmpty();
        }
    }

    @Test
    void criticalPersistencePathsDoNotSwallowErrors() throws Exception {
        assertThat(read(Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentBackgroundChildResultReentryService.java")))
                .doesNotContain("onErrorResume(error -> Mono.empty())");
        assertThat(read(Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/taskboard/AgentTaskResultReentryService.java")))
                .doesNotContain("onErrorResume(error -> Mono.empty())");
        assertThat(read(Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/command/AgentTaskCommandExecutor.java")))
                .doesNotContain("deleteById(id).onErrorResume");
    }

    @Test
    void supervisorPublishesTerminalFailureRecord() {
        OrchestrationBackgroundProcessSupervisor supervisor = new OrchestrationBackgroundProcessSupervisor();
        var handle = supervisor.launch("failure-proof", Mono.error(new IllegalStateException("boom")));

        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(2)).untilAsserted(() ->
                assertThat(supervisor.get(handle))
                        .extracting(OrchestrationBackgroundProcessSupervisor.ProcessRecord::status)
                        .isEqualTo(OrchestrationBackgroundProcessSupervisor.ProcessStatus.FAILED));
        assertThat(supervisor.get(handle).failure())
                .contains("IllegalStateException", "diagnostic=runtime-error-")
                .doesNotContain("boom");
    }

    @Test
    void supervisorCancelsDetachedWorkAndMarksItsTerminalState() {
        OrchestrationBackgroundProcessSupervisor supervisor = new OrchestrationBackgroundProcessSupervisor();
        AtomicBoolean cancelled = new AtomicBoolean();
        var handle = supervisor.launch("cancellation-proof", Mono.<Void>never()
                .doOnCancel(() -> cancelled.set(true)));

        assertThat(supervisor.cancel(handle)).isTrue();
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> {
            assertThat(cancelled).isTrue();
            assertThat(supervisor.get(handle))
                    .extracting(OrchestrationBackgroundProcessSupervisor.ProcessRecord::status)
                    .isEqualTo(OrchestrationBackgroundProcessSupervisor.ProcessStatus.CANCELLED);
        });
        assertThat(supervisor.cancel(handle)).isFalse();
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
