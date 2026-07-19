package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalBoundaryContractsTest {

    @Test
    void decisionResultMapsNullAndCompleteApprovalWithoutInventingExecution() {
        AgentRuntimeApprovalDecisionResult empty =
                AgentRuntimeApprovalDecisionResult.from(null, null);
        assertThat(empty)
                .extracting(
                        AgentRuntimeApprovalDecisionResult::id,
                        AgentRuntimeApprovalDecisionResult::actionToApprove,
                        AgentRuntimeApprovalDecisionResult::approver,
                        AgentRuntimeApprovalDecisionResult::status,
                        AgentRuntimeApprovalDecisionResult::createdAt,
                        AgentRuntimeApprovalDecisionResult::expiresAt,
                        AgentRuntimeApprovalDecisionResult::approvedBy,
                        AgentRuntimeApprovalDecisionResult::approvedAt,
                        AgentRuntimeApprovalDecisionResult::rejectedBy,
                        AgentRuntimeApprovalDecisionResult::rejectedAt,
                        AgentRuntimeApprovalDecisionResult::rejectionReason,
                        AgentRuntimeApprovalDecisionResult::comment,
                        AgentRuntimeApprovalDecisionResult::execution
                )
                .containsOnlyNulls();

        PendingApproval approval = mock(PendingApproval.class);
        Instant created = Instant.parse("2026-07-14T12:00:00Z");
        Instant expires = created.plusSeconds(60);
        when(approval.getId()).thenReturn("approval-1");
        when(approval.getActionToApprove()).thenReturn("run");
        when(approval.getApprover()).thenReturn("reviewer");
        when(approval.getStatus()).thenReturn(ApprovalStatus.APPROVED);
        when(approval.getCreatedAt()).thenReturn(created);
        when(approval.getExpiresAt()).thenReturn(expires);
        when(approval.getApprovedBy()).thenReturn("reviewer");
        when(approval.getApprovedAt()).thenReturn(created.plusSeconds(1));
        when(approval.getRejectedBy()).thenReturn("none");
        when(approval.getRejectedAt()).thenReturn(created.plusSeconds(2));
        when(approval.getRejectionReason()).thenReturn("none");
        when(approval.getComment()).thenReturn("approved");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "tool",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of("safe", true)
        );
        AgentRuntimeApprovalDecisionResult complete =
                AgentRuntimeApprovalDecisionResult.from(approval, observation);
        assertThat(complete.id()).isEqualTo("approval-1");
        assertThat(complete.execution().status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(complete.execution().details()).containsEntry("safe", true);
    }

    @Test
    void sensitivePathDecisionChecksEveryAliasAndSensitivePatternWithoutLeakingPath() {
        Map<String, String> aliases = Map.of(
                "path", "/home/user/.ssh/config",
                "filePath", "/repo/.env",
                "targetPath", "/repo/secrets/key.txt",
                "absolutePath", "/repo/credentials/token.txt",
                "sourcePath", "/keys/private-key.pem"
        );
        for (Map.Entry<String, String> entry : aliases.entrySet()) {
            Map<String, Object> details = AgentRuntimeSensitivePathDecisionDetails.from(
                    decision(Map.of(entry.getKey(), entry.getValue()))
            ).toMap();
            assertThat(details)
                    .containsEntry("pathProvided", true)
                    .containsEntry("sensitivePathDetected", true)
                    .containsEntry("autoApprovalAllowed", false)
                    .containsEntry("autoApprovalBypassed", true)
                    .containsEntry("pathRedacted", true);
            assertThat(details.toString()).doesNotContain(entry.getValue());
        }

        for (String path : List.of(
                "C:\\Users\\qa\\.ssh\\id_dsa",
                "/tmp/id_rsa.backup",
                "/config/application-prod.yml"
        )) {
            assertThat(AgentRuntimeSensitivePathDecisionDetails.from(
                    decision(Map.of("path", path))
            ).toMap()).containsEntry("sensitivePathDetected", true);
        }
        assertThat(AgentRuntimeSensitivePathDecisionDetails.from(null).toMap())
                .containsEntry("pathProvided", false)
                .containsEntry("sensitivePathDetected", false)
                .containsEntry("autoApprovalAllowed", true)
                .containsEntry("autoApprovalBypassed", false)
                .containsEntry("pathRedacted", false);
        assertThat(AgentRuntimeSensitivePathDecisionDetails.from(
                decision(Map.of("path", "/repo/readme.md"))
        ).toMap()).containsEntry("sensitivePathDetected", false);
    }

    @Test
    void resumeContextEnforcesStrictAgentModeUuidAndCollectionBoundaries() {
        AgentRuntimeApprovalResumeContext empty = AgentRuntimeApprovalResumeContext.from(null);
        assertThat(empty.profile()).isNotNull();
        assertThat(empty.mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(empty.uuidValue("taskId")).isNull();
        assertThat(empty.strictUuidValue("taskId")).isNull();
        assertThat(empty.resumeStringList("tags")).isEmpty();
        assertThat(empty.sideEffectCheckpoint()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(empty::strictAgentMode);

        assertThatIllegalArgumentException().isThrownBy(() ->
                AgentRuntimeApprovalResumeContext.from(Map.of(
                        "mode", "NOT_A_MODE"
                )).strictAgentMode());
        assertThatIllegalArgumentException().isThrownBy(() ->
                AgentRuntimeApprovalResumeContext.from(Map.of(
                        "mode", "CHAT"
                )).strictAgentMode());
        assertThat(AgentRuntimeApprovalResumeContext.from(Map.of(
                "mode", " AGENT "
        )).strictAgentMode()).isEqualTo(InteractionMode.AGENT);

        assertThatIllegalArgumentException().isThrownBy(() ->
                AgentRuntimeApprovalResumeContext.from(Map.of(
                        "taskId", "invalid"
                )).strictUuidValue("taskId"));
        UUID taskId = UUID.randomUUID();
        assertThat(AgentRuntimeApprovalResumeContext.from(Map.of(
                "taskId", " " + taskId + " "
        )).strictUuidValue("taskId")).isEqualTo(taskId);

        List<Object> tags = new ArrayList<>();
        tags.add("first");
        tags.add(null);
        tags.add(" ");
        tags.add(42);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("tags", tags);
        root.put("flag", 42);
        AgentRuntimeApprovalResumeContext values = AgentRuntimeApprovalResumeContext.from(root);
        assertThat(values.resumeStringList("tags")).containsExactly("first", "42");
        assertThat(values.resumeBoolean("flag", true)).isTrue();
        assertThat(AgentRuntimeApprovalResumeContext.from(Map.of("flag", "true"))
                .resumeBoolean("flag", false)).isTrue();
    }

    @Test
    void reentryTraceDetailsHandlesMissingApprovalExecutionAndChildContext() {
        Map<String, Object> empty = new AgentRuntimeApprovalReentryTraceDetails(
                null,
                null,
                null
        ).toMap();
        assertThat(empty)
                .containsEntry("reentered", true)
                .containsEntry("immutable", true)
                .containsEntry("childApproval", false)
                .doesNotContainKeys(
                        "parentExecutionId",
                        "childExecutionId",
                        "parentTraceId",
                        "subagentTarget"
                );

        PendingApproval approval = mock(PendingApproval.class);
        when(approval.getId()).thenReturn("approval-1");
        when(approval.getActionToApprove()).thenReturn("run");
        when(approval.getStatus()).thenReturn(null);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "tool",
                null,
                null,
                Map.of("z", 1, "a", 2)
        );
        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "decisionType", "CALL_AGENT",
                        "runtimeContext", Map.of(
                                "parentExecutionId", "parent",
                                "childExecutionId", "child",
                                "parentTraceId", "trace",
                                "subagentTarget", "agent"
                        )
                )
        ), execution);
        Map<String, Object> details = new AgentRuntimeApprovalReentryTraceDetails(
                approval,
                execution,
                context
        ).toMap();
        assertThat(details)
                .containsEntry("approvalId", "approval-1")
                .containsEntry("approvalStatus", null)
                .containsEntry("childApproval", true)
                .containsEntry("parentExecutionId", "parent")
                .containsEntry("childExecutionId", "child")
                .containsEntry("parentTraceId", "trace")
                .containsEntry("subagentTarget", "agent");
        assertThat(details.get("executionDetailKeys")).isEqualTo(List.of("a", "z"));
    }

    private AgentRuntimeDecision decision(Map<String, Object> arguments) {
        return AgentRuntimeDecision.callPipeline("pipeline", arguments, "approval");
    }
}
