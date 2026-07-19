package com.svedentsov.qa.orchestration.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationEndpointPermissionPolicyTest {

    private final OrchestrationEndpointPermissionPolicy policy = new OrchestrationEndpointPermissionPolicy();

    @Test
    void classifiesReadExecuteApprovalWorkerAndAdminOperations() {
        assertPermission(HttpMethod.GET, "/api/v1/orchestrator/agent-runtime/diagnostics", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/ask-stream", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/ask-stream/cancel", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/approvals/a-1/approve", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.GET, "/api/v1/orchestrator/j1/publish-pauses/p-1", "ORCHESTRATION_VIEW");
        assertPermission(HttpMethod.GET, "/api/v1/orchestrator/j1/publish-pauses/by-assistant-runs/r-1", "ORCHESTRATION_VIEW");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/j1/publish-pauses/p-1/approvals/renew", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/j1/publish-pauses/p-1/approvals/a-1/approve", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/j1/publish-pauses/p-1/approvals/a-1/reject", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/claim", "ORCHESTRATION_WORKER");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/control", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/post-run-reviews/replay", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/learning/canary/approvals/sign", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/learning/canary/plans", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/learning/canary/plans/p-1/admissions/e-1", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/learning/canary/emergency-stop", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/agent-doctor/diagnoses/d-1/dismiss", "ORCHESTRATION_MANAGE");
    }

    @Test
    void unknownMutationInsideProtectedBoundaryIsNeverPublic() {
        assertPermission(HttpMethod.DELETE, "/api/v1/orchestrator/future-resource/42", "ORCHESTRATION_MANAGE");
        assertPermission(HttpMethod.TRACE, "/api/v1/orchestrator/future-resource/42", "ORCHESTRATION_ADMIN");
    }

    @Test
    void ignoresUnrelatedEndpointsAndCorsPreflight() {
        assertThat(policy.requiredPermission(HttpMethod.GET, "/actuator/health")).isEmpty();
        assertThat(policy.requiredPermission(HttpMethod.POST, null)).isEmpty();
        assertThat(policy.requiredPermission(HttpMethod.OPTIONS, "/api/v1/orchestrator/ask")).isEmpty();
    }

    @Test
    void recognizesEverySupportedProtectedRootAndReadMethod() {
        assertPermission(HttpMethod.HEAD, "/api/v1/orchestrator", "ORCHESTRATION_VIEW");
        assertPermission(HttpMethod.GET, "/api/v1/agent-doctor", "ORCHESTRATION_VIEW");
        assertPermission(HttpMethod.GET, "/api/v1/agent-experience-memory", "ORCHESTRATION_VIEW");
        assertPermission(HttpMethod.GET, "/api/v1/agent-skill-curator", "ORCHESTRATION_VIEW");
    }

    @Test
    void assignsWorkerPermissionToEveryTaskBoardWorkerOperation() {
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/claim", "ORCHESTRATION_WORKER");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/reclaim", "ORCHESTRATION_WORKER");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/heartbeat", "ORCHESTRATION_WORKER");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/running", "ORCHESTRATION_WORKER");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/complete", "ORCHESTRATION_WORKER");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/fail", "ORCHESTRATION_WORKER");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/task-boards/b-1/dispatch/run-next", "ORCHESTRATION_WORKER");
    }

    @Test
    void assignsApprovalPermissionToEveryApprovalRouteVariant() {
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/approvals/a-1/approve", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/learning/canary/plans", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/update-proposals/p-1/approve", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/update-proposals/p-1/reject", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/agent-skill-curator/proposals/p-1/approve", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/agent-skill-curator/proposals/p-1/reject", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/agent-skill-curator/proposals/p-1/request-changes", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/post-run-reviews/r-1/review", "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j4/finding-reviews/workspace-scopes/w-1/pauses/p-1/findings/f-1/decisions/d-1",
                "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j5/dangerous-approvals/p-1/approvals/a-1/approve",
                "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j5/dangerous-approvals/p-1/approvals/a-1/reject",
                "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j7/review-pauses/r-1/approvals/acknowledge",
                "ORCHESTRATION_APPROVE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j7/review-pauses/r-1/approvals/reject",
                "ORCHESTRATION_APPROVE");
    }

    @Test
    void assignsAdminPermissionToEveryAdministrativeRouteVariant() {
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/catalog/invalidate", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/control", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/checkpoints/c-1", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/native-transcript/recover", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/source-backfill/run", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/post-run-reviews/replay", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/interrupt-all", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/background/run", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/curator/run", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/apply", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/promote", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/rollback", "ORCHESTRATION_ADMIN");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/learning/canary/emergency-stop", "ORCHESTRATION_ADMIN");
    }

    @Test
    void assignsExecutionPermissionToEveryExecutionRouteVariant() {
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/ask", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/learning/canary/plans/p-1/admissions/a-1", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/ask-stream", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/ask-stream/cancel", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/scans/run", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/extract/trajectory/t-1", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/replay-eval", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/replay", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/retry", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/agent-runtime/runs", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/qa-assistant/sessions", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/qa-assistant/sessions/s-1/plan", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/qa-assistant/sessions/s-1/run", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/qa-assistant/sessions/s-1/synchronize", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST, "/api/v1/orchestrator/qa-assistant/sessions/s-1/approvals", "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/qa-assistant/workspace-scopes/w-1/change-set-captures",
                "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j1/requirement-contexts/workspace-scopes/w-1/captures",
                "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j3/run-contexts/workspace-scopes/w-1/captures",
                "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j4/exploration-contexts/workspace-scopes/w-1/captures",
                "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j5/security-contexts/workspace-scopes/w-1/captures",
                "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j6/test-data-contexts/workspace-scopes/w-1/captures",
                "ORCHESTRATION_EXECUTE");
        assertPermission(HttpMethod.POST,
                "/api/v1/orchestrator/j7/release-contexts/workspace-scopes/w-1/captures",
                "ORCHESTRATION_EXECUTE");
    }

    private void assertPermission(HttpMethod method, String path, String expected) {
        assertThat(policy.requiredPermission(method, path)).contains(expected);
    }
}
