package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningEvaluationRun;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidate;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateStatus;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateType;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningDiagnosticsSnapshot;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningGateVerdict;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentLearningApiDtosTest {

    @Test
    void evaluationRunExposesGateFindingsForReviewer() {
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(UUID.randomUUID());
        run.setCandidateId(UUID.randomUUID());
        run.setStatus("BLOCKED");
        run.setGateVerdict("BLOCKED");
        run.setTrajectorySetId("source:trajectory-1");
        run.setBaselineVersionRef("skillVersion:old");
        run.setCandidateVersionRef("candidate:candidate-1");
        run.setScoreBefore(0.7);
        run.setScoreAfter(0.65);
        run.setScoreDelta(-0.05);
        run.setHardFailuresJson("[\"unsafe_instruction_detected\",\"secret=***\"]");
        run.setSoftFindingsJson("[\"small_evidence_set:1\"]");
        run.setSummaryJson("{}");
        run.setCreatedAt(Instant.parse("2026-07-03T07:36:00Z"));
        run.setFinishedAt(Instant.parse("2026-07-03T07:36:02Z"));

        AgentLearningApiDtos.EvaluationRun dto = AgentLearningApiDtos.EvaluationRun.from(run);

        assertThat(dto.hardFailures()).containsExactly("unsafe_instruction_detected", "secret=[скрыто]");
        assertThat(dto.softFindings()).containsExactly("small_evidence_set:1");
        assertThat(dto.summaryRedacted()).isTrue();
    }

    @Test
    void candidateDetailsExposeOnlyRedactedPreviewsAndWarnings() {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setCandidateType(AgentLearningCandidateType.MEMORY_ENTRY.name());
        candidate.setStatus(AgentLearningCandidateStatus.EVALUATED.name());
        candidate.setGateVerdict(AgentLearningGateVerdict.NEEDS_REVIEW.name());
        candidate.setSummary("summary");
        candidate.setPatchJson("""
                {
                  "content": "Authorization: Bearer TOKEN_SECRET_123",
                  "evidenceRefs": ["trajectory:1", "trace:0"]
                }
                """);
        candidate.setRiskJson("""
                {
                  "scopeExpansion": true,
                  "runtimeModeFingerprint": ""
                }
                """);
        candidate.setEvaluationSummaryJson("{\"scoreDelta\":0.04}");

        AgentLearningApiDtos.CandidateDetails details = AgentLearningApiDtos.CandidateDetails.from(candidate);

        assertThat(details.patchPreview().toString()).doesNotContain("TOKEN_SECRET_123");
        assertThat(details.patchPreview().toString()).contains("[скрыто]");
        assertThat(details.evidenceRefs()).containsExactly("trajectory:1", "trace:0");
        assertThat(details.warnings())
                .contains("missing_runtime_mode", "missing_runtime_mode_fingerprint", "scope_expansion_requires_review");
        assertThat(details.evaluationSummary()).containsEntry("scoreDelta", 0.04);
    }

    @Test
    void diagnosticsExposeRolloutCountersAndAlerts() {
        AgentLearningDiagnosticsSnapshot snapshot = new AgentLearningDiagnosticsSnapshot(
                true,
                true,
                true,
                false,
                false,
                "MANUAL_PROMOTION",
                50,
                10,
                0.03,
                Map.of("EVALUATED", 2L),
                Map.of("SKILL_PATCH", 1L),
                Map.of("PASSED", 1L),
                Map.of("CANDIDATE_PROMOTED", 1L),
                List.of("app.agent-learning.auto-promotion-enabled=false"),
                List.of(new AgentLearningDiagnosticsSnapshot.Alert("blocked_candidates_present", "warning", "Blocked candidates require triage")),
                Instant.parse("2026-07-04T07:16:37Z")
        );

        AgentLearningApiDtos.Diagnostics dto = AgentLearningApiDtos.Diagnostics.from(snapshot);

        assertThat(dto.rolloutStage()).isEqualTo("MANUAL_PROMOTION");
        assertThat(dto.candidatesByStatus()).containsEntry("EVALUATED", 2L);
        assertThat(dto.killSwitches()).containsExactly("app.agent-learning.auto-promotion-enabled=false");
        assertThat(dto.alerts()).extracting(AgentLearningApiDtos.DiagnosticsAlert::code)
                .containsExactly("blocked_candidates_present");
    }
}
