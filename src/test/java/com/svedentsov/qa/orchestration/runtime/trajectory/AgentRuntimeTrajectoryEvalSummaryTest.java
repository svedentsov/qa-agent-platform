package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryEvalSummaryTest {

    @Test
    void keepsEvalSummaryJsonShapeAndImmutableMapContract() {
        Map<String, Object> summary = new AgentRuntimeTrajectoryEvalSummary(
                "FAILED",
                2,
                "agent_runtime_failed",
                true,
                false,
                false,
                false,
                "failed-turn",
                true,
                true,
                false,
                "set-hash",
                1,
                false,
                Map.of("status", "STALE"),
                "STALE",
                "reference-set-changed",
                true
        ).toMap();

        assertThat(new ArrayList<>(summary.keySet())).containsExactly(
                "schema",
                "status",
                "eventCount",
                "finalEvent",
                "containsError",
                "fallback",
                "pendingApproval",
                "recoverableFailure",
                "fixtureType",
                "replayReady",
                "failureFixture",
                "hasFinalAnswerEvent",
                "contextReferenceSetHash",
                "contextReferenceCount",
                "contextReferencesRawContentIncluded",
                "agentVerificationEvidence",
                "evidenceFreshnessStatus",
                "evidenceStaleReason",
                "redacted"
        );
        assertThat(summary)
                .containsEntry("schema", "agent-runtime-eval-summary-v1")
                .containsEntry("status", "FAILED")
                .containsEntry("fixtureType", "failed-turn")
                .containsEntry("redacted", true);
        assertThatThrownBy(() -> summary.put("extra", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsEvalSummaryFieldsBeforeExportingMap() {
        String secret = "TOKEN_SECRET_TRAJECTORY_EVAL_SUMMARY_20260630";

        Map<String, Object> summary = new AgentRuntimeTrajectoryEvalSummary(
                "FAILED token=" + secret,
                2,
                "agent_runtime_failed token=" + secret,
                true,
                false,
                false,
                false,
                "failed-turn token=" + secret,
                true,
                true,
                false,
                "set-hash-" + secret,
                1,
                false,
                Map.of("status", "STALE token=" + secret, "authorization", "Bearer raw-eval-token"),
                "STALE token=" + secret,
                "reason token=" + secret,
                true
        ).toMap();

        assertThat(summary.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret)
                .doesNotContain("raw-eval-token");
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedEvidenceAndExportsDeepImmutableSummary() {
        Map<String, Object> nestedEvidence = new LinkedHashMap<>();
        nestedEvidence.put("status", "исходный");
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("details", nestedEvidence);

        Map<String, Object> summary = new AgentRuntimeTrajectoryEvalSummary(
                "COMPLETED",
                1,
                "agent_runtime_final_answer",
                false,
                false,
                false,
                false,
                "successful-turn",
                true,
                false,
                true,
                "set-hash",
                1,
                false,
                evidence,
                "FRESH",
                "",
                true
        ).toMap();

        nestedEvidence.put("status", "измененный");
        Map<String, Object> exportedEvidence = (Map<String, Object>) summary.get("agentVerificationEvidence");
        Map<String, Object> exportedDetails = (Map<String, Object>) exportedEvidence.get("details");
        assertThat(exportedDetails).containsEntry("status", "исходный");
        assertThatThrownBy(() -> exportedDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
