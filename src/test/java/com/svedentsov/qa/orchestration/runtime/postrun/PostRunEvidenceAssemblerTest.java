package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryProvenance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
class PostRunEvidenceAssemblerTest {

    private PostRunEvidenceAssembler assembler;
    private Map<UUID, List<Map<String, Object>>> traces;

    @BeforeEach
    void setUp() {
        traces = new LinkedHashMap<>();
        assembler = new PostRunEvidenceAssembler(new PostRunReviewProperties());
    }

    @Test
    void extractsSignalsAndRedactsFinalEvent() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        trajectory.setFinalEvent("done token=TOKEN_SECRET_POST_RUN_123");
        traces.put(trajectory.getId(), List.of(
                Map.of("event", "agent_runtime_observation", "status", "DENIED_BY_MODE", "artifactId", "artifact:denied-1"),
                Map.of("event", "agent_runtime_decision", "target", "SKILL_UPDATE_PROPOSE"),
                Map.of("event", "runtime_checkpoint_resumed")
        ));

        PostRunEvidencePackage evidence = assemble(
                trajectory, request(trajectory.getId()), AgentRuntimeTrajectoryProvenance.REAL);

        assertThat(evidence.traceEvents())
                .contains("agent_runtime_observation", "agent_runtime_decision", "runtime_checkpoint_resumed");
        assertThat(evidence.signals())
                .contains(
                        PostRunReviewSignal.DENIED_BY_MODE,
                        PostRunReviewSignal.SKILL_UPDATE_PROPOSED,
                        PostRunReviewSignal.APPROVAL_RESUME
                );
        assertThat(evidence.artifactRefs()).contains("artifact:denied-1");
        assertThat(evidence.provenance()).isEqualTo(PostRunEvidenceProvenance.REAL);
        assertThat(evidence.summary())
                .containsEntry("provenance", "REAL")
                .containsEntry("productionLearningEligible", true);
        assertThat(evidence.finalEvent())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("TOKEN_SECRET_POST_RUN_123");
        assertThat(assembler.evidenceSummary(evidence))
                .contains("trajectory=", "signals=")
                .doesNotContain("TOKEN_SECRET_POST_RUN_123");
    }

    @Test
    void classifiesFailedTrajectoryAsSignalEvenWithoutTraceEvents() {
        AgentRuntimeTrajectory trajectory = trajectory("FAILED", true);
        traces.put(trajectory.getId(), List.of());

        PostRunEvidencePackage evidence = assemble(
                trajectory, request(trajectory.getId()), AgentRuntimeTrajectoryProvenance.REAL);

        assertThat(evidence.signals()).contains(PostRunReviewSignal.FAILED_TRAJECTORY);
        assertThat(evidence.containsError()).isTrue();
    }

    @Test
    void leavesSuccessfulBoringTrajectoryWithoutSignals() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        traces.put(trajectory.getId(), List.of(Map.of("event", "agent_runtime_final_answer")));

        PostRunEvidencePackage evidence = assemble(
                trajectory, request(trajectory.getId()), AgentRuntimeTrajectoryProvenance.REAL);

        assertThat(evidence.signals()).isEmpty();
        assertThat(evidence.traceEvents()).containsExactly("agent_runtime_final_answer");
    }

    @Test
    void marksUnknownRuntimeModeInEvidenceSummary() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        traces.put(trajectory.getId(), List.of(Map.of("event", "agent_runtime_final_answer")));

        PostRunEvidencePackage evidence = assemble(trajectory, new PostRunReviewRequest(
                trajectory.getId(),
                null,
                "tenant-a",
                UUID.randomUUID().toString(),
                "workspace-a",
                UUID.randomUUID().toString(),
                " ",
                null,
                "agent_runtime",
                false
        ), AgentRuntimeTrajectoryProvenance.REAL);

        assertThat(evidence.runtimeModeId()).isNull();
        assertThat(evidence.summary())
                .containsEntry("runtimeModeId", "UNKNOWN")
                .containsEntry("runtimeModeKnown", false)
                .containsEntry("runtimeModeFingerprint", "UNKNOWN")
                .containsEntry("runtimeModeFingerprintKnown", false);
        assertThat(assembler.evidenceSummary(evidence))
                .contains("runtimeMode=UNKNOWN", "runtimeModeFingerprint=UNKNOWN");
    }

    @Test
    void classifiesIncompleteSyntheticAndReplayEvidenceAsNonProduction() {
        AgentRuntimeTrajectory incomplete = trajectory("INCOMPLETE", false);
        traces.put(incomplete.getId(), List.of(Map.of("event", "runtime_incomplete")));
        AgentRuntimeTrajectory synthetic = trajectory("COMPLETED", false);
        traces.put(synthetic.getId(), List.of(
                Map.of("event", "child_result", "syntheticChildTrajectory", true)
        ));
        AgentRuntimeTrajectory replay = trajectory("COMPLETED", false);
        traces.put(replay.getId(), List.of(Map.of("event", "final")));

        PostRunEvidencePackage incompleteEvidence = assemble(
                incomplete, request(incomplete.getId()), AgentRuntimeTrajectoryProvenance.REAL);
        PostRunEvidencePackage syntheticEvidence = assemble(
                synthetic, request(synthetic.getId()), AgentRuntimeTrajectoryProvenance.SYNTHETIC);
        PostRunReviewRequest replayRequest = new PostRunReviewRequest(
                replay.getId(), null, "tenant-a", UUID.randomUUID().toString(), "workspace-a",
                UUID.randomUUID().toString(), "TMS_WORKER", "mode_fp", "manual_replay", false
        );
        PostRunEvidencePackage replayEvidence = assemble(
                replay, replayRequest, AgentRuntimeTrajectoryProvenance.REPLAY);

        assertThat(incompleteEvidence.provenance()).isEqualTo(PostRunEvidenceProvenance.INCOMPLETE);
        assertThat(syntheticEvidence.provenance()).isEqualTo(PostRunEvidenceProvenance.SYNTHETIC);
        assertThat(replayEvidence.provenance()).isEqualTo(PostRunEvidenceProvenance.REPLAY);
        assertThat(List.of(incompleteEvidence, syntheticEvidence, replayEvidence))
                .allSatisfy(evidence -> assertThat(evidence.provenance().productionLearningEligible()).isFalse());
    }

    @Test
    void preservesExactEventOrderAndRejectsDeclaredCountMismatch() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        List<Map<String, Object>> trace = List.of(
                Map.of("event", "tool_called"),
                Map.of("event", "tool_called")
        );
        CompletedRunEvidence exact = completedRun(trajectory, trace, 2, AgentRuntimeTrajectoryProvenance.REAL);
        CompletedRunEvidence incomplete = completedRun(trajectory, trace, 3, AgentRuntimeTrajectoryProvenance.REAL);

        PostRunEvidencePackage exactEvidence = assembler.assemble(exact, request(trajectory.getId()));
        PostRunEvidencePackage incompleteEvidence = assembler.assemble(incomplete, request(trajectory.getId()));

        assertThat(exactEvidence.traceEvents()).containsExactly("tool_called", "tool_called");
        assertThat(exactEvidence.provenance()).isEqualTo(PostRunEvidenceProvenance.REAL);
        assertThat(incompleteEvidence.provenance()).isEqualTo(PostRunEvidenceProvenance.INCOMPLETE);
    }

    @Test
    void validatesMissingInputSupportsNullRequestAndBoundsSummaryLength() {
        assertThatThrownBy(() -> assembler.assemble(null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(assembler.evidenceSummary(null)).isEmpty();

        AgentRuntimeTrajectory trajectory = trajectory("SUCCESS", false);
        trajectory.setFinalEvent("x".repeat(1000));
        CompletedRunEvidence run = completedRun(
                trajectory, List.of(Map.of("event", "done")), 1, AgentRuntimeTrajectoryProvenance.REAL);
        PostRunEvidencePackage evidence = new PostRunEvidenceAssembler(null).assemble(run, null);

        assertThat(evidence.sourceTaskId()).isEqualTo(trajectory.getTaskId());
        assertThat(evidence.source()).isNull();
        assertThat(evidence.runtimeModeId()).isNull();
        assertThat(evidence.runtimeModeFingerprint()).isNull();
        PostRunReviewProperties shortSummary = new PostRunReviewProperties();
        shortSummary.setMaxEvidenceChars(1);
        assertThat(new PostRunEvidenceAssembler(shortSummary).evidenceSummary(evidence)).hasSize(256);
    }

    @Test
    void recognizesEverySignalFamilyAndAllArtifactReferenceShapes() {
        AgentRuntimeTrajectory trajectory = trajectory("SUCCEEDED", false);
        List<String> manyRefs = java.util.stream.IntStream.range(0, 60)
                .mapToObj(index -> "artifact-" + index)
                .toList();
        List<Map<String, Object>> trace = List.of(
                Map.of(
                        "type", "capability_failure approval_result_reentered memory_propose negative_feedback blocked",
                        "artifactId", "single",
                        "artifactIds", manyRefs,
                        "artifactRef", Map.of("id", "mapped-id"),
                        "artifactRefs", Map.of("ref", "mapped-ref"),
                        "evidenceArtifactIds", " ",
                        "artifacts", List.of(Map.of("ref", "nested-ref"))
                ),
                Map.of("name", "second-event")
        );
        CompletedRunEvidence run = completedRun(
                trajectory, trace, trace.size(), AgentRuntimeTrajectoryProvenance.REAL);
        PostRunReviewRequest taskBoard = new PostRunReviewRequest(
                trajectory.getId(), null, null, null, null, null,
                "TMS_WORKER", "fp", " task_board ", false);

        PostRunEvidencePackage evidence = assembler.assemble(run, taskBoard);

        assertThat(evidence.signals()).contains(
                PostRunReviewSignal.TOOL_FAILURE,
                PostRunReviewSignal.APPROVAL_RESUME,
                PostRunReviewSignal.MEMORY_PROPOSED,
                PostRunReviewSignal.NEGATIVE_FEEDBACK,
                PostRunReviewSignal.TASK_BLOCKED);
        assertThat(evidence.traceEvents()).containsExactly(
                "capability_failure approval_result_reentered memory_propose negative_feedback blocked",
                "second-event");
        assertThat(evidence.artifactRefs()).hasSize(50).contains("single", "artifact-0");

        CompletedRunEvidence blankEvent = completedRun(
                trajectory, List.of(Map.of()), 1, AgentRuntimeTrajectoryProvenance.REAL);
        assertThat(assembler.assemble(blankEvent, taskBoard).provenance())
                .isEqualTo(PostRunEvidenceProvenance.INCOMPLETE);
    }

    @Test
    void provenanceFailsClosedForEveryIntegrityAndEligibilityBoundary() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        List<Map<String, Object>> trace = List.of(Map.of("event", "done"));

        CompletedRunEvidence unverified = new CompletedRunEvidence(
                trajectory.getId(), trajectory.getTaskId(), trajectory.getSessionId(), "AGENT", "COMPLETED", 1,
                "done", false, null, null, trajectory.getCreatedAt(), trace,
                "REAL", "VERIFIED", "a".repeat(64), false, false, null, null, Map.of());
        CompletedRunEvidence zeroEvents = new CompletedRunEvidence(
                trajectory.getId(), trajectory.getTaskId(), trajectory.getSessionId(), "AGENT", "COMPLETED", 0,
                "done", false, null, null, trajectory.getCreatedAt(), List.of(),
                "REAL", "VERIFIED", "a".repeat(64), false, true, null, null, Map.of());
        CompletedRunEvidence unknown = new CompletedRunEvidence(
                trajectory.getId(), trajectory.getTaskId(), trajectory.getSessionId(), "AGENT", "COMPLETED", 1,
                "done", false, null, null, trajectory.getCreatedAt(), trace,
                "UNKNOWN", "VERIFIED", "a".repeat(64), false, true, null, null, Map.of());
        CompletedRunEvidence excludedReal = new CompletedRunEvidence(
                trajectory.getId(), trajectory.getTaskId(), trajectory.getSessionId(), "AGENT", "COMPLETED", 1,
                "done", false, null, null, trajectory.getCreatedAt(), trace,
                "REAL", "VERIFIED", "a".repeat(64), true, true, null, null, Map.of());

        assertThat(List.of(unverified, zeroEvents, unknown, excludedReal))
                .allSatisfy(run -> assertThat(assembler.assemble(run, request(trajectory.getId())).provenance())
                        .isEqualTo(PostRunEvidenceProvenance.INCOMPLETE));

        for (String successful : List.of(" ", "SUCCESS", "SUCCEEDED")) {
            AgentRuntimeTrajectory successfulTrajectory = trajectory(successful, false);
            CompletedRunEvidence completed = completedRun(
                    successfulTrajectory, trace, 1, AgentRuntimeTrajectoryProvenance.REAL);
            assertThat(assembler.assemble(completed, request(successfulTrajectory.getId())).signals())
                    .doesNotContain(PostRunReviewSignal.FAILED_TRAJECTORY);
        }
    }

    private AgentRuntimeTrajectory trajectory(String status, boolean containsError) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setTaskId(UUID.randomUUID());
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setStatus(status);
        trajectory.setContainsError(containsError);
        trajectory.setEventCount(2);
        trajectory.setInteractionMode("AGENT");
        trajectory.setFinalEvent("final");
        trajectory.setCreatedAt(Instant.parse("2026-07-04T00:43:00Z"));
        return trajectory;
    }

    private PostRunEvidencePackage assemble(
            AgentRuntimeTrajectory trajectory,
            PostRunReviewRequest request,
            AgentRuntimeTrajectoryProvenance provenance
    ) {
        List<Map<String, Object>> trace = traces.getOrDefault(trajectory.getId(), List.of());
        CompletedRunEvidence run = completedRun(trajectory, trace, trace.size(), provenance);
        return assembler.assemble(run, request);
    }

    private CompletedRunEvidence completedRun(
            AgentRuntimeTrajectory trajectory,
            List<Map<String, Object>> trace,
            int declaredEventCount,
            AgentRuntimeTrajectoryProvenance provenance
    ) {
        CompletedRunEvidence run = new CompletedRunEvidence(
                trajectory.getId(), trajectory.getTaskId(), trajectory.getSessionId(),
                trajectory.getInteractionMode(), trajectory.getStatus(), declaredEventCount,
                trajectory.getFinalEvent(), trajectory.isContainsError(), null, null,
                trajectory.getCreatedAt(), trace,
                provenance.name(),
                provenance.productionLearningEligible() ? "VERIFIED" : "VERIFIED_NON_PRODUCTION",
                "a".repeat(64), !provenance.productionLearningEligible(), true,
                null, null, Map.of()
        );
        return run;
    }

    private PostRunReviewRequest request(UUID trajectoryId) {
        return new PostRunReviewRequest(
                trajectoryId,
                null,
                "tenant-a",
                UUID.randomUUID().toString(),
                "workspace-a",
                UUID.randomUUID().toString(),
                "TMS_WORKER",
                "mode_fp",
                "agent_runtime",
                false
        );
    }
}
