package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalPersistenceDetailsTest {

    @Test
    void exportsPersistedApprovalProvenanceWithoutRawPayload() {
        PendingApproval approval = PendingApproval.builder()
                .id("approval-123")
                .context("""
                        {
                          "approvalScope": "workspace",
                          "sideEffectCheckpointPersisted": true,
                          "sideEffectCheckpointId": "checkpoint-123",
                          "sideEffectCheckpoint": {
                            "checkpointId": "checkpoint-123",
                            "checkpointType": "pre_side_effect",
                            "storage": "pending_approvals.context",
                            "persistedBeforeMutation": true,
                            "mutationsBlockedUntilApproval": true,
                            "payloadRedacted": true
                          },
                          "approvalProvenance": {
                            "approvalScope": "project",
                            "diffPreview": {"path": "README.md"},
                            "sensitivePathDecision": {"allowed": true},
                            "requestedActionId": "action-1",
                            "sourceSurface": "runtime"
                          }
                        }
                        """)
                .build();

        Map<String, Object> details = AgentRuntimeApprovalPersistenceDetails.persisted(approval).toMap();

        assertThat(details)
                .containsEntry("approvalPersisted", true)
                .containsEntry("approvalScope", "workspace")
                .containsEntry("approvalRawPayloadIncluded", false)
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("sideEffectCheckpointId", "checkpoint-123")
                .containsEntry("requestedActionId", "action-1")
                .containsEntry("sourceSurface", "runtime");
        @SuppressWarnings("unchecked")
        Map<String, Object> checkpoint = (Map<String, Object>) details.get("sideEffectCheckpoint");
        assertThat(checkpoint)
                .containsEntry("checkpointId", "checkpoint-123")
                .containsEntry("persistedBeforeMutation", true)
                .containsEntry("payloadRedacted", true)
                .doesNotContainKey("arguments");
        Map<?, ?> provenance = (Map<?, ?>) details.get("approvalProvenance");
        assertThat(provenance.get("approvalScope")).isEqualTo("project");
        Map<?, ?> diffPreview = (Map<?, ?>) details.get("diffPreview");
        assertThat(diffPreview.get("path")).isEqualTo("README.md");
        Map<?, ?> sensitivePathDecision = (Map<?, ?>) details.get("sensitivePathDecision");
        assertThat(sensitivePathDecision.get("allowed")).isEqualTo(true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(details.get("approvalProvenance")).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(details.get("sideEffectCheckpoint")).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(details.get("diffPreview")).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(details.get("sensitivePathDecision")).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsMinimalPersistenceErrorDetails() {
        Map<String, Object> details = AgentRuntimeApprovalPersistenceDetails
                .persistenceError("ApprovalServiceUnavailable")
                .toMap();

        assertThat(details)
                .containsEntry("approvalPersisted", false)
                .containsEntry("approvalPersistenceError", true)
                .containsEntry("errorType", "ApprovalServiceUnavailable")
                .doesNotContainKey("approvalRawPayloadIncluded");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsSafeContextPacketFailureCodeWithoutFailurePayload() {
        Map<String, Object> details = AgentRuntimeApprovalPersistenceDetails
                .persistenceError(
                        "AgentContextPacketException",
                        "CONTEXT_PACKET_INVALID_PAYLOAD"
                )
                .toMap();

        assertThat(details)
                .containsEntry("approvalPersisted", false)
                .containsEntry("approvalPersistenceError", true)
                .containsEntry("errorType", "AgentContextPacketException")
                .containsEntry("failureCode", "CONTEXT_PACKET_INVALID_PAYLOAD")
                .doesNotContainKeys("message", "approvalRawPayloadIncluded");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsPersistedApprovalProvenanceBeforeExportingDetails() {
        String secret = "TOKEN_SECRET_APPROVAL_PERSISTENCE_TRACE_20260630";
        PendingApproval approval = PendingApproval.builder()
                .id("approval-" + secret)
                .context("""
                        {
                          "approvalScope": "workspace token=%s",
                          "approvalProvenance": {
                            "approvalScope": "project token=%s",
                            "diffPreview": {
                              "path": "README.md?token=%s",
                              "rawContent": "content token=%s"
                            },
                            "sensitivePathDecision": {"reason": "path token=%s"},
                            "requestedActionId": "action-%s",
                            "sourceSurface": "runtime token=%s"
                          }
                        }
                        """.formatted(secret, secret, secret, secret, secret, secret, secret))
                .build();

        Map<String, Object> details = AgentRuntimeApprovalPersistenceDetails.persisted(approval).toMap();

        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> mutableMap(Object value) {
        return (Map<Object, Object>) value;
    }
}
