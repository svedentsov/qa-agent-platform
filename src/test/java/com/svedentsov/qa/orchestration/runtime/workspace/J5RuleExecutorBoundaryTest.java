package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AccessRule;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ApiEndpoint;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AuthoritativeSourceBundle;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.CodeSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.Criticality;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.OpenApiSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ResourceBoundary;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleCertainty;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.RuleEffect;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J5RuleExecutorBoundaryTest {
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final J5WorkspaceArtifactSupport support = new J5WorkspaceArtifactSupport(
        mock(WorkspaceJourneyContextArtifactReader.class),
        mock(WorkspaceExecutionArtifactStore.class), new ObjectMapper().findAndRegisterModules());
    private final J5RuleExecutor executor = new J5RuleExecutor(support);

    @Test
    void modelRejectsEachIndependentSourceBindingMismatch() {
        Fixture fixture = fixture();
        when(fixture.policy.openApiDocumentHash()).thenReturn(HASH_B);
        assertBindingRejected(fixture);

        fixture = fixture();
        when(fixture.policy.codeTreeHash()).thenReturn(HASH_A);
        assertBindingRejected(fixture);

        fixture = fixture();
        when(fixture.policy.observedAt()).thenReturn(NOW.plusSeconds(1));
        assertBindingRejected(fixture);
    }

    @Test
    void modelCoversEmptyReadyAndOverlappingOperationDenominators() {
        Fixture empty = fixture();
        invokeModelAllowingIntegrityFailure(empty);

        ApiEndpoint operation = endpoint("operation");
        Fixture missing = fixture();
        when(missing.openApi.endpoints()).thenReturn(List.of(operation));
        assertThatThrownBy(() -> model(missing))
            .isInstanceOf(RuntimeException.class)
            .hasMessageContaining("J5_ACCESS_POLICY_OPERATION_DENOMINATOR_INVALID");

        Fixture ready = fixture();
        J5PolicyRuleContext rule = rule(RuleCertainty.HYPOTHESIS, EvidenceKind.RULE_INFERENCE, HASH_A);
        when(ready.openApi.endpoints()).thenReturn(List.of(operation));
        when(ready.policy.rules()).thenReturn(List.of(rule));
        invokeModelAllowingIntegrityFailure(ready);

        Fixture overlap = fixture();
        when(overlap.openApi.endpoints()).thenReturn(List.of(operation));
        when(overlap.policy.rules()).thenReturn(List.of(rule));
        when(overlap.policy.unknownOperationIds()).thenReturn(List.of("operation"));
        assertThatThrownBy(() -> model(overlap))
            .isInstanceOf(RuntimeException.class)
            .hasMessageContaining("J5_ACCESS_POLICY_OPERATION_DENOMINATOR_INVALID");
    }

    @Test
    void ruleRejectsEveryInvalidCertaintyEvidenceCombinationAndCodeBinding() {
        Fixture fixture = fixture();
        assertRuleRejected(fixture, rule(RuleCertainty.CONFIRMED, EvidenceKind.RULE_INFERENCE, HASH_A),
            "J5_ACCESS_RULE_CERTAINTY_EVIDENCE_INVALID");
        assertRuleRejected(fixture, rule(RuleCertainty.HYPOTHESIS, EvidenceKind.CODE_RULE, HASH_B),
            "J5_ACCESS_RULE_CERTAINTY_EVIDENCE_INVALID");
        assertRuleRejected(fixture, rule(RuleCertainty.CONFIRMED, EvidenceKind.OPENAPI_SOURCE, HASH_A),
            "J5_ACCESS_RULE_CERTAINTY_EVIDENCE_INVALID");
        assertRuleRejected(fixture, rule(RuleCertainty.CONFIRMED, EvidenceKind.CODE_RULE, HASH_A),
            "J5_CODE_RULE_EVIDENCE_BINDING_INVALID");

        AccessRule inferred = invokeRule(fixture,
            rule(RuleCertainty.HYPOTHESIS, EvidenceKind.RULE_INFERENCE, HASH_A));
        assertThat(inferred.evidence().getFirst().integrity().name()).isEqualTo("UNVERIFIED");
        AccessRule policy = invokeRule(fixture,
            rule(RuleCertainty.CONFIRMED, EvidenceKind.POLICY_RULE, HASH_A));
        assertThat(policy.evidence().getFirst().integrity().name()).isEqualTo("VERIFIED");
        AccessRule code = invokeRule(fixture,
            rule(RuleCertainty.CONFIRMED, EvidenceKind.CODE_RULE, HASH_B));
        assertThat(code.evidence().getFirst().integrity().name()).isEqualTo("VERIFIED");
    }

    @Test
    void latestSelectsEitherSideOfTheTimeBoundary() {
        assertThat(latest(NOW.plusSeconds(1), NOW)).isEqualTo(NOW.plusSeconds(1));
        assertThat(latest(NOW, NOW.plusSeconds(1))).isEqualTo(NOW.plusSeconds(1));
    }

    private void assertBindingRejected(Fixture fixture) {
        assertThatThrownBy(() -> model(fixture))
            .isInstanceOf(RuntimeException.class)
            .hasMessageContaining("J5_ACCESS_POLICY_SOURCE_BINDING_INVALID");
    }

    private void assertRuleRejected(Fixture fixture, J5PolicyRuleContext rule, String code) {
        assertThatThrownBy(() -> invokeRule(fixture, rule))
            .isInstanceOf(RuntimeException.class).hasMessageContaining(code);
    }

    private void invokeModelAllowingIntegrityFailure(Fixture fixture) {
        try {
            model(fixture);
        } catch (RuntimeException error) {
            assertThat(error.getMessage())
                .doesNotContain("J5_ACCESS_POLICY_SOURCE_BINDING_INVALID")
                .doesNotContain("J5_ACCESS_POLICY_OPERATION_DENOMINATOR_INVALID");
        }
    }

    private Object model(Fixture fixture) {
        return invoke("model", new Class<?>[]{J5SourceArtifact.class, J5ContextValue.class},
            fixture.source, fixture.context);
    }

    private AccessRule invokeRule(Fixture fixture, J5PolicyRuleContext rule) {
        return (AccessRule) invoke("rule",
            new Class<?>[]{AuthoritativeSourceBundle.class, ContextReference.class, J5PolicyRuleContext.class},
            fixture.sources, fixture.reference, rule);
    }

    private Instant latest(Instant left, Instant right) {
        return (Instant) invoke("latest", new Class<?>[]{Instant.class, Instant.class}, left, right);
    }

    private Fixture fixture() {
        J5SourceArtifact source = mock(J5SourceArtifact.class);
        @SuppressWarnings("unchecked")
        J5ContextValue<J5AccessPolicyContext> context = mock(J5ContextValue.class);
        J5AccessPolicyContext policy = mock(J5AccessPolicyContext.class);
        ContextReference reference = mock(ContextReference.class);
        AuthoritativeSourceBundle sources = mock(AuthoritativeSourceBundle.class);
        OpenApiSnapshot openApi = mock(OpenApiSnapshot.class);
        CodeSnapshot code = mock(CodeSnapshot.class);
        DataScope scope = new DataScope("tenant", "project", UUID.randomUUID());

        when(source.sources()).thenReturn(sources);
        when(context.value()).thenReturn(policy);
        when(context.reference()).thenReturn(reference);
        when(reference.evidenceId()).thenReturn(UUID.randomUUID());
        when(reference.verifiedAt()).thenReturn(NOW);
        when(sources.openApi()).thenReturn(openApi);
        when(sources.code()).thenReturn(code);
        when(sources.scope()).thenReturn(scope);
        when(sources.bundleHash()).thenReturn(HASH_A);
        when(sources.fetchedAt()).thenReturn(NOW.minusSeconds(1));
        when(openApi.documentHash()).thenReturn(HASH_A);
        when(openApi.endpoints()).thenReturn(List.of());
        when(code.treeHash()).thenReturn(HASH_B);
        when(policy.openApiDocumentHash()).thenReturn(HASH_A);
        when(policy.codeTreeHash()).thenReturn(HASH_B);
        when(policy.observedAt()).thenReturn(NOW);
        when(policy.rules()).thenReturn(List.of());
        when(policy.unknownOperationIds()).thenReturn(List.of());
        return new Fixture(source, context, policy, reference, sources, openApi);
    }

    private ApiEndpoint endpoint(String operationId) {
        ApiEndpoint endpoint = mock(ApiEndpoint.class);
        when(endpoint.operationId()).thenReturn(operationId);
        return endpoint;
    }

    private J5PolicyRuleContext rule(
        RuleCertainty certainty, EvidenceKind evidenceKind, String contentHash
    ) {
        J5PolicyRuleContext rule = mock(J5PolicyRuleContext.class);
        when(rule.ruleId()).thenReturn("rule");
        when(rule.operationId()).thenReturn("operation");
        when(rule.effect()).thenReturn(RuleEffect.ALLOW);
        when(rule.principal()).thenReturn("principal");
        when(rule.resourceBoundary()).thenReturn(ResourceBoundary.OWN_RESOURCE);
        when(rule.certainty()).thenReturn(certainty);
        when(rule.criticality()).thenReturn(Criticality.HIGH);
        when(rule.evidenceKind()).thenReturn(evidenceKind);
        when(rule.evidenceContentHash()).thenReturn(contentHash);
        return rule;
    }

    private Object invoke(String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = J5RuleExecutor.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(executor, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private record Fixture(
        J5SourceArtifact source,
        J5ContextValue<J5AccessPolicyContext> context,
        J5AccessPolicyContext policy,
        ContextReference reference,
        AuthoritativeSourceBundle sources,
        OpenApiSnapshot openApi
    ) {
    }
}
