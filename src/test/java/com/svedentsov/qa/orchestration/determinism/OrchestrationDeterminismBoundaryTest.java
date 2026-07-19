package com.svedentsov.qa.orchestration.determinism;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationDeterminismBoundaryTest {

    @TempDir
    Path tempDir;

    @Test
    void criticalStateWritersDoNotReadWallClockOrRandomUuidDirectly() throws Exception {
        List<Path> roots = List.of(
                Path.of("src/main/java/com/svedentsov/qa/orchestration/conversation"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/journal"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/stream"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/taskboard"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/approval"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/evidence"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/transcript"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/contextpacket"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/delegation"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/admission"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/bootstrap"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/state"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/resilience"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/improvement"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source")
        );
        List<Path> criticalWriters = List.of(
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentRuntimeArtifactStore.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentRuntimeArtifactRetentionJob.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentAsyncDelegationRegistry.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentAsyncDelegationRecord.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentBackgroundDelegationService.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentSubtaskService.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/approval/AgentRuntimeApprovalService.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/approval/AgentRuntimeApprovalContextFactory.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/approval/AgentRuntimeApprovalPendingContextPayload.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/approval/AgentRuntimeSideEffectCheckpointDetails.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/approval/AgentRuntimeApprovalProvenanceDetails.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/approval/AgentRuntimeApprovalResumeService.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/evidence/AgentRuntimeEvidenceRepository.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/evidence/AgentRuntimeTurnCommitRepository.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/transcript/AgentRuntimeTranscriptRepository.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/delegation/PostgresDurableDelegationStore.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/conversation/projection/ConversationProjectionDispatcher.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/conversation/projection/ConversationProjectionRepository.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/conversation/TurnAcceptanceService.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/AgentWorkflowUseCase.java")
        );
        StringBuilder sources = new StringBuilder();
        for (Path writer : criticalWriters) {
            sources.append(Files.readString(writer));
        }
        for (Path root : roots) {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.filter(candidate -> candidate.toString().endsWith(".java")).toList()) {
                    sources.append(Files.readString(path));
                }
            }
        }
        assertThat(sources.toString())
                .doesNotContain("Instant.now()")
                .doesNotContain("OffsetDateTime.now(")
                .doesNotContain("UUID.randomUUID()");
    }

    @Test
    void artifactReplayIsReproducibleWithFixedTimeAndNamespacedIds() {
        Instant now = Instant.parse("2026-07-11T06:00:00Z");
        OrchestrationIdSource ids = namespace -> UUID.nameUUIDFromBytes(namespace.getBytes(StandardCharsets.UTF_8));
        AgentRuntimeArtifactStore first = new AgentRuntimeArtifactStore(
                tempDir.resolve("first"), Duration.ofDays(30), new ObjectMapper().findAndRegisterModules(), () -> now, ids
        );
        AgentRuntimeArtifactStore second = new AgentRuntimeArtifactStore(
                tempDir.resolve("second"), Duration.ofDays(30), new ObjectMapper().findAndRegisterModules(), () -> now, ids
        );

        var left = first.store("report", "same payload", "preview", Map.of("provenance", "REAL"));
        var right = second.store("report", "same payload", "preview", Map.of("provenance", "REAL"));

        assertThat(right.artifactId()).isEqualTo(left.artifactId());
        assertThat(right.contentHash()).isEqualTo(left.contentHash());
        assertThat(right.createdAt()).isEqualTo(now);
        assertThat(right.expiresAt()).isEqualTo(left.expiresAt());
    }

    @Test
    void durableSourceWritersDeclareInjectedTimeAndIdBoundaries() throws Exception {
        Map<Path, List<String>> requiredPorts = Map.of(
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/AcceptedTurnSourceBindingService.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/SourceResolutionService.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/SourceIngestionLifecycleService.java"),
                List.of("OrchestrationTimeSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/DatabaseSourceIngestionRepository.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/SourceBackfillService.java"),
                List.of("OrchestrationTimeSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/worker/DatabaseSourceIngestionWorkRepository.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/DatabaseLegacySourceBackfillPersistence.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/LegacySourceBackfillItemService.java"),
                List.of("OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/upload/DatabaseFileSourceUploadWriter.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource")
        );

        for (Map.Entry<Path, List<String>> entry : requiredPorts.entrySet()) {
            String source = Files.readString(entry.getKey());
            assertThat(source).contains("@Autowired");
            assertThat(entry.getValue()).allSatisfy(port -> assertThat(source).contains(port));
        }
    }

    @Test
    void admissionAndAsyncDelegationDeclareMandatoryDeterministicBoundaries() throws Exception {
        Map<Path, List<String>> requiredPorts = Map.of(
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/admission/RuntimeAdmissionService.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentAsyncDelegationRegistry.java"),
                List.of("OrchestrationTimeSource", "OrchestrationIdSource"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/AgentSubtaskService.java"),
                List.of("OrchestrationIdSource")
        );

        for (Map.Entry<Path, List<String>> entry : requiredPorts.entrySet()) {
            String source = Files.readString(entry.getKey());
            assertThat(source).contains("@Autowired");
            assertThat(entry.getValue()).allSatisfy(port -> assertThat(source).contains(port));
        }

        String backgroundService = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/AgentBackgroundDelegationService.java"));
        String subtaskService = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/AgentSubtaskService.java"));
        assertThat(backgroundService)
                .contains("OrchestrationIdSource")
                .doesNotContain("new AgentAsyncDelegationRegistry()");
        assertThat(subtaskService).doesNotContain("new AgentAsyncDelegationRegistry()");
    }

    @Test
    void seededBackoffIsStableAndBounded() {
        SeededOrchestrationBackoffPolicy policy = new SeededOrchestrationBackoffPolicy();
        Duration first = policy.delay(Duration.ofSeconds(2), Duration.ofMinutes(1), 4, "event-42");
        Duration replay = policy.delay(Duration.ofSeconds(2), Duration.ofMinutes(1), 4, "event-42");

        assertThat(replay).isEqualTo(first);
        assertThat(first).isBetween(Duration.ofMillis(14_400), Duration.ofMillis(17_600));
        assertThat(policy.delay(Duration.ofSeconds(2), Duration.ofSeconds(10), 30, "event-42"))
                .isLessThanOrEqualTo(Duration.ofSeconds(10));
    }
}
