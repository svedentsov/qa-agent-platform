package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ActionRisk;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantPlan;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.DangerousRunApprovalClaim;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.EvidenceIntegrity;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.EvidenceKind;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.NO_HASH;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.PlanStatus;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.PlanStep;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.QaIntent;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.StepEffect;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QaAssistantApprovalWorkflowTest {

    private static final String PLAN_HASH = "a".repeat(64);
    private static final String OBJECTIVE_HASH = "b".repeat(64);
    private static final Instant REQUESTED_AT = Instant.parse("2026-07-12T10:00:00Z");
    private static final Instant DECIDED_AT = REQUESTED_AT.plusSeconds(30);
    private static final Instant EXPIRES_AT = REQUESTED_AT.plusSeconds(300);

    @Mock private DatabaseClient databaseClient;
    @Mock private SecurityContextAccessor securityContextAccessor;
    @Mock private Row row;
    @Mock private RowMetadata metadata;

    @Test
    void verifiesOnlyApprovedUnexpiredDangerousPlanWithExactReceipt() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();
        stubLoadedRow(approvalRow(scope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42"));

        StepVerifier.create(workflow().verify(
                        scope,
                        plan(scope, ActionRisk.DANGEROUS),
                        new DangerousRunApprovalClaim(approvalId, "receipt-42")))
                .assertNext(verified -> {
                    assertThat(verified.approvalId()).isEqualTo(approvalId);
                    assertThat(verified.scopeHash()).isEqualTo(scope.scopeHash());
                    assertThat(verified.planHash()).isEqualTo(PLAN_HASH);
                    assertThat(verified.actorId()).isEqualTo("qa-lead");
                    assertThat(verified.approvedAt()).isEqualTo(DECIDED_AT);
                    assertThat(verified.evidence().kind()).isEqualTo(EvidenceKind.APPROVAL);
                    assertThat(verified.evidence().integrity()).isEqualTo(EvidenceIntegrity.VERIFIED);
                    assertThat(verified.approvalHash()).isNotEqualTo(NO_HASH);
                })
                .verifyComplete();
    }

    @Test
    void verificationFailsClosedForPendingExpiredOrWrongPlanApproval() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();

        stubLoadedRow(approvalRow(scope, approvalId, decisionId, null, DECIDED_AT, EXPIRES_AT, "receipt-42"));
        StepVerifier.create(workflow().verify(
                        scope, plan(scope, ActionRisk.DANGEROUS),
                        new DangerousRunApprovalClaim(approvalId, "receipt-42")))
                .verifyComplete();

        stubLoadedRow(approvalRow(scope, approvalId, decisionId, "APPROVED", DECIDED_AT, REQUESTED_AT, "receipt-42"));
        StepVerifier.create(workflow().verify(
                        scope, plan(scope, ActionRisk.DANGEROUS),
                        new DangerousRunApprovalClaim(approvalId, "receipt-42")))
                .verifyComplete();

        stubLoadedRow(approvalRow(scope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42"));
        StepVerifier.create(workflow().verify(
                        scope, plan(scope, ActionRisk.READ_ONLY),
                        new DangerousRunApprovalClaim(approvalId, "receipt-42")))
                .verifyComplete();
        StepVerifier.create(workflow().verify(
                        scope, plan(scope, ActionRisk.DANGEROUS),
                        new DangerousRunApprovalClaim(approvalId, "another-receipt")))
                .verifyComplete();
    }

    @Test
    void findRejectsRowsWithBrokenScopeHashOrMissingRequiredColumns() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        Map<String, Object> brokenHash = approvalRow(
                scope, UUID.randomUUID(), UUID.randomUUID(), "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42"
        );
        brokenHash.put("scope_hash", "f".repeat(64));
        stubLoadedRow(brokenHash);

        assertThatThrownBy(() -> workflow().find((UUID) brokenHash.get("approval_id")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SCOPE_HASH_INVALID");

        Map<String, Object> missing = approvalRow(
                scope, UUID.randomUUID(), UUID.randomUUID(), "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42"
        );
        missing.remove("requested_by");
        stubLoadedRow(missing);
        assertThatThrownBy(() -> workflow().find((UUID) missing.get("approval_id")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATABASE_VALUE_MISSING:requested_by");
    }

    @Test
    void requestAndDecisionRequireATrustedActorBeforeAccessingDatabase() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.empty());
        QaAssistantApprovalWorkflow workflow = workflow();

        StepVerifier.create(workflow.request(new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                        UUID.randomUUID(), scope, PLAN_HASH, "request-42")))
                .expectError(SecurityException.class)
                .verify();
        StepVerifier.create(workflow.decide(new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                        UUID.randomUUID(), UUID.randomUUID(), scope, PLAN_HASH,
                        QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED, "approved", "decision-42")))
                .expectError(SecurityException.class)
                .verify();
    }

    @Test
    void requestAcceptsOnlyTheExactTrustedActorAndIdempotentPayloadReturnedByDatabase() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        Map<String, Object> stored = approvalRow(
                scope, approvalId, UUID.randomUUID(), null, null, EXPIRES_AT, "receipt-42"
        );
        stored.put("requested_by", "qa-lead");
        stored.put("idempotency_key", "request-42");
        stubLoadedRow(stored);
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(trustedIdentity("qa-lead")));

        StepVerifier.create(workflow().request(new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                        approvalId, scope, PLAN_HASH, "request-42")))
                .assertNext(view -> {
                    assertThat(view.approvalId()).isEqualTo(approvalId);
                    assertThat(view.requestedBy()).isEqualTo("qa-lead");
                    assertThat(view.status()).isEqualTo(QaAssistantApprovalWorkflow.ApprovalStatus.PENDING);
                })
                .verifyComplete();

        stored.put("requested_by", "another-actor");
        stubLoadedRow(stored);
        StepVerifier.create(workflow().request(new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                        approvalId, scope, PLAN_HASH, "request-42")))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("REQUEST_REPLAY_MISMATCH"))
                .verify();
    }

    @Test
    void decisionRejectsAnyStoredScopeOrPlanMismatchBeforeWritingDecision() {
        AssistantScope storedScope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        stubLoadedRow(approvalRow(
                storedScope, approvalId, UUID.randomUUID(), null, null, EXPIRES_AT, "receipt-42"
        ));
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(trustedIdentity("qa-lead")));

        AssistantScope otherScope = new AssistantScope(
                "tenant-other", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        StepVerifier.create(workflow().decide(new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                        UUID.randomUUID(), approvalId, otherScope, PLAN_HASH,
                        QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED, "approved", "decision-42")))
                .expectErrorMatches(error -> error instanceof SecurityException
                        && error.getMessage().contains("SCOPE_MISMATCH"))
                .verify();

        StepVerifier.create(workflow().decide(new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                        UUID.randomUUID(), approvalId, storedScope, "d".repeat(64),
                        QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED, "approved", "decision-43")))
                .expectErrorMatches(error -> error instanceof SecurityException
                        && error.getMessage().contains("SCOPE_MISMATCH"))
                .verify();
    }

    @Test
    void commandValuesRejectInvalidHashesAndBlankOrOversizedText() {
        AssistantScope scope = QaAssistantTestFixtures.scope();

        assertThatThrownBy(() -> new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                null, scope, PLAN_HASH, "request"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                UUID.randomUUID(), scope, "not-a-hash", "request"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                UUID.randomUUID(), UUID.randomUUID(), scope, PLAN_HASH,
                QaAssistantApprovalWorkflow.ApprovalDecision.REJECTED, " ", "decision"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                UUID.randomUUID(), UUID.randomUUID(), scope, PLAN_HASH,
                QaAssistantApprovalWorkflow.ApprovalDecision.REJECTED, "reason", "x".repeat(161)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requestRejectsEveryPersistedReplayCoordinateMismatch() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        Map<String, Object> expected = approvalRow(
                scope, approvalId, UUID.randomUUID(), null, null, EXPIRES_AT, "receipt-42");
        expected.put("requested_by", "qa-lead");
        expected.put("idempotency_key", "request-42");
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(trustedIdentity("qa-lead")));

        Map<String, Object> replacements = Map.of(
                "approval_id", UUID.randomUUID(),
                "workspace_id", UUID.randomUUID(),
                "tenant_id", "another-tenant",
                "project_id", UUID.randomUUID(),
                "session_id", UUID.randomUUID(),
                "scope_hash", "c".repeat(64),
                "plan_hash", "d".repeat(64),
                "idempotency_key", "another-request"
        );
        for (Map.Entry<String, Object> replacement : replacements.entrySet()) {
            Map<String, Object> stored = new HashMap<>(expected);
            stored.put(replacement.getKey(), replacement.getValue());
            stubLoadedRow(stored);

            StepVerifier.create(workflow().request(new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                            approvalId, scope, PLAN_HASH, "request-42")))
                    .expectErrorMatches(error -> error instanceof IllegalStateException
                            && error.getMessage().contains("REQUEST_REPLAY_MISMATCH"))
                    .verify();
        }
    }

    @Test
    void decisionPersistsReasonHashAndReturnsApprovedView() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();
        stubLoadedRow(approvalRow(
                scope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42"));
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(trustedIdentity("qa-lead")));

        StepVerifier.create(workflow().decide(new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                        decisionId, approvalId, scope, PLAN_HASH,
                        QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED,
                        "approved for execution", "decision-42")))
                .assertNext(view -> {
                    assertThat(view.status()).isEqualTo(QaAssistantApprovalWorkflow.ApprovalStatus.APPROVED);
                    assertThat(view.decisionId()).contains(decisionId);
                })
                .verifyComplete();
    }

    @Test
    void verificationRejectsEveryIndependentIntegrityCondition() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();
        DangerousRunApprovalClaim claim = new DangerousRunApprovalClaim(approvalId, "receipt-42");

        Map<String, Object> row = approvalRow(
                scope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42");
        stubLoadedRow(row);
        AssistantPlan notReady = mock(AssistantPlan.class);
        when(notReady.risk()).thenReturn(ActionRisk.DANGEROUS);
        when(notReady.status()).thenReturn(PlanStatus.NEEDS_CLARIFICATION);
        assertNotVerified(scope, notReady, claim);

        AssistantScope anotherScope = new AssistantScope(
                "tenant-other", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        stubLoadedRow(approvalRow(
                anotherScope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42"));
        assertNotVerified(scope, plan(scope, ActionRisk.DANGEROUS), claim);

        row = approvalRow(scope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42");
        row.put("plan_hash", "d".repeat(64));
        stubLoadedRow(row);
        assertNotVerified(scope, plan(scope, ActionRisk.DANGEROUS), claim);

        for (String missing : List.of("decision_id", "decided_by", "decided_at")) {
            row = approvalRow(scope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42");
            row.put(missing, null);
            stubLoadedRow(row);
            assertNotVerified(scope, plan(scope, ActionRisk.DANGEROUS), claim);
        }

        row = approvalRow(scope, approvalId, decisionId, "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42");
        row.put("database_now", EXPIRES_AT);
        stubLoadedRow(row);
        assertNotVerified(scope, plan(scope, ActionRisk.DANGEROUS), claim);
    }

    @Test
    void trustedActorFallsBackToUsernameAndRejectsBlankIdentity() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        Map<String, Object> stored = approvalRow(
                scope, approvalId, UUID.randomUUID(), null, null, EXPIRES_AT, "receipt-42");
        stored.put("requested_by", "username-only");
        stored.put("idempotency_key", "request-42");
        stubLoadedRow(stored);
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        " username-only ", null, List.of(), List.of(), List.of(), List.of())));

        StepVerifier.create(workflow().request(new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                        approvalId, scope, PLAN_HASH, "request-42")))
                .expectNextCount(1)
                .verifyComplete();

        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                RequestIdentity.authenticated(null, null, List.of(), List.of(), List.of(), List.of())));
        StepVerifier.create(workflow().request(new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                        approvalId, scope, PLAN_HASH, "request-42")))
                .expectError(SecurityException.class)
                .verify();
    }

    @Test
    void publicBoundariesRejectNullArgumentsAndNormalizeValidText() {
        AssistantScope scope = QaAssistantTestFixtures.scope();

        assertThatThrownBy(() -> workflow().request(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> workflow().decide(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> workflow().find(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> workflow().verify(null, plan(scope, ActionRisk.DANGEROUS),
                new DangerousRunApprovalClaim(UUID.randomUUID(), "receipt")))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> workflow().verify(scope, null,
                new DangerousRunApprovalClaim(UUID.randomUUID(), "receipt")))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> workflow().verify(scope, plan(scope, ActionRisk.DANGEROUS), null))
                .isInstanceOf(NullPointerException.class);

        QaAssistantApprovalWorkflow.ApprovalRequestCommand command =
                new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                        UUID.randomUUID(), scope, " " + PLAN_HASH + " ", " request ");
        assertThat(command.planHash()).isEqualTo(PLAN_HASH);
        assertThat(command.idempotencyKey()).isEqualTo("request");

        assertThatThrownBy(() -> new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                UUID.randomUUID(), scope, null, "request"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                UUID.randomUUID(), UUID.randomUUID(), scope, PLAN_HASH,
                QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED, null, "decision"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void blankUserIdFallsBackToCanonicalUsername() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        Map<String, Object> stored = approvalRow(
                scope, approvalId, UUID.randomUUID(), null, null, EXPIRES_AT, "receipt-42");
        stored.put("requested_by", "fallback-user");
        stored.put("idempotency_key", "request-42");
        stubLoadedRow(stored);
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                new RequestIdentity(
                        " fallback-user ", " ", List.of(), List.of(), List.of(), List.of(),
                        RequestIdentity.TrustLevel.SERVER_FIXED)));

        StepVerifier.create(workflow().request(new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                        approvalId, scope, PLAN_HASH, "request-42")))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void verificationRejectsPlanWhoseScopeHashDiffersFromRequestedScope() {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        UUID approvalId = UUID.randomUUID();
        stubLoadedRow(approvalRow(
                scope, approvalId, UUID.randomUUID(), "APPROVED", DECIDED_AT, EXPIRES_AT, "receipt-42"));
        AssistantPlan mismatched = mock(AssistantPlan.class);
        when(mismatched.risk()).thenReturn(ActionRisk.DANGEROUS);
        when(mismatched.status()).thenReturn(PlanStatus.READY);
        when(mismatched.scopeHash()).thenReturn("f".repeat(64));

        assertNotVerified(scope, mismatched, new DangerousRunApprovalClaim(approvalId, "receipt-42"));
    }

    private void assertNotVerified(
            AssistantScope scope,
            AssistantPlan plan,
            DangerousRunApprovalClaim claim
    ) {
        StepVerifier.create(workflow().verify(scope, plan, claim)).verifyComplete();
    }

    private QaAssistantApprovalWorkflow workflow() {
        return new QaAssistantApprovalWorkflow(databaseClient, securityContextAccessor);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void stubLoadedRow(Map<String, Object> values) {
        DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        when(databaseClient.sql(anyString())).thenReturn(spec);
        when(spec.bind(anyString(), any())).thenReturn(spec);
        when(row.get(anyString(), any())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
        when(spec.map(any(BiFunction.class))).thenAnswer(invocation -> {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            Object mapped = mapper.apply(row, metadata);
            RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
            when(rows.one()).thenReturn(Mono.just(mapped));
            return rows;
        });
    }

    private static Map<String, Object> approvalRow(
            AssistantScope scope,
            UUID approvalId,
            UUID decisionId,
            String decision,
            Instant decidedAt,
            Instant expiresAt,
            String receipt
    ) {
        Map<String, Object> row = new HashMap<>();
        row.put("approval_id", approvalId);
        row.put("workspace_id", scope.workspaceId());
        row.put("tenant_id", scope.tenantId());
        row.put("project_id", scope.projectId());
        row.put("session_id", scope.sessionId());
        row.put("scope_hash", scope.scopeHash());
        row.put("plan_hash", PLAN_HASH);
        row.put("requested_by", "requester");
        row.put("idempotency_key", "request-42");
        row.put("requested_at", REQUESTED_AT);
        row.put("expires_at", expiresAt);
        row.put("decision", decision);
        row.put("decision_id", decision == null ? null : decisionId);
        row.put("decided_by", decision == null ? null : "qa-lead");
        row.put("decided_at", decision == null ? null : decidedAt);
        row.put("decision_hash", receipt);
        row.put("database_now", REQUESTED_AT.plusSeconds(60));
        return row;
    }

    private static AssistantPlan plan(AssistantScope scope, ActionRisk risk) {
        return new AssistantPlan(
                UUID.randomUUID(),
                scope.scopeHash(),
                QaIntent.J1_REQUIREMENTS_TO_TESTS,
                "Requirements to tests",
                "Generate reviewed test ideas",
                OBJECTIVE_HASH,
                PlanStatus.READY,
                risk,
                List.of(),
                List.of(),
                List.of(),
                List.of(new PlanStep(
                        "generate", "Generate", "Create a reviewable artifact", StepEffect.EXTERNAL_CHANGE,
                        true, List.of(), "c".repeat(64)
                )),
                REQUESTED_AT,
                PLAN_HASH
        );
    }

    private static RequestIdentity trustedIdentity(String actor) {
        return RequestIdentity.authenticated(
                actor, actor, List.of(), List.of("ORCHESTRATION_APPROVE"), List.of(), List.of()
        );
    }
}
