package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataSchemaContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.PrivacyPolicyContext;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.J6LocalTestDataControl;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J6WorkspaceArtifactBoundaryTest {

    private static final String SHA = "a".repeat(64);
    private static final String OTHER_SHA = "b".repeat(64);

    @Test
    void supportRejectsInvalidDependenciesAmbiguousReferencesAndMalformedEnvelopes() throws Exception {
        WorkspaceJourneyContextArtifactReader reader = mock(WorkspaceJourneyContextArtifactReader.class);
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        J6LocalTestDataControl control = mock(J6LocalTestDataControl.class);
        TestDataHashing hashing = mock(TestDataHashing.class);
        assertThatThrownBy(() -> new J6WorkspaceArtifactSupport(null, store, control, null, hashing))
                .isInstanceOf(NullPointerException.class).hasMessage("contextReader");
        assertThatThrownBy(() -> new J6WorkspaceArtifactSupport(reader, null, control, null, hashing))
                .isInstanceOf(NullPointerException.class).hasMessage("artifactStore");
        assertThatThrownBy(() -> new J6WorkspaceArtifactSupport(reader, store, null, null, hashing))
                .isInstanceOf(NullPointerException.class).hasMessage("control");
        assertThatThrownBy(() -> new J6WorkspaceArtifactSupport(reader, store, control, null, null))
                .isInstanceOf(NullPointerException.class).hasMessage("hashing");
        J6WorkspaceArtifactSupport support = new J6WorkspaceArtifactSupport(
                reader, store, control, null, hashing);
        when(hashing.hashCanonical(Map.of("v", 1))).thenReturn(SHA);
        assertThat(support.hash(Map.of("v", 1))).isEqualTo(SHA);
        assertThat(support.control()).isSameAs(control);
        assertThat(support.hashing()).isSameAs(hashing);
        assertThatThrownBy(() -> support.artifacts(null, Map.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> support.artifacts("key", null)).isInstanceOf(NullPointerException.class);
        assertThat(support.artifacts("key", Map.of("v", 1))).containsOnlyKeys("key");
        assertThat(support.stableUuid("x", null)).isEqualTo(support.stableUuid("x", null));
        assertThat(support.stableUuid("x", null)).isNotEqualTo(support.stableUuid("y", null));

        Command command = mock(Command.class);
        when(command.runId()).thenReturn(UUID.randomUUID());
        assertThat(support.requester(command)).startsWith("workspace-j6-");
        when(command.authority()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> support.contexts(command).block())
                .isInstanceOf(SecurityException.class).hasMessage("J6_AUTHORITY_MISSING");
        Authority authority = mock(Authority.class);
        when(authority.contextReferences()).thenReturn(List.of());
        when(command.authority()).thenReturn(Optional.of(authority));
        assertThatThrownBy(() -> support.contexts(command).block())
                .isInstanceOf(SecurityException.class).hasMessage("J6_CONTEXT_REFERENCE_NOT_EXACT:DATA_SCHEMA");

        ParentArtifactSet parents = mock(ParentArtifactSet.class);
        when(parents.references()).thenReturn(List.of());
        when(command.parentArtifacts()).thenReturn(parents);
        assertThatThrownBy(() -> support.parent(command, "j6.plan", J6PlanArtifact.class).block())
                .isInstanceOf(SecurityException.class).hasMessage("J6_PARENT_ARTIFACT_NOT_EXACT:j6.plan");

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
                    .isInstanceOf(SecurityException.class).hasMessage("J6_PARENT_ARTIFACT_SHAPE_INVALID");
        }
        assertThatThrownBy(() -> invokeDecode(support, "{", "x", Map.class))
                .isInstanceOf(SecurityException.class).hasMessage("J6_PARENT_ARTIFACT_DECODING_FAILED");
        assertThat(invokeDecode(support,
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":\"ok\",\"value\":{\"a\":1}}",
                "x", Map.class)).containsEntry("a", 1);
    }

    @Test
    void verifiedContextsRequireEveryContextAndStrongArtifactHashes() {
        DataSchemaContext schema = mock(DataSchemaContext.class);
        PrivacyPolicyContext policy = mock(PrivacyPolicyContext.class);
        AllowedEnvironmentContext environment = mock(AllowedEnvironmentContext.class);
        assertThatThrownBy(() -> contexts(null, policy, environment, SHA, SHA, SHA, SHA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> contexts(schema, null, environment, SHA, SHA, SHA, SHA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> contexts(schema, policy, null, SHA, SHA, SHA, SHA))
                .isInstanceOf(NullPointerException.class);
        for (String[] hashes : List.of(
                new String[]{null, SHA, SHA, SHA}, new String[]{"x", SHA, SHA, SHA},
                new String[]{SHA, null, SHA, SHA}, new String[]{SHA, "x", SHA, SHA},
                new String[]{SHA, SHA, null, SHA}, new String[]{SHA, SHA, "x", SHA},
                new String[]{SHA, SHA, SHA, null}, new String[]{SHA, SHA, SHA, "x"})) {
            assertInvalid(() -> contexts(schema, policy, environment,
                    hashes[0], hashes[1], hashes[2], hashes[3]));
        }
        assertThat(contexts(schema, policy, environment, SHA, SHA, SHA, SHA).authorityHash())
                .isEqualTo(SHA);
    }

    @Test
    void artifactChainRejectsWrongSchemasAndCrossDocumentSubstitution() {
        TestDataPlan plan = mock(TestDataPlan.class);
        DataSchemaContext schema = mock(DataSchemaContext.class);
        AllowedEnvironmentContext environment = mock(AllowedEnvironmentContext.class);
        DocumentEnvelope envelope = mock(DocumentEnvelope.class);
        Scope scope = mock(Scope.class);
        UUID projectId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        when(plan.schemaHash()).thenReturn(SHA);
        when(plan.constraintsHash()).thenReturn(OTHER_SHA);
        when(schema.schemaHash()).thenReturn(SHA);
        when(schema.constraintsHash()).thenReturn(OTHER_SHA);
        when(plan.envelope()).thenReturn(envelope);
        when(envelope.scope()).thenReturn(scope);
        when(scope.projectId()).thenReturn(projectId);
        when(environment.projectId()).thenReturn(projectId);
        when(envelope.planId()).thenReturn(planId);

        assertInvalid(() -> planArtifact("wrong", plan, schema, environment, SHA));
        assertThatThrownBy(() -> planArtifact("j6-test-data-plan-v1", null, schema, environment, SHA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> planArtifact("j6-test-data-plan-v1", plan, null, environment, SHA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> planArtifact("j6-test-data-plan-v1", plan, schema, null, SHA))
                .isInstanceOf(NullPointerException.class);
        assertInvalid(() -> planArtifact("j6-test-data-plan-v1", plan, schema, environment, null));
        assertInvalid(() -> planArtifact("j6-test-data-plan-v1", plan, schema, environment, "x"));
        when(schema.schemaHash()).thenReturn(OTHER_SHA);
        assertInvalid(() -> planArtifact("j6-test-data-plan-v1", plan, schema, environment, SHA));
        when(schema.schemaHash()).thenReturn(SHA);
        when(schema.constraintsHash()).thenReturn(SHA);
        assertInvalid(() -> planArtifact("j6-test-data-plan-v1", plan, schema, environment, SHA));
        when(schema.constraintsHash()).thenReturn(OTHER_SHA);
        when(environment.projectId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> planArtifact("j6-test-data-plan-v1", plan, schema, environment, SHA));
        when(environment.projectId()).thenReturn(projectId);
        J6PlanArtifact planArtifact = planArtifact("j6-test-data-plan-v1", plan, schema, environment, SHA);

        ProvisionedDataset provision = mock(ProvisionedDataset.class);
        DocumentEnvelope provisionEnvelope = mock(DocumentEnvelope.class);
        when(provision.envelope()).thenReturn(provisionEnvelope);
        when(provisionEnvelope.planId()).thenReturn(planId);
        assertInvalid(() -> new J6ProvisionArtifact("wrong", planArtifact, provision));
        assertThatThrownBy(() -> new J6ProvisionArtifact("j6-provision-receipt-v1", null, provision))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6ProvisionArtifact("j6-provision-receipt-v1", planArtifact, null))
                .isInstanceOf(NullPointerException.class);
        when(provisionEnvelope.planId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> new J6ProvisionArtifact("j6-provision-receipt-v1", planArtifact, provision));
        when(provisionEnvelope.planId()).thenReturn(planId);
        J6ProvisionArtifact provisionArtifact = new J6ProvisionArtifact(
                "j6-provision-receipt-v1", planArtifact, provision);

        IssuedDataset issued = mock(IssuedDataset.class);
        UUID datasetId = UUID.randomUUID();
        when(provision.datasetId()).thenReturn(datasetId);
        when(issued.datasetId()).thenReturn(datasetId);
        assertInvalid(() -> new J6IssuedArtifact("wrong", provisionArtifact, issued));
        assertThatThrownBy(() -> new J6IssuedArtifact("j6-issuance-receipt-v1", null, issued))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6IssuedArtifact("j6-issuance-receipt-v1", provisionArtifact, null))
                .isInstanceOf(NullPointerException.class);
        when(issued.datasetId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> new J6IssuedArtifact("j6-issuance-receipt-v1", provisionArtifact, issued));
        when(issued.datasetId()).thenReturn(datasetId);
        J6IssuedArtifact issuedArtifact = new J6IssuedArtifact(
                "j6-issuance-receipt-v1", provisionArtifact, issued);
        assertThat(issuedArtifact.plan()).isSameAs(plan);
        assertThat(issuedArtifact.provision()).isSameAs(provision);

        CleanupRecord cleanup = mock(CleanupRecord.class);
        DocumentEnvelope cleanupEnvelope = mock(DocumentEnvelope.class);
        UUID documentId = UUID.randomUUID();
        when(cleanup.datasetId()).thenReturn(datasetId);
        when(cleanup.envelope()).thenReturn(cleanupEnvelope);
        when(cleanupEnvelope.documentId()).thenReturn(documentId);
        assertInvalid(() -> new J6CleanupArtifact("wrong", issuedArtifact, cleanup));
        assertThatThrownBy(() -> new J6CleanupArtifact("j6-cleanup-receipt-v1", null, cleanup))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6CleanupArtifact("j6-cleanup-receipt-v1", issuedArtifact, null))
                .isInstanceOf(NullPointerException.class);
        when(cleanup.datasetId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> new J6CleanupArtifact("j6-cleanup-receipt-v1", issuedArtifact, cleanup));
        when(cleanup.datasetId()).thenReturn(datasetId);
        J6CleanupArtifact cleanupArtifact = new J6CleanupArtifact(
                "j6-cleanup-receipt-v1", issuedArtifact, cleanup);
        assertThat(cleanupArtifact.plan()).isSameAs(plan);
        assertThat(cleanupArtifact.provision()).isSameAs(provision);
        assertThat(cleanupArtifact.issued()).isSameAs(issued);

        LifecycleDecision decision = mock(LifecycleDecision.class);
        when(decision.latestDocumentId()).thenReturn(documentId);
        assertInvalid(() -> new J6DecisionArtifact("wrong", cleanupArtifact, decision));
        assertThatThrownBy(() -> new J6DecisionArtifact("j6-lifecycle-decision-v1", null, decision))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6DecisionArtifact("j6-lifecycle-decision-v1", cleanupArtifact, null))
                .isInstanceOf(NullPointerException.class);
        when(decision.latestDocumentId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> new J6DecisionArtifact("j6-lifecycle-decision-v1", cleanupArtifact, decision));
        when(decision.latestDocumentId()).thenReturn(documentId);
        assertThat(new J6DecisionArtifact("j6-lifecycle-decision-v1", cleanupArtifact, decision).decision())
                .isSameAs(decision);
    }

    private J6VerifiedContexts contexts(DataSchemaContext schema, PrivacyPolicyContext policy,
                                        AllowedEnvironmentContext environment, String schemaHash,
                                        String policyHash, String environmentHash, String authorityHash) {
        return new J6VerifiedContexts(schema, policy, environment, schemaHash, policyHash,
                environmentHash, authorityHash);
    }

    private J6PlanArtifact planArtifact(String schemaVersion, TestDataPlan plan,
                                        DataSchemaContext schema, AllowedEnvironmentContext environment,
                                        String authorityHash) {
        return new J6PlanArtifact(schemaVersion, plan, schema, environment, authorityHash);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeDecode(J6WorkspaceArtifactSupport support, String json,
                               String artifactType, Class<T> type) throws Exception {
        Method decode = J6WorkspaceArtifactSupport.class.getDeclaredMethod(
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
