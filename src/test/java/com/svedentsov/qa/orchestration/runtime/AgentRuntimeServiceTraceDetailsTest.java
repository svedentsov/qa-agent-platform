package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeServiceTraceDetailsTest {

    @Test
    void exportsTokenBudgetFallbackDetails() {
        AgentRuntimeBudget budget = new AgentRuntimeBudget(
                3,
                2,
                30,
                1,
                100,
                "local",
                "runtime-model",
                "usd",
                0.0,
                0.0,
                0.0
        );

        Map<String, Object> details = AgentRuntimeBudgetFallbackDetails.exceeded(budget).toMap();

        assertThat(details)
                .containsEntry("budgetExhausted", true)
                .containsEntry("tokenBudgetExceeded", true)
                .containsKey("budget");
        Map<?, ?> budgetDetails = (Map<?, ?>) details.get("budget");
        assertThat(budgetDetails.get("maxEstimatedTokens")).isEqualTo(1);
        assertThat(budgetDetails.get("estimatedInputTokens")).isEqualTo(100);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutable(budgetDetails).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsProjectInstructionBoundaryDetails() {
        AgentProjectInstructionBoundaryService.ProjectInstructionBoundary boundary =
                new AgentProjectInstructionBoundaryService.ProjectInstructionBoundary(
                        "C:/workspace/app/src",
                        "C:/workspace/app",
                        true,
                        List.of(AgentProjectInstructionBoundaryService.ProjectInstruction.accepted(
                                "C:/workspace/app/AGENTS.md",
                                "C:/workspace/app",
                                120
                        )),
                        List.of(AgentProjectInstructionBoundaryService.ProjectInstruction.rejected(
                                "C:/workspace/app/docs/AGENTS.md",
                                "C:/workspace/app",
                                "prompt-injection-ignore-previous"
                        ))
                );

        Map<String, Object> details = AgentProjectInstructionBoundaryTraceDetails.from(boundary).toMap();

        assertThat(details)
                .containsEntry("trustedRoot", "C:/workspace/app")
                .containsEntry("gitRootFound", true)
                .containsEntry("acceptedCount", 1)
                .containsEntry("rejectedCount", 1)
                .containsEntry("hasBlockedInstructions", true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsProjectInstructionBoundaryTrustedRootBeforeExportingDetails() {
        AgentProjectInstructionBoundaryService.ProjectInstructionBoundary boundary =
                new AgentProjectInstructionBoundaryService.ProjectInstructionBoundary(
                        "C:/workspace/app/src",
                        "https://user:password@example.test/repo?token=TOKEN_BOUNDARY",
                        true,
                        List.of(),
                        List.of()
                );

        Map<String, Object> details = AgentProjectInstructionBoundaryTraceDetails.from(boundary).toMap();

        assertThat(details.get("trustedRoot").toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("password", "TOKEN_BOUNDARY");
    }

    @Test
    void exportsRuntimeStartDetailsWithOptionalSections() {
        UUID taskId = UUID.randomUUID();
        AgentRuntimeBudget budget = new AgentRuntimeBudget(
                5,
                3,
                60,
                1_000,
                120,
                "local",
                "runtime-model",
                "usd",
                0.0,
                0.0,
                0.0
        );
        AgentContextReferences references = new AgentContextReferences(
                List.of(new AgentContextReference(
                        "ctxref-start",
                        AgentContextReferenceType.SESSION,
                        "tenant:test|project:test|session:test",
                        "session-1",
                        "session:session-1",
                        "hash-session",
                        "version-session",
                        "test",
                        "ALLOWED_REFERENCE_ONLY",
                        Map.of("rawContentIncluded", false)
                )),
                1,
                false,
                "reference-set-hash"
        );
        AgentVerificationEvidence evidence = new AgentVerificationEvidence(
                "evidence-start",
                AgentVerificationEvidenceStatus.NOT_RUN,
                "agent-turn",
                "session-1",
                "request",
                "reference-set-hash",
                "",
                "",
                List.of("ctxref-start"),
                Instant.now(),
                Instant.now()
        );

        Map<String, Object> details = AgentRuntimeStartTraceDetails.from(
                taskId,
                new com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog(
                        7,
                        CapabilityProfile.AGENT,
                        Instant.now(),
                        List.of(),
                        List.of()
                ),
                AgentRuntimePromptBoundaryPolicy.empty(),
                new AgentProjectInstructionBoundaryService.ProjectInstructionBoundary(
                        "C:/workspace/app/src",
                        "C:/workspace/app",
                        true,
                        List.of(),
                        List.of()
                ),
                budget,
                references,
                evidence
        ).toMap();

        assertThat(details)
                .containsEntry("taskId", taskId.toString())
                .containsEntry("catalogGeneration", 7L)
                .containsEntry("catalogProfile", "AGENT")
                .containsEntry("visibleCapabilities", 0)
                .containsEntry("deferrableCapabilities", 0)
                .containsKeys(
                        "toolsetFingerprint",
                        "toolsetSnapshot",
                        "promptBoundaryPolicy",
                        "projectInstructionBoundary",
                        "runtimeBudget",
                        "agentContextReferences",
                        "agentVerificationEvidence"
                );
        Map<?, ?> runtimeBudget = (Map<?, ?>) details.get("runtimeBudget");
        Map<?, ?> contextReferences = (Map<?, ?>) details.get("agentContextReferences");
        Map<?, ?> verificationEvidence = (Map<?, ?>) details.get("agentVerificationEvidence");
        assertThat(runtimeBudget.get("estimatedInputTokens")).isEqualTo(120);
        assertThat(contextReferences.get("referenceCount")).isEqualTo(1);
        assertThat(verificationEvidence.get("status")).isEqualTo("NOT_RUN");
        assertThat(verificationEvidence.get("rawEvidenceIncluded")).isEqualTo(false);
    }

    @Test
    void omitsAbsentOptionalRuntimeStartSections() {
        Map<String, Object> details = AgentRuntimeStartTraceDetails.from(
                null,
                null,
                null,
                null,
                null,
                null,
                null
        ).toMap();

        assertThat(details)
                .containsEntry("taskId", "")
                .containsEntry("catalogGeneration", 0L)
                .containsEntry("catalogProfile", "")
                .containsEntry("toolsetFingerprint", "")
                .containsEntry("visibleCapabilities", 0)
                .containsEntry("deferrableCapabilities", 0)
                .containsKey("toolsetSnapshot")
                .doesNotContainKeys(
                        "promptBoundaryPolicy",
                        "projectInstructionBoundary",
                        "runtimeBudget",
                        "agentContextReferences",
                        "agentVerificationEvidence"
                );
    }

    @Test
    void redactsRuntimeStartScalarAndNestedDetailsBeforeExportingMap() {
        Map<String, Object> details = new AgentRuntimeStartTraceDetails(
                "task token=TOKEN_START",
                3,
                "agent password=PASSWORD_PROFILE",
                "fingerprint api-key=TOKEN_FINGERPRINT",
                Map.of(
                        "authorization", "Bearer TOKEN_TOOLSET",
                        "nested", Map.of("rawPrompt", "prompt token=TOKEN_NESTED")
                ),
                1,
                1,
                Map.of("rawPrompt", "prompt token=TOKEN_POLICY"),
                Map.of("trustedRoot", "https://user:password@example.test/repo?token=TOKEN_ROOT"),
                Map.of("apiKey", "TOKEN_BUDGET"),
                Map.of("referenceSetHash", "hash token=TOKEN_REFERENCE"),
                Map.of("verificationHash", "Bearer TOKEN_EVIDENCE")
        ).toMap();

        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(
                        "TOKEN_START",
                        "PASSWORD_PROFILE",
                        "TOKEN_FINGERPRINT",
                        "TOKEN_TOOLSET",
                        "TOKEN_NESTED",
                        "TOKEN_POLICY",
                        "TOKEN_ROOT",
                        "TOKEN_BUDGET",
                        "TOKEN_REFERENCE",
                        "TOKEN_EVIDENCE"
                );
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> mutable(Map<?, ?> value) {
        return (Map<Object, Object>) value;
    }
}
