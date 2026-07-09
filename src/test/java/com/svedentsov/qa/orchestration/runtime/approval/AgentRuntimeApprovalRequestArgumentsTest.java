package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeApprovalRequestArgumentsTest {

    @Test
    void readsApproverAliasesByPriority() {
        AgentRuntimeApprovalRequestArguments arguments = AgentRuntimeApprovalRequestArguments.from(
                AgentRuntimeDecision.callPipeline("knowledge-ci-cd-pipeline", Map.of(
                        "approver", " qa-lead ",
                        "approverUserId", "backup",
                        "reviewer", "reviewer"
                ), "approval")
        );

        assertThat(arguments.approver()).isEqualTo("qa-lead");
    }

    @Test
    void readsFirstPositiveTtlAliasAndClampsToPolicyBounds() {
        Duration defaultTtl = Duration.ofMinutes(60);
        Duration minTtl = Duration.ofSeconds(5);
        Duration maxTtl = Duration.ofMinutes(10);

        AgentRuntimeApprovalRequestArguments alias = AgentRuntimeApprovalRequestArguments.from(
                AgentRuntimeDecision.callPipeline("knowledge-ci-cd-pipeline", Map.of(
                        "approvalTtlSeconds", -1,
                        "approvalTimeoutSeconds", "3",
                        "ttlSeconds", 20
                ), "approval")
        );
        AgentRuntimeApprovalRequestArguments tooLarge = AgentRuntimeApprovalRequestArguments.from(
                AgentRuntimeDecision.callPipeline("knowledge-ci-cd-pipeline", Map.of("ttlSeconds", 9999), "approval")
        );
        AgentRuntimeApprovalRequestArguments missing = AgentRuntimeApprovalRequestArguments.from(null);

        assertThat(alias.ttlSeconds()).isEqualTo(3);
        assertThat(alias.approvalTtl(defaultTtl, minTtl, maxTtl)).isEqualTo(minTtl);
        assertThat(tooLarge.approvalTtl(defaultTtl, minTtl, maxTtl)).isEqualTo(maxTtl);
        assertThat(missing.approvalTtl(defaultTtl, minTtl, maxTtl)).isEqualTo(defaultTtl);
    }
}
