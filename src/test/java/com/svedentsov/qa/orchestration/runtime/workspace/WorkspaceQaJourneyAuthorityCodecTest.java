package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantHashing;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceQaJourneyAuthorityCodecTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final WorkspaceQaJourneyAuthorityCodec codec =
            new WorkspaceQaJourneyAuthorityCodec(mapper);

    @Test
    void roundTripsExactContextAndRejectsAuthorityPlanTamper() throws Exception {
        StartRunRequest request = request();

        String json = codec.writeContext(request.verifiedContext());
        assertThat(codec.readContext(json)).isEqualTo(request.verifiedContext());

        String input = mapper.writeValueAsString(Map.of(
                "workspaceJourneyAuthority", codec.authorityMap(codec.authority(request))));
        String plan = mapper.writeValueAsString(Map.of("steps", List.of(
                Map.of("stepKey", "J1-1", "inputJson", input),
                Map.of("stepKey", "J1-2", "inputJson", input))));
        assertThat(codec.matchesPlan(request, plan)).isTrue();

        String tamperedInput = input.replace(
                request.verifiedContext().getFirst().artifactHash(), "9".repeat(64));
        String tamperedPlan = mapper.writeValueAsString(Map.of("steps", List.of(
                Map.of("stepKey", "J1-1", "inputJson", tamperedInput))));
        assertThat(codec.matchesPlan(request, tamperedPlan)).isFalse();
    }

    @Test
    void storedContextCannotDuplicateKindOrAliasArtifactIdentity() throws Exception {
        StartRunRequest request = request();
        String one = codec.writeContext(request.verifiedContext());
        String duplicate = "[" + one.substring(1, one.length() - 1) + ","
                + one.substring(1, one.length() - 1) + "]";

        assertThatThrownBy(() -> codec.readContext(duplicate))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_STORED_CONTEXT_REFERENCES_INVALID");
        VerifiedContext context = request.verifiedContext().getFirst();
        StartRunRequest aliased = new StartRunRequest(
                request.runId(), request.idempotencyKey(), request.scope(), request.binding(),
                request.orderedStepCodes(), List.of(new VerifiedContext(
                context.kind(), "not-an-artifact-id", context.artifactType(),
                context.schemaVersion(), context.artifactHash(), context.evidence())),
                request.requestedAt());
        assertThatThrownBy(() -> codec.authority(aliased))
                .isInstanceOf(SecurityException.class)
                .hasMessage("QA_ASSISTANT_CONTEXT_ARTIFACT_ID_INVALID");
    }

    private StartRunRequest request() {
        AssistantScope scope = new AssistantScope(
                "tenant-a", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        List<String> steps = List.of("J1-1", "J1-2");
        RunBinding unsigned = new RunBinding(
                scope.scopeHash(), QaIntent.J1_REQUIREMENTS_TO_TESTS,
                "a".repeat(64), "b".repeat(64),
                QaAssistantHashing.stepSetHash(steps), "0".repeat(64));
        RunBinding binding = new RunBinding(
                unsigned.scopeHash(), unsigned.intent(), unsigned.planHash(),
                unsigned.approvalHash(), unsigned.stepSetHash(),
                QaAssistantHashing.bindingHash(unsigned));
        UUID artifactId = UUID.randomUUID();
        String artifactHash = "c".repeat(64);
        EvidenceRef evidence = new EvidenceRef(
                UUID.randomUUID(), scope.scopeHash(), EvidenceKind.CONTEXT,
                artifactHash, EvidenceIntegrity.VERIFIED,
                "workspace-evidence-receipt", "subject", Instant.parse("2026-07-12T10:00:00Z"));
        VerifiedContext context = new VerifiedContext(
                ContextKind.REQUIREMENT_SNAPSHOT, artifactId.toString(),
                "qa.context.requirement-snapshot", 1, artifactHash, evidence);
        return new StartRunRequest(
                UUID.randomUUID(), "j1-authority-exact", scope, binding,
                steps, List.of(context), Instant.parse("2026-07-12T10:01:00Z"));
    }
}
