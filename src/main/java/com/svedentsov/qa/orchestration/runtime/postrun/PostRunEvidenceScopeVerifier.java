package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;

import java.util.List;
import java.util.Map;

/** Verifies that review scope came from the authoritative runtime-start event. */
final class PostRunEvidenceScopeVerifier {

    boolean verified(
            PostRunReviewRecord review,
            CompletedRunEvidence trajectory,
            PostRunEvidencePackage evidence,
            PostRunReviewRequest request
    ) {
        if (review == null || trajectory == null || evidence == null) {
            return false;
        }
        String traceTenant = firstStartText(trajectory.trace(), "tenantId");
        String traceProject = firstStartText(trajectory.trace(), "projectId");
        String traceWorkspace = firstStartText(trajectory.trace(), "workspaceId");
        String traceSession = firstStartText(trajectory.trace(), "sessionId");
        String traceMode = firstStartText(trajectory.trace(), "runtimeModeId", "modeId", "runtimeMode");
        String traceFingerprint = firstStartText(
                trajectory.trace(), "runtimeModeFingerprint", "modeFingerprint");
        String trustedSession = trajectory.sessionId() == null ? null : trajectory.sessionId().toString();
        return exactCoordinate(review.getTenantId(), traceTenant)
                && exactCoordinate(review.getProjectId(), traceProject)
                && exactCoordinate(review.getWorkspaceId(), traceWorkspace)
                && exactRequired(review.getSessionId(), trustedSession)
                && (!hasText(traceSession) || exactRequired(trustedSession, traceSession))
                && exactRequired(review.getRuntimeModeId(), traceMode)
                && exactRequired(review.getRuntimeModeFingerprint(), traceFingerprint)
                && exactOptional(review.getTenantId(), request == null ? null : request.tenantId())
                && exactOptional(review.getProjectId(), request == null ? null : request.projectId())
                && exactOptional(review.getWorkspaceId(), request == null ? null : request.workspaceId())
                && exactOptional(review.getSessionId(), request == null ? null : request.sessionId())
                && exactRequired(evidence.runtimeModeId(), review.getRuntimeModeId())
                && exactRequired(evidence.runtimeModeFingerprint(), review.getRuntimeModeFingerprint());
    }

    private String firstStartText(List<Map<String, Object>> trace, String... keys) {
        if (trace == null || keys == null) {
            return null;
        }
        for (Map<String, Object> event : trace) {
            if (event == null || !"agent_runtime_started".equals(String.valueOf(event.get("event")))) {
                continue;
            }
            Object details = event.get("details");
            if (!(details instanceof Map<?, ?>)) {
                continue;
            }
            for (String key : keys) {
                String value = firstTextValue(details, key);
                if (hasText(value)) {
                    return value;
                }
            }
        }
        return null;
    }

    private String firstTextValue(Object node, String key) {
        if (node instanceof Map<?, ?> map) {
            Object direct = map.get(key);
            if (direct != null && !(direct instanceof Map<?, ?>) && !(direct instanceof Iterable<?>)) {
                String value = String.valueOf(direct).trim();
                if (hasText(value)) {
                    return value;
                }
            }
            for (Object nested : map.values()) {
                String value = firstTextValue(nested, key);
                if (hasText(value)) {
                    return value;
                }
            }
        } else if (node instanceof Iterable<?> iterable) {
            for (Object nested : iterable) {
                String value = firstTextValue(nested, key);
                if (hasText(value)) {
                    return value;
                }
            }
        }
        return null;
    }

    private boolean exactRequired(String left, String right) {
        return hasText(left) && hasText(right) && left.trim().equals(right.trim());
    }

    private boolean exactCoordinate(String left, String right) {
        return (!hasText(left) && !hasText(right)) || exactRequired(left, right);
    }

    private boolean exactOptional(String left, String right) {
        return !hasText(right) || exactRequired(left, right);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
