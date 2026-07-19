package com.svedentsov.qa.orchestration.security;

import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class OrchestrationEndpointPermissionPolicy {

    public Optional<String> requiredPermission(HttpMethod method, String path) {
        if (!isOrchestrationPath(path)) {
            return Optional.empty();
        }
        if (HttpMethod.OPTIONS.equals(method)) {
            return Optional.empty();
        }
        if (path.endsWith("/diagnostics")) {
            return Optional.of("ORCHESTRATION_ADMIN");
        }
        if (HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method)) {
            return Optional.of("ORCHESTRATION_VIEW");
        }
        if (!HttpMethod.POST.equals(method) && !HttpMethod.PUT.equals(method)
                && !HttpMethod.PATCH.equals(method) && !HttpMethod.DELETE.equals(method)) {
            return Optional.of("ORCHESTRATION_ADMIN");
        }
        if (isWorkerOperation(path)) {
            return Optional.of("ORCHESTRATION_WORKER");
        }
        if (isApprovalOperation(path)) {
            return Optional.of("ORCHESTRATION_APPROVE");
        }
        if (isAdministrativeOperation(path)) {
            return Optional.of("ORCHESTRATION_ADMIN");
        }
        if (isExecutionOperation(path)) {
            return Optional.of("ORCHESTRATION_EXECUTE");
        }
        return Optional.of("ORCHESTRATION_MANAGE");
    }

    private boolean isOrchestrationPath(String path) {
        return path != null && (path.startsWith("/api/v1/orchestrator/")
                || path.equals("/api/v1/orchestrator")
                || path.startsWith("/api/v1/agent-doctor/")
                || path.equals("/api/v1/agent-doctor")
                || path.startsWith("/api/v1/agent-experience-memory/")
                || path.equals("/api/v1/agent-experience-memory")
                || path.startsWith("/api/v1/agent-skill-curator/")
                || path.equals("/api/v1/agent-skill-curator"));
    }

    private boolean isWorkerOperation(String path) {
        return path.contains("/task-boards/") && (path.endsWith("/claim")
                || path.endsWith("/reclaim")
                || path.endsWith("/heartbeat")
                || path.endsWith("/running")
                || path.endsWith("/complete")
                || path.endsWith("/fail")
                || path.endsWith("/dispatch/run-next"));
    }

    private boolean isApprovalOperation(String path) {
        return path.contains("/approvals/")
                || (path.contains("/j4/finding-reviews/") && path.contains("/decisions/"))
                || path.endsWith("/learning/canary/plans")
                || path.matches(".*/update-proposals/[^/]+/(approve|reject)$")
                || path.matches(".*/agent-skill-curator/proposals/[^/]+/(approve|reject|request-changes)$")
                || path.endsWith("/review");
    }

    private boolean isAdministrativeOperation(String path) {
        return path.endsWith("/catalog/invalidate")
                || path.endsWith("/control")
                || path.contains("/checkpoints/")
                || path.contains("/native-transcript/recover")
                || path.endsWith("/source-backfill/run")
                || path.endsWith("/post-run-reviews/replay")
                || path.endsWith("/interrupt-all")
                || path.endsWith("/background/run")
                || path.endsWith("/curator/run")
                || path.endsWith("/apply")
                || path.endsWith("/promote")
                || path.endsWith("/rollback")
                || path.endsWith("/learning/canary/emergency-stop");
    }

    private boolean isExecutionOperation(String path) {
        return path.startsWith("/api/v1/orchestrator/qa-assistant/")
                || path.matches("^/api/v1/orchestrator/j[1-7]/.+/captures$")
                || path.endsWith("/ask")
                || path.endsWith("/ask-stream/cancel")
                || (path.contains("/learning/canary/plans/") && path.contains("/admissions/"))
                || path.endsWith("/ask-stream")
                || path.endsWith("/scans/run")
                || path.contains("/extract/trajectory/")
                || path.endsWith("/replay-eval")
                || path.endsWith("/replay")
                || path.endsWith("/retry")
                || path.endsWith("/runs");
    }
}
