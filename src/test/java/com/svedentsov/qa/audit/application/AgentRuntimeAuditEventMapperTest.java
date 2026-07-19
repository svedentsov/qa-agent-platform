package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.infrastructure.AgentRuntimeAuditProjectionRow;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeAuditEventMapperTest {

    private static final UUID EVENT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID SESSION_ID = UUID.fromString("10000000-0000-0000-0000-000000000003");
    private static final UUID BRANCH_ID = UUID.fromString("10000000-0000-0000-0000-000000000004");
    private static final UUID TURN_ID = UUID.fromString("10000000-0000-0000-0000-000000000005");
    private static final UUID TASK_ID = UUID.fromString("10000000-0000-0000-0000-000000000006");
    private static final UUID TOOL_ID = UUID.fromString("10000000-0000-0000-0000-000000000007");
    private static final UUID USER_ID = UUID.fromString("10000000-0000-0000-0000-000000000008");
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000009");
    private static final UUID PARENT_EXECUTION_ID = UUID.fromString("10000000-0000-0000-0000-000000000010");
    private static final UUID CHILD_RUN_ID = UUID.fromString("10000000-0000-0000-0000-000000000011");
    private static final UUID CHILD_EXECUTION_ID = UUID.fromString("10000000-0000-0000-0000-000000000012");

    private final AgentRuntimeAuditEventMapper mapper = new AgentRuntimeAuditEventMapper(
            new AuditTrustedContextResolver(new SecurityContextAccessor(""))
    );

    @Test
    void mapsRunStartToRequestedAndStartedWithoutRuntimePayload() {
        var events = mapper.map(row("RUN_STARTED", null, null, null, "RUNNING", null));

        assertThat(events).extracting(event -> event.draft().eventType())
                .containsExactly("agent.run.requested", "agent.run.started");
        assertThat(events).extracting(event -> event.draft().source().sequence())
                .containsExactly(0L, 1L);
        assertThat(events).allSatisfy(event -> {
            assertThat(event.trustedContext().actor().type()).isEqualTo(AuditActorType.AGENT);
            assertThat(event.trustedContext().initiator().type()).isEqualTo(AuditActorType.HUMAN);
            assertThat(event.trustedContext().initiator().id()).isEqualTo(USER_ID.toString());
            assertThat(event.trustedContext().scope().type()).isEqualTo(AuditScopeType.PROJECT);
            assertThat(event.draft().metadata()).containsOnlyKeys("agentLevel");
            assertThat(event.draft().toString()).doesNotContain("prompt", "answer", "rationale");
        });
    }

    @Test
    void mapsApprovedTerminalToRunApprovalAndSideEffectChain() {
        var events = mapper.map(row(
                "RUN_TERMINAL", TOOL_ID, "DELEGATE_TASK", null, "FAILED", "TOOL_FAILED"
        ));

        assertThat(events).extracting(event -> event.draft().eventType())
                .containsExactly(
                        "agent.run.failed",
                        "agent.approval.approved",
                        "agent.side_effect.failed"
                );
        assertThat(events).extracting(event -> event.draft().outcome())
                .containsExactly(AuditOutcome.FAILURE, AuditOutcome.SUCCESS, AuditOutcome.FAILURE);
        assertThat(events).extracting(event -> event.draft().source().sequence())
                .containsExactly(0L, 1L, 2L);
        assertThat(events).allSatisfy(event -> {
            assertThat(event.trustedContext().correlation().runId()).isEqualTo(RUN_ID);
            assertThat(event.trustedContext().correlation().toolCallId()).isEqualTo(TOOL_ID);
        });
    }

    @Test
    void mapsSchedulerInitiatedDelegationWithoutInventingHuman() {
        AgentRuntimeAuditProjectionRow source = new AgentRuntimeAuditProjectionRow(
                EVENT_ID, RUN_ID, SESSION_ID, BRANCH_ID, TURN_ID, TASK_ID, 2,
                "DECISION_PENDING", TOOL_ID, "DELEGATE_TASK", "test-case-generator",
                "SIDE_EFFECT", null, null, "AGENT", null,
                "INSTANCE", "orchestration", PARENT_EXECUTION_ID, RUN_ID,
                PARENT_EXECUTION_ID, CHILD_RUN_ID, CHILD_EXECUTION_ID, "RUNNING",
                Instant.parse("2026-07-16T12:00:00Z")
        );

        var event = mapper.map(source).getFirst();

        assertThat(event.draft().eventType()).isEqualTo("agent.delegation.started");
        assertThat(event.trustedContext().actor().id()).isEqualTo("test-case-generator");
        assertThat(event.trustedContext().parentActor().id()).isEqualTo("orchestration-runtime");
        assertThat(event.trustedContext().initiator().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(event.trustedContext().initiator().id()).isEqualTo("agent-runtime");
        assertThat(event.trustedContext().correlation().runId()).isEqualTo(CHILD_RUN_ID);
        assertThat(event.trustedContext().correlation().executionId()).isEqualTo(CHILD_EXECUTION_ID);
        assertThat(event.trustedContext().correlation().parentRunId()).isEqualTo(RUN_ID);
        assertThat(event.draft().metadata()).containsEntry(
                "parentExecutionId", PARENT_EXECUTION_ID.toString()
        );
    }

    @Test
    void doesNotTrustSecretLikeDecisionTargetAsAgentIdentity() {
        var event = mapper.map(row(
                "DECISION_PENDING", TOOL_ID, "CALL_AGENT",
                "authorization=Bearer-secret", null, null
        )).getFirst();

        assertThat(event.trustedContext().actor().id()).isEqualTo("orchestration-runtime");
        assertThat(event.draft().target().id()).isEqualTo("orchestration-runtime");
        assertThat(event.draft().toString()).doesNotContain("Bearer-secret");
    }

    @Test
    void refusesToInventDelegationCoordinatesWhenDurableChainIsIncomplete() {
        AgentRuntimeAuditProjectionRow source = new AgentRuntimeAuditProjectionRow(
                EVENT_ID, RUN_ID, SESSION_ID, BRANCH_ID, TURN_ID, TASK_ID, 2,
                "DECISION_PENDING", TOOL_ID, "DELEGATE_TASK", "test-case-generator",
                "READ_ONLY", null, null, "AGENT", USER_ID,
                "PROJECT", PROJECT_ID.toString(), PARENT_EXECUTION_ID, RUN_ID,
                PARENT_EXECUTION_ID, null, CHILD_EXECUTION_ID, "RUNNING",
                Instant.parse("2026-07-16T12:00:00Z")
        );

        assertThat(mapper.map(source)).isEmpty();

        AgentRuntimeAuditProjectionRow aliasedRunAndExecution = new AgentRuntimeAuditProjectionRow(
                EVENT_ID, RUN_ID, SESSION_ID, BRANCH_ID, TURN_ID, TASK_ID, 2,
                "DECISION_PENDING", TOOL_ID, "DELEGATE_TASK", "test-case-generator",
                "READ_ONLY", null, null, "AGENT", USER_ID,
                "PROJECT", PROJECT_ID.toString(), PARENT_EXECUTION_ID, RUN_ID,
                PARENT_EXECUTION_ID, CHILD_EXECUTION_ID, CHILD_EXECUTION_ID, "RUNNING",
                Instant.parse("2026-07-16T12:00:00Z")
        );
        assertThat(mapper.map(aliasedRunAndExecution)).isEmpty();
    }

    private AgentRuntimeAuditProjectionRow row(
            String eventType,
            UUID toolCallId,
            String decisionType,
            String decisionTarget,
            String outcome,
            String failureCode
    ) {
        return new AgentRuntimeAuditProjectionRow(
                EVENT_ID, RUN_ID, SESSION_ID, BRANCH_ID, TURN_ID, TASK_ID, 1,
                eventType, toolCallId, decisionType, decisionTarget, null,
                outcome, failureCode, "AGENT", USER_ID,
                "PROJECT", PROJECT_ID.toString(), PARENT_EXECUTION_ID, RUN_ID,
                PARENT_EXECUTION_ID, CHILD_RUN_ID, CHILD_EXECUTION_ID,
                outcome, Instant.parse("2026-07-16T12:00:00Z")
        );
    }
}
