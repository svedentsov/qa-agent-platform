package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExplicitDelegationDecisionRuleTest {

    private final OrderedAgentRuntimeDecisionPolicy policy = new OrderedAgentRuntimeDecisionPolicy();

    @Test
    void explicitReadOnlyDelegationBypassesModelPlannerWithExactChildTarget() {
        String query = "Use DELEGATE_TASK with target root-cause-analyzer. "
                + "Analyze the synthetic timeout incident from the supplied safe facts and return a concise cause.";

        AgentRuntimeDecision decision = policy.prePlannerDecision(state(query)).orElseThrow();

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
        assertThat(decision.target()).isEqualTo("root-cause-analyzer");
        assertThat(decision.arguments())
                .containsEntry("explicitDelegation", true)
                .containsEntry("readOnly", true)
                .containsEntry("requestedAgent", "root-cause-analyzer")
                .containsEntry("terminalAnswer", true)
                .containsEntry("terminalAnswerReason", "EXPLICIT_DELEGATION_SUCCESS")
                .containsEntry("terminalFailureReason", "EXPLICIT_DELEGATION_FAILURE")
                .containsEntry("policyOverride", "EXPLICIT_DELEGATION_BEFORE_MODEL_PLANNING")
                .containsEntry(
                        "subtask",
                        "Analyze the synthetic timeout incident from the supplied safe facts and return a concise cause."
                );
        assertThat(decision.arguments().get("query").toString())
                .doesNotContain("DELEGATE_TASK", "target root-cause-analyzer");
    }

    @Test
    void explanatoryDelegationMentionStillFallsThroughToModelPlanner() {
        assertThat(policy.prePlannerDecision(state(
                "Explain when DELEGATE_TASK with target root-cause-analyzer would be appropriate."
        ))).isEmpty();
        assertThat(policy.prePlannerDecision(state(
                "Can I use DELEGATE_TASK with target root-cause-analyzer for this kind of analysis?"
        ))).isEmpty();
    }

    @Test
    void explicitDelegationBindsStructuredChildArgumentsWithoutAllowingPolicyOverride() {
        String query = "Use DELEGATE_TASK with target root-cause-analyzer. payload={"
                + "\"flakyTests\":[\"qa.TimeoutTest.timesOut\"],"
                + "\"gitDiffContent\":\"timeout changed from 30s to 1s\","
                + "\"applicationLogs\":\"request exceeded 1s\","
                + "\"currentTestReportContent\":\"<testsuite/>\","
                + "\"readOnly\":false,\"requestedAgent\":\"other-agent\"}";

        AgentRuntimeDecision decision = policy.prePlannerDecision(state(query)).orElseThrow();

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
        assertThat(decision.target()).isEqualTo("root-cause-analyzer");
        assertThat(decision.arguments())
                .containsEntry("flakyTests", List.of("qa.TimeoutTest.timesOut"))
                .containsEntry("gitDiffContent", "timeout changed from 30s to 1s")
                .containsEntry("applicationLogs", "request exceeded 1s")
                .containsEntry("currentTestReportContent", "<testsuite/>")
                .containsEntry("readOnly", true)
                .containsEntry("requestedAgent", "root-cause-analyzer")
                .containsEntry("policyOverride", "EXPLICIT_DELEGATION_BEFORE_MODEL_PLANNING");
        assertThat(decision.arguments().get("query").toString())
                .startsWith("payload={")
                .doesNotContain("DELEGATE_TASK", "target root-cause-analyzer");
    }

    @Test
    void explicitParallelDelegationPreservesTargetsAndTargetSpecificSubtasks() {
        String query = """
                Use DELEGATE_TASK with target read-only-checklist. payload={"parallel":true,"targets":["read-only-checklist","explainer"],"subtasks":{"read-only-checklist":"Create a read-only verification checklist for this synthetic incident: checkout latency rose from 120 ms to 1500 ms after timeout changed from 30 s to 1 s. Use only these facts and perform no external actions.","explainer":"Explain the likely cause and evidence limits for this synthetic incident: checkout latency rose from 120 ms to 1500 ms after timeout changed from 30 s to 1 s. Use only these facts and perform no external actions."}}
                """.trim();

        AgentRuntimeDecision decision = policy.prePlannerDecision(state(query)).orElseThrow();

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
        assertThat(decision.target()).isEqualTo("read-only-checklist");
        assertThat(decision.arguments())
                .containsEntry("parallel", true)
                .containsEntry("targets", List.of("read-only-checklist", "explainer"));
        assertThat(decision.arguments().get("subtasks"))
                .isEqualTo(Map.of(
                        "read-only-checklist",
                        "Create a read-only verification checklist for this synthetic incident: checkout latency rose from 120 ms to 1500 ms after timeout changed from 30 s to 1 s. Use only these facts and perform no external actions.",
                        "explainer",
                        "Explain the likely cause and evidence limits for this synthetic incident: checkout latency rose from 120 ms to 1500 ms after timeout changed from 30 s to 1 s. Use only these facts and perform no external actions."
                ));
    }

    @Test
    void delegatedRuntimeTargetWinsOverGenericFlakyTestClarification() {
        String query = """
                используй вызов целевого агента root-cause-analyzer

                Задача: payload={"flakyTests":["qa.TimeoutTest.timesOut"],"gitDiffContent":"timeout changed from 30s to 1s","applicationLogs":"request exceeded 1s","currentTestReportContent":"<testsuite/>"}
                """;

        AgentRuntimeDecision decision = policy.prePlannerDecision(state(query)).orElseThrow();

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(decision.target()).isEqualTo("root-cause-analyzer");
        assertThat(decision.arguments())
                .containsEntry("flakyTests", List.of("qa.TimeoutTest.timesOut"))
                .containsEntry("gitDiffContent", "timeout changed from 30s to 1s")
                .containsEntry("applicationLogs", "request exceeded 1s")
                .containsEntry("currentTestReportContent", "<testsuite/>")
                .containsEntry("explicitAgentCall", true)
                .containsEntry("requestedAgent", "root-cause-analyzer")
                .containsEntry("policyOverride", "EXPLICIT_AGENT_CALL_BEFORE_MODEL_PLANNING");
    }

    private AgentRuntimeState state(String query) {
        AgentCapability rootCauseAnalyzer = new AgentCapability(
                "root-cause-analyzer",
                AgentCapabilityType.SYSTEM_AGENT,
                "Analyze an incident and identify its likely root cause",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("read-only", "analysis")
        );
        AgentCapability readOnlyChecklist = new AgentCapability(
                "read-only-checklist",
                AgentCapabilityType.SYSTEM_AGENT,
                "Create a deterministic read-only verification checklist",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("read-only", "checklist")
        );
        AgentCapability explainer = new AgentCapability(
                "explainer",
                AgentCapabilityType.SYSTEM_AGENT,
                "Explain technical evidence and its limits",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("read-only", "analysis")
        );
        return new AgentRuntimeState(
                new UniversalRequest(query, null, null, null, null, null, null, null, null, null, null, null, null),
                new AgentContext(Map.of()),
                new AgentCapabilityCatalog(
                        1,
                        CapabilityProfile.AGENT,
                        Instant.parse("2026-07-18T00:00:00Z"),
                        List.of(rootCauseAnalyzer, readOnlyChecklist, explainer),
                        List.of()
                ),
                List.of(),
                0
        );
    }
}
