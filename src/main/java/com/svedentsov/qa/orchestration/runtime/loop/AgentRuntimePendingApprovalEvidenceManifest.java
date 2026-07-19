package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/** Builds the evidence manifest shared by a pending approval and its signed resume packet. */
final class AgentRuntimePendingApprovalEvidenceManifest {

    private AgentRuntimePendingApprovalEvidenceManifest() {
    }

    static List<UUID> from(AgentRuntimeState state, AgentWorkflowProperties properties) {
        int maxEvidence = Math.max(0, Math.min(64, properties.getSignedContextPacketMaxEvidence()));
        LinkedHashSet<UUID> evidenceIds = new LinkedHashSet<>();
        if (state == null || state.observations() == null) {
            return List.of();
        }
        for (AgentRuntimeObservation observation : state.observations()) {
            Object raw = observation == null || observation.details() == null
                    ? null
                    : observation.details().get(
                            AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS);
            if (!(raw instanceof Collection<?> values)) {
                continue;
            }
            for (Object value : values) {
                if (evidenceIds.size() >= maxEvidence) {
                    break;
                }
                try {
                    evidenceIds.add(UUID.fromString(String.valueOf(value)));
                } catch (IllegalArgumentException error) {
                    throw new IllegalArgumentException("Committed evidence id is not a UUID", error);
                }
            }
        }
        return List.copyOf(evidenceIds);
    }
}
