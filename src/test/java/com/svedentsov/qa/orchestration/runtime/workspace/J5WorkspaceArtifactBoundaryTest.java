package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J5WorkspaceArtifactBoundaryTest {

    private static final String SHA = "a".repeat(64);
    private static final String OTHER_SHA = "b".repeat(64);
    private static final Instant NOW = Instant.parse("2026-07-14T10:00:00Z");

    @Test
    void supportRejectsAmbiguousInputsAndMalformedParentEnvelopes() throws Exception {
        WorkspaceJourneyContextArtifactReader reader = mock(WorkspaceJourneyContextArtifactReader.class);
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        assertThatThrownBy(() -> new J5WorkspaceArtifactSupport(null, store, null))
                .isInstanceOf(NullPointerException.class).hasMessage("contextReader");
        assertThatThrownBy(() -> new J5WorkspaceArtifactSupport(reader, null, null))
                .isInstanceOf(NullPointerException.class).hasMessage("artifactStore");
        J5WorkspaceArtifactSupport support = new J5WorkspaceArtifactSupport(reader, store, null);

        assertThatThrownBy(() -> support.artifacts((Object[]) null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(support::artifacts).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.artifacts("one")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.artifacts("one", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> support.artifacts("one", Map.of("v", 1), "one", Map.of("v", 2)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("J5_ARTIFACT_DUPLICATED");
        assertThat(support.artifacts(null, Map.of("v", 1))).containsOnlyKeys("");
        assertThat(support.hash(Map.of("v", 1))).matches("[0-9a-f]{64}");
        assertThat(support.stableUuid("x", null)).isEqualTo(support.stableUuid("x", null));
        assertThat(support.stableUuid("x", null)).isNotEqualTo(support.stableUuid("y", null));

        Command command = mock(Command.class);
        when(command.authority()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> support.contextHash(command, "SECURITY").block())
                .isInstanceOf(SecurityException.class).hasMessage("J5_CONTEXT_AUTHORITY_MISSING");
        Authority authority = mock(Authority.class);
        when(authority.contextReferences()).thenReturn(List.of());
        when(command.authority()).thenReturn(Optional.of(authority));
        assertThatThrownBy(() -> support.contextHash(command, "SECURITY").block())
                .isInstanceOf(SecurityException.class).hasMessage("J5_CONTEXT_REFERENCE_NOT_EXACT:SECURITY");

        ParentArtifactSet parents = mock(ParentArtifactSet.class);
        when(parents.references()).thenReturn(List.of());
        when(command.parentArtifacts()).thenReturn(parents);
        assertThatThrownBy(() -> support.parentReference(command, "j5.source"))
                .isInstanceOf(SecurityException.class).hasMessage("J5_PARENT_ARTIFACT_NOT_EXACT:j5.source");
        assertThatThrownBy(() -> support.parent(command, "j5.source", J5SourceArtifact.class).block())
                .isInstanceOf(SecurityException.class).hasMessage("J5_PARENT_ARTIFACT_NOT_EXACT:j5.source");

        for (String json : List.of(
                "null", "[]", "{}",
                "{\"schemaVersion\":\"wrong\",\"artifactType\":\"x\",\"summary\":\"ok\",\"value\":{}}",
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"wrong\",\"summary\":\"ok\",\"value\":{}}",
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":1,\"value\":{}}",
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":\" \",\"value\":{}}",
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":\"ok\",\"value\":[]}",
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":\"ok\",\"value\":{},\"extra\":1}"
        )) {
            assertThatThrownBy(() -> invokeDecode(support, json, "x", Map.class))
                    .isInstanceOf(SecurityException.class).hasMessage("J5_PARENT_ARTIFACT_SHAPE_INVALID");
        }
        assertThatThrownBy(() -> invokeDecode(support, "{", "x", Map.class))
                .isInstanceOf(SecurityException.class).hasMessage("J5_PARENT_ARTIFACT_DECODING_FAILED");
        assertThat(invokeDecode(support,
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":\"ok\",\"value\":{\"a\":1}}",
                "x", Map.class)).containsEntry("a", 1);
    }

    @Test
    void openApiCodeAndPolicyContextsEnforceCardinalityUniquenessAndRequiredTypes() {
        J5OpenApiEndpointContext endpoint = endpoint();
        assertInvalid(() -> new J5OpenApiContext("wrong", "spec", "v1", SHA, List.of(endpoint), NOW));
        assertInvalid(() -> new J5OpenApiContext("qa-context-openapi-snapshot-v1", "spec", "v1", SHA, null, NOW));
        assertInvalid(() -> new J5OpenApiContext("qa-context-openapi-snapshot-v1", "spec", "v1", SHA,
                Collections.singletonList(null), NOW));
        assertInvalid(() -> new J5OpenApiContext("qa-context-openapi-snapshot-v1", "spec", "v1", SHA,
                Collections.nCopies(20_001, endpoint), NOW));
        assertThatThrownBy(() -> new J5OpenApiContext("qa-context-openapi-snapshot-v1", "spec", "v1", SHA,
                List.of(endpoint), null)).isInstanceOf(NullPointerException.class);
        assertThat(new J5OpenApiContext("qa-context-openapi-snapshot-v1", "spec", "v1", SHA,
                List.of(endpoint), NOW).endpoints()).containsExactly(endpoint);

        assertThatThrownBy(() -> new J5OpenApiEndpointContext("op", "/x", null,
                EndpointSensitivity.PUBLIC, "", SHA, null, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J5OpenApiEndpointContext("op", "/x", HttpMethod.GET,
                null, "", SHA, null, null)).isInstanceOf(NullPointerException.class);
        J5OpenApiEndpointContext normalized = new J5OpenApiEndpointContext("op", "/x", HttpMethod.GET,
                EndpointSensitivity.PUBLIC, "", SHA, null, null);
        assertThat(normalized.pathParameters()).isEmpty();
        assertThat(normalized.resourceIdentifierParameters()).isEmpty();

        CodeFile file = mock(CodeFile.class);
        assertInvalid(() -> new J5CodeContext("wrong", "repo", "a".repeat(40), SHA, List.of(file), NOW));
        assertInvalid(() -> new J5CodeContext("qa-context-code-snapshot-v1", "repo", "a".repeat(40), SHA, null, NOW));
        assertInvalid(() -> new J5CodeContext("qa-context-code-snapshot-v1", "repo", "a".repeat(40), SHA,
                Collections.singletonList(null), NOW));
        assertInvalid(() -> new J5CodeContext("qa-context-code-snapshot-v1", "repo", "a".repeat(40), SHA,
                Collections.nCopies(50_001, file), NOW));
        assertThatThrownBy(() -> new J5CodeContext("qa-context-code-snapshot-v1", "repo", "a".repeat(40), SHA,
                List.of(file), null)).isInstanceOf(NullPointerException.class);

        J5PolicyRuleContext rule = rule();
        assertInvalid(() -> new J5AccessPolicyContext("wrong", SHA, SHA, List.of(rule), List.of(), NOW));
        assertInvalid(() -> new J5AccessPolicyContext("qa-context-access-policy-v1", SHA, SHA,
                Collections.nCopies(50_001, rule), List.of(), NOW));
        assertInvalid(() -> new J5AccessPolicyContext("qa-context-access-policy-v1", SHA, SHA,
                Collections.singletonList(null), List.of(), NOW));
        assertInvalid(() -> new J5AccessPolicyContext("qa-context-access-policy-v1", SHA, SHA,
                List.of(), Collections.nCopies(20_001, "op"), NOW));
        assertInvalid(() -> new J5AccessPolicyContext("qa-context-access-policy-v1", SHA, SHA,
                List.of(rule, rule), List.of(), NOW));
        assertInvalid(() -> new J5AccessPolicyContext("qa-context-access-policy-v1", SHA, SHA,
                List.of(), List.of("op", "op"), NOW));
        J5AccessPolicyContext empty = new J5AccessPolicyContext("qa-context-access-policy-v1", SHA, SHA,
                null, null, NOW);
        assertThat(empty.rules()).isEmpty();
        assertThat(empty.unknownOperationIds()).isEmpty();
    }

    @Test
    void ruleAndArtifactRecordsRejectMissingTypesHashesAndCrossScopeSubstitution() {
        assertThatThrownBy(() -> rule(null, ResourceBoundary.NONE, RuleCertainty.CONFIRMED,
                Criticality.HIGH, EvidenceKind.CODE_RULE, SHA)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> rule(RuleEffect.ALLOW, null, RuleCertainty.CONFIRMED,
                Criticality.HIGH, EvidenceKind.CODE_RULE, SHA)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> rule(RuleEffect.ALLOW, ResourceBoundary.NONE, null,
                Criticality.HIGH, EvidenceKind.CODE_RULE, SHA)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> rule(RuleEffect.ALLOW, ResourceBoundary.NONE, RuleCertainty.CONFIRMED,
                null, EvidenceKind.CODE_RULE, SHA)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> rule(RuleEffect.ALLOW, ResourceBoundary.NONE, RuleCertainty.CONFIRMED,
                Criticality.HIGH, null, SHA)).isInstanceOf(NullPointerException.class);
        assertInvalid(() -> rule(RuleEffect.ALLOW, ResourceBoundary.NONE, RuleCertainty.CONFIRMED,
                Criticality.HIGH, EvidenceKind.CODE_RULE, null));
        assertInvalid(() -> rule(RuleEffect.ALLOW, ResourceBoundary.NONE, RuleCertainty.CONFIRMED,
                Criticality.HIGH, EvidenceKind.CODE_RULE, "x"));

        SourceRequest request = mock(SourceRequest.class);
        AuthoritativeSourceBundle sources = mock(AuthoritativeSourceBundle.class);
        DataScope scope = mock(DataScope.class);
        when(request.scope()).thenReturn(scope);
        when(sources.scope()).thenReturn(scope);
        assertInvalid(() -> new J5SourceArtifact("wrong", request, sources, SHA, SHA));
        assertThatThrownBy(() -> new J5SourceArtifact("j5-source-artifact-v1", null, sources, SHA, SHA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J5SourceArtifact("j5-source-artifact-v1", request, null, SHA, SHA))
                .isInstanceOf(NullPointerException.class);
        assertInvalid(() -> new J5SourceArtifact("j5-source-artifact-v1", request, sources, null, SHA));
        assertInvalid(() -> new J5SourceArtifact("j5-source-artifact-v1", request, sources, "x", SHA));
        assertInvalid(() -> new J5SourceArtifact("j5-source-artifact-v1", request, sources, SHA, null));
        assertInvalid(() -> new J5SourceArtifact("j5-source-artifact-v1", request, sources, SHA, "x"));
        DataScope otherScope = mock(DataScope.class);
        when(sources.scope()).thenReturn(otherScope);
        assertInvalid(() -> new J5SourceArtifact("j5-source-artifact-v1", request, sources, SHA, SHA));
        when(sources.scope()).thenReturn(scope);
        J5SourceArtifact source = new J5SourceArtifact("j5-source-artifact-v1", request, sources, SHA, SHA);

        AccessRuleModel model = mock(AccessRuleModel.class);
        assertInvalid(() -> new J5RuleArtifact("wrong", source, model, SHA));
        assertThatThrownBy(() -> new J5RuleArtifact("j5-rule-artifact-v1", null, model, SHA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J5RuleArtifact("j5-rule-artifact-v1", source, null, SHA))
                .isInstanceOf(NullPointerException.class);
        assertInvalid(() -> new J5RuleArtifact("j5-rule-artifact-v1", source, model, null));
        assertInvalid(() -> new J5RuleArtifact("j5-rule-artifact-v1", source, model, "x"));
    }

    @Test
    void generatedTestAndReceiptArtifactsBindReadyShapeAndExactReceipt() {
        assertThatThrownBy(() -> generatedCase(null, ScenarioKind.CONTRACT_RESPONSE_SCHEMA,
                ScenarioBasis.OPENAPI_CONTRACT, ActionRisk.SAFE_READ, ExpectedOutcome.SCHEMA_MATCH))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> generatedCase(HttpMethod.GET, null,
                ScenarioBasis.OPENAPI_CONTRACT, ActionRisk.SAFE_READ, ExpectedOutcome.SCHEMA_MATCH))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> generatedCase(HttpMethod.GET, ScenarioKind.CONTRACT_RESPONSE_SCHEMA,
                null, ActionRisk.SAFE_READ, ExpectedOutcome.SCHEMA_MATCH)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> generatedCase(HttpMethod.GET, ScenarioKind.CONTRACT_RESPONSE_SCHEMA,
                ScenarioBasis.OPENAPI_CONTRACT, null, ExpectedOutcome.SCHEMA_MATCH)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> generatedCase(HttpMethod.GET, ScenarioKind.CONTRACT_RESPONSE_SCHEMA,
                ScenarioBasis.OPENAPI_CONTRACT, ActionRisk.SAFE_READ, null)).isInstanceOf(NullPointerException.class);

        J5RuleArtifact rules = mock(J5RuleArtifact.class);
        SecurityTestPlan plan = mock(SecurityTestPlan.class);
        GeneratedTestBundle generated = mock(GeneratedTestBundle.class);
        J5GeneratedSecurityCase securityCase = generatedCase(HttpMethod.GET,
                ScenarioKind.CONTRACT_RESPONSE_SCHEMA, ScenarioBasis.OPENAPI_CONTRACT,
                ActionRisk.SAFE_READ, ExpectedOutcome.SCHEMA_MATCH);
        when(plan.status()).thenReturn(PlanStatus.READY);
        assertInvalid(() -> new J5TestArtifact("wrong", rules, plan, Optional.of(generated), List.of(securityCase)));
        assertThatThrownBy(() -> new J5TestArtifact("j5-test-artifact-v1", null, plan,
                Optional.of(generated), List.of(securityCase))).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J5TestArtifact("j5-test-artifact-v1", rules, null,
                Optional.of(generated), List.of(securityCase))).isInstanceOf(NullPointerException.class);
        assertInvalid(() -> new J5TestArtifact("j5-test-artifact-v1", rules, plan, null, null));
        assertInvalid(() -> new J5TestArtifact("j5-test-artifact-v1", rules, plan, Optional.of(generated), null));
        assertThat(new J5TestArtifact("j5-test-artifact-v1", rules, plan,
                Optional.of(generated), List.of(securityCase)).generated()).contains(generated);
        when(plan.status()).thenReturn(PlanStatus.NOT_EVALUATED);
        assertInvalid(() -> new J5TestArtifact("j5-test-artifact-v1", rules, plan,
                Optional.of(generated), List.of(securityCase)));
        assertThat(new J5TestArtifact("j5-test-artifact-v1", rules, plan, null, null).cases()).isEmpty();

        SecurityJourneySnapshot snapshot = mock(SecurityJourneySnapshot.class);
        VerifiedSecurityExecutionReceipt receipt = mock(VerifiedSecurityExecutionReceipt.class);
        when(snapshot.executionReceipt()).thenReturn(Optional.empty());
        assertInvalid(() -> new J5SandboxReceiptArtifact("wrong", snapshot, receipt));
        assertThatThrownBy(() -> new J5SandboxReceiptArtifact("j5-sandbox-receipt-v1", null, receipt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J5SandboxReceiptArtifact("j5-sandbox-receipt-v1", snapshot, null))
                .isInstanceOf(NullPointerException.class);
        assertInvalid(() -> new J5SandboxReceiptArtifact("j5-sandbox-receipt-v1", snapshot, receipt));
        when(snapshot.executionReceipt()).thenReturn(Optional.of(receipt));
        assertThat(new J5SandboxReceiptArtifact("j5-sandbox-receipt-v1", snapshot, receipt).receipt())
                .isSameAs(receipt);

        SecurityAssessment assessment = mock(SecurityAssessment.class);
        assertInvalid(() -> new J5FindingsArtifact("wrong", assessment));
        assertThatThrownBy(() -> new J5FindingsArtifact("j5-security-findings-v1", null))
                .isInstanceOf(NullPointerException.class);
        assertThat(new J5FindingsArtifact("j5-security-findings-v1", assessment).assessment())
                .isSameAs(assessment);
    }

    private J5OpenApiEndpointContext endpoint() {
        return new J5OpenApiEndpointContext("getOrder", "/orders/{id}", HttpMethod.GET,
                EndpointSensitivity.AUTHENTICATED, "", SHA, List.of("id"), List.of("id"));
    }

    private J5PolicyRuleContext rule() {
        return rule(RuleEffect.ALLOW, ResourceBoundary.OWN_RESOURCE, RuleCertainty.CONFIRMED,
                Criticality.HIGH, EvidenceKind.CODE_RULE, SHA);
    }

    private J5PolicyRuleContext rule(
            RuleEffect effect,
            ResourceBoundary boundary,
            RuleCertainty certainty,
            Criticality criticality,
            EvidenceKind evidenceKind,
            String evidenceHash
    ) {
        return new J5PolicyRuleContext("rule", "getOrder", effect, "ROLE_USER", boundary,
                certainty, criticality, evidenceKind, evidenceHash);
    }

    private J5GeneratedSecurityCase generatedCase(
            HttpMethod method,
            ScenarioKind kind,
            ScenarioBasis basis,
            ActionRisk risk,
            ExpectedOutcome expected
    ) {
        return new J5GeneratedSecurityCase("scenario", SHA, "getOrder", "/orders/{id}",
                method, kind, basis, risk, expected, SHA, "");
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeDecode(J5WorkspaceArtifactSupport support, String json,
                               String artifactType, Class<T> type) throws Exception {
        Method decode = J5WorkspaceArtifactSupport.class.getDeclaredMethod(
                "decodeParent", String.class, String.class, Class.class);
        decode.setAccessible(true);
        try {
            return (T) decode.invoke(support, json, artifactType, type);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception exception) throw exception;
            throw error;
        }
    }

    private void assertInvalid(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(RuntimeException.class);
    }
}
