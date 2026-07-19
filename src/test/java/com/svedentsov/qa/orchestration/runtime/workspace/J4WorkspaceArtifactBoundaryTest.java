package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.SanitizationStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.VerifiedHumanReview;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J4WorkspaceArtifactBoundaryTest {

    private static final String SHA = "a".repeat(64);
    private static final String OTHER_SHA = "b".repeat(64);
    private static final String REVISION = "c".repeat(40);
    private static final Instant NOW = Instant.parse("2026-07-14T10:00:00Z");

    @Test
    void supportRejectsInvalidDependenciesAndArtifactPairs() {
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        WorkspaceJourneyContextArtifactReader reader = mock(WorkspaceJourneyContextArtifactReader.class);

        assertThatThrownBy(() -> new J4WorkspaceArtifactSupport(null, reader, null))
                .isInstanceOf(NullPointerException.class).hasMessage("artifactStore");
        assertThatThrownBy(() -> new J4WorkspaceArtifactSupport(store, null, null))
                .isInstanceOf(NullPointerException.class).hasMessage("contextReader");

        J4WorkspaceArtifactSupport support = new J4WorkspaceArtifactSupport(store, reader, null);
        assertThatThrownBy(() -> support.artifacts((Object[]) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(support::artifacts).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.artifacts("one"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.artifacts("one", null))
                .isInstanceOf(NullPointerException.class).hasMessage("artifact value");
        assertThatThrownBy(() -> support.artifacts("one", Map.of("v", 1),
                        "one", Map.of("v", 2)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("J4 artifact duplicated");

        assertThat(support.artifacts(null, Map.of("v", 1)))
                .containsOnlyKeys("");
        assertThat(support.hash(Map.of("b", 2, "a", 1))).matches("[0-9a-f]{64}");
        assertThat(support.sanitized("safe").status()).isEqualTo(SanitizationStatus.CLEAN);
        assertThatThrownBy(() -> support.sanitized(null)).isInstanceOf(NullPointerException.class);
        assertThat(support.stableUuid("x", null)).isEqualTo(support.stableUuid("x", null));
        assertThat(support.stableUuid("x", null)).isNotEqualTo(support.stableUuid("y", null));
    }

    @Test
    void accessibilityDocumentRequiresTheExactFailClosedShapeAndBoundedCounts() {
        J4WorkspaceArtifactSupport support = support();
        Set<String> fields = Set.of("critical", "serious");
        String valid = """
                {"schemaVersion":"j4-sanitized-accessibility-v1",
                 "entries":[{"counts":{"critical":0,"serious":1000000}}]}
                """;
        assertThat(support.accessibilityCounts(valid.getBytes(StandardCharsets.UTF_8), fields))
                .containsEntry("critical", 0).containsEntry("serious", 1_000_000);

        List<String> malformed = List.of(
                "{}",
                "{\"schemaVersion\":\"wrong\",\"entries\":[{\"counts\":{\"critical\":0,\"serious\":1}}]}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":{}}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":[]}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":[{},{}]}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":[{\"counts\":[]} ]}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":[{\"counts\":{\"critical\":0}}]}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":[{\"counts\":{\"critical\":\"x\",\"serious\":1}}]}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":[{\"counts\":{\"critical\":-1,\"serious\":1}}]}",
                "{\"schemaVersion\":\"j4-sanitized-accessibility-v1\",\"entries\":[{\"counts\":{\"critical\":1000001,\"serious\":1}}]}"
        );
        malformed.forEach(json -> assertThatThrownBy(() -> support.accessibilityCounts(
                        json.getBytes(StandardCharsets.UTF_8), fields))
                .isInstanceOf(SecurityException.class));
        assertThatThrownBy(() -> support.accessibilityCounts("{".getBytes(StandardCharsets.UTF_8), fields))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_ACCESSIBILITY_DOCUMENT_INVALID");
    }

    @Test
    void supportRejectsMissingAuthorityReferencesParentsAndMalformedEnvelopes() throws Exception {
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        J4WorkspaceArtifactSupport support = new J4WorkspaceArtifactSupport(
                store, mock(WorkspaceJourneyContextArtifactReader.class), new ObjectMapper());
        Command command = mock(Command.class);
        when(command.authority()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> support.j4Context(command).block())
                .isInstanceOf(SecurityException.class).hasMessage("J4_RUN_AUTHORITY_MISSING");

        Authority authority = mock(Authority.class);
        when(authority.contextReferences()).thenReturn(List.of());
        when(command.authority()).thenReturn(Optional.of(authority));
        assertThatThrownBy(() -> support.j4Context(command).block())
                .isInstanceOf(SecurityException.class).hasMessage("J4_CONTEXT_REFERENCES_NOT_EXACT");

        ParentArtifactSet parents = mock(ParentArtifactSet.class);
        when(parents.references()).thenReturn(List.of());
        when(command.parentArtifacts()).thenReturn(parents);
        assertThatThrownBy(() -> support.parent(command, "j4.test-charter", J4CharterArtifact.class).block())
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_PARENT_ARTIFACT_NOT_EXACT:j4.test-charter");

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
                    .isInstanceOf(SecurityException.class)
                    .hasMessage("J4_PARENT_ARTIFACT_SHAPE_INVALID");
        }
        assertThatThrownBy(() -> invokeDecode(support, "{", "x", Map.class))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J4_PARENT_ARTIFACT_DECODING_FAILED");
        assertThat(invokeDecode(support,
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":\"ok\",\"value\":{\"a\":1}}",
                "x", Map.class)).containsEntry("a", 1);
    }

    @Test
    void capturedCharterValidatesEveryScalarAndCollectionBoundary() {
        J4CapturedCharter charter = charter("objective", List.of("check"), List.of("stop"),
                1, List.of("READ_PAGE"), "environment", "j4-local-read-only-context-v2");
        assertThat(charter.objective()).isEqualTo("objective");
        assertThat(charter.proof()).isEqualTo(new J4DeploymentProofBinding(REVISION, SHA));

        assertInvalid(() -> new J4CapturedCharter("wrong", "o", "https://localhost", "https://localhost:443",
                List.of("c"), List.of("s"), 1, List.of("READ_PAGE"), "e",
                "j4-local-read-only-context-v2", REVISION, SHA, NOW));
        for (String text : List.of("", " ", "x".repeat(2_001))) {
            assertInvalid(() -> charter(text, List.of("c"), List.of("s"), 1,
                    List.of("READ_PAGE"), "e", "j4-local-read-only-context-v2"));
        }
        assertThatThrownBy(() -> charter(null, List.of("c"), List.of("s"), 1,
                List.of("READ_PAGE"), "e", "j4-local-read-only-context-v2"))
                .isInstanceOf(NullPointerException.class);

        for (List<String> values : List.<List<String>>of(
                List.of(), java.util.Collections.<String>singletonList(null), List.of(" "),
                List.of("same", "same"), java.util.stream.IntStream.range(0, 21)
                        .mapToObj(Integer::toString).toList())) {
            assertInvalid(() -> charter("o", values, List.of("s"), 1,
                    List.of("READ_PAGE"), "e", "j4-local-read-only-context-v2"));
        }
        assertInvalid(() -> charter("o", null, List.of("s"), 1,
                List.of("READ_PAGE"), "e", "j4-local-read-only-context-v2"));
        assertInvalid(() -> charter("o", List.of("c"), List.of(), 1,
                List.of("READ_PAGE"), "e", "j4-local-read-only-context-v2"));
        assertInvalid(() -> charter("o", List.of("c"), List.of("s"), 1,
                List.of(), "e", "j4-local-read-only-context-v2"));
        assertInvalid(() -> charter("o", List.of("c"), List.of("s"), 0,
                List.of("READ_PAGE"), "e", "j4-local-read-only-context-v2"));
        assertInvalid(() -> charter("o", List.of("c"), List.of("s"), 241,
                List.of("READ_PAGE"), "e", "j4-local-read-only-context-v2"));
        assertInvalid(() -> charter("o", List.of("c"), List.of("s"), 1,
                List.of("READ_PAGE"), " ", "j4-local-read-only-context-v2"));
        assertInvalid(() -> charter("o", List.of("c"), List.of("s"), 1,
                List.of("READ_PAGE"), "e", "x".repeat(81)));
    }

    @Test
    void deploymentAndArtifactRecordsRejectSubstitutionAndMalformedBindings() {
        assertInvalid(() -> new J4DeploymentProofBinding(null, SHA));
        assertInvalid(() -> new J4DeploymentProofBinding("x", SHA));
        assertInvalid(() -> new J4DeploymentProofBinding(REVISION, null));
        assertInvalid(() -> new J4DeploymentProofBinding(REVISION, "x"));
        assertThat(new J4DeploymentProofBinding(SHA, SHA).deploymentRevision()).isEqualTo(SHA);

        ExplorationPlan plan = mock(ExplorationPlan.class);
        assertInvalid(() -> new J4CharterArtifact("wrong", REVISION, SHA, plan));
        assertInvalid(() -> new J4CharterArtifact("j4-test-charter-v2", REVISION, SHA, null));
        J4CharterArtifact charter = new J4CharterArtifact("j4-test-charter-v2", REVISION, SHA, plan);
        assertThat(charter.proof()).isEqualTo(new J4DeploymentProofBinding(REVISION, SHA));

        ExplorationRun run = mock(ExplorationRun.class);
        when(run.runHash()).thenReturn(SHA);
        when(run.traceHash()).thenReturn(OTHER_SHA);
        assertInvalid(() -> new J4BrowserTraceArtifact("wrong", REVISION, SHA, run));
        assertInvalid(() -> new J4BrowserTraceArtifact("j4-browser-trace-v2", REVISION, SHA, null));
        assertThat(new J4BrowserTraceArtifact("j4-browser-trace-v2", REVISION, SHA, run).proof())
                .isEqualTo(new J4DeploymentProofBinding(REVISION, SHA));

        BrowserArtifactClaim first = mock(BrowserArtifactClaim.class);
        BrowserArtifactClaim duplicate = mock(BrowserArtifactClaim.class);
        UUID artifactId = UUID.randomUUID();
        when(first.artifactId()).thenReturn(artifactId);
        when(duplicate.artifactId()).thenReturn(artifactId);
        assertInvalid(() -> new J4BrowserArtifactsArtifact("wrong", REVISION, SHA, SHA, OTHER_SHA, List.of(first)));
        assertInvalid(() -> new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, null, OTHER_SHA, List.of(first)));
        assertInvalid(() -> new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, "x", OTHER_SHA, List.of(first)));
        assertInvalid(() -> new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, SHA, null, List.of(first)));
        assertInvalid(() -> new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, SHA, "x", List.of(first)));
        assertInvalid(() -> new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, SHA, OTHER_SHA, null));
        assertInvalid(() -> new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, SHA, OTHER_SHA,
                java.util.Collections.singletonList(null)));
        assertInvalid(() -> new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, SHA, OTHER_SHA,
                List.of(first, duplicate)));
        assertThat(new J4BrowserArtifactsArtifact("j4-browser-artifacts-v2", REVISION, SHA, SHA, OTHER_SHA,
                List.of(first)).proof()).isEqualTo(new J4DeploymentProofBinding(REVISION, SHA));
    }

    @Test
    void auditAndReviewedFindingRecordsBindExactRunsAndHumanClaims() {
        ExplorationRun run = mock(ExplorationRun.class);
        when(run.runHash()).thenReturn(SHA);
        when(run.traceHash()).thenReturn(OTHER_SHA);
        J4AuditCandidate candidate = mock(J4AuditCandidate.class);
        UUID accessibilityId = UUID.randomUUID();

        assertInvalid(() -> audit("wrong", run, SHA, OTHER_SHA, accessibilityId, SHA,
                Map.of(), "REQUIRES_HUMAN_REVIEW", List.of(candidate)));
        assertInvalid(() -> audit("j4-ui-audit-v2", null, SHA, OTHER_SHA, accessibilityId, SHA,
                Map.of(), "REQUIRES_HUMAN_REVIEW", List.of(candidate)));
        for (String[] hashes : List.of(
                new String[]{null, OTHER_SHA, SHA}, new String[]{"x", OTHER_SHA, SHA},
                new String[]{SHA, null, SHA}, new String[]{SHA, "x", SHA},
                new String[]{SHA, OTHER_SHA, null}, new String[]{SHA, OTHER_SHA, "x"},
                new String[]{OTHER_SHA, OTHER_SHA, SHA}, new String[]{SHA, SHA, SHA})) {
            assertInvalid(() -> audit("j4-ui-audit-v2", run, hashes[0], hashes[1], accessibilityId,
                    hashes[2], Map.of(), "REQUIRES_HUMAN_REVIEW", List.of(candidate)));
        }
        assertThatThrownBy(() -> audit("j4-ui-audit-v2", run, SHA, OTHER_SHA, null, SHA,
                Map.of(), "REQUIRES_HUMAN_REVIEW", List.of(candidate)))
                .isInstanceOf(NullPointerException.class);
        assertInvalid(() -> audit("j4-ui-audit-v2", run, SHA, OTHER_SHA, accessibilityId, SHA,
                null, "WRONG", List.of(candidate)));
        assertInvalid(() -> audit("j4-ui-audit-v2", run, SHA, OTHER_SHA, accessibilityId, SHA,
                Map.of(), "REQUIRES_HUMAN_REVIEW", null));
        J4UiAuditArtifact audit = audit("j4-ui-audit-v2", run, SHA, OTHER_SHA, accessibilityId,
                SHA, null, "REQUIRES_HUMAN_REVIEW", List.of(candidate));
        assertThat(audit.structuralCounts()).isEmpty();
        assertThat(audit.proof()).isEqualTo(new J4DeploymentProofBinding(REVISION, SHA));

        FindingPackage findings = mock(FindingPackage.class);
        VerifiedHumanReview review = mock(VerifiedHumanReview.class);
        HumanReviewClaim claim = mock(HumanReviewClaim.class);
        when(review.claim()).thenReturn(claim);
        UUID packageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Scope scope = mock(Scope.class);
        when(findings.packageId()).thenReturn(packageId);
        when(findings.packageHash()).thenReturn(SHA);
        when(findings.runId()).thenReturn(runId);
        when(findings.runHash()).thenReturn(OTHER_SHA);
        when(findings.scope()).thenReturn(scope);
        when(claim.packageId()).thenReturn(packageId);
        when(claim.packageHash()).thenReturn(SHA);
        when(claim.runId()).thenReturn(runId);
        when(claim.runHash()).thenReturn(OTHER_SHA);
        when(claim.scope()).thenReturn(scope);
        assertInvalid(() -> new J4ReviewedFindingsArtifact("wrong", REVISION, SHA, findings, review));
        assertThatThrownBy(() -> new J4ReviewedFindingsArtifact("j4-reviewed-findings-v2", REVISION, SHA, null, review))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J4ReviewedFindingsArtifact("j4-reviewed-findings-v2", REVISION, SHA, findings, null))
                .isInstanceOf(NullPointerException.class);
        J4ReviewedFindingsArtifact reviewed = new J4ReviewedFindingsArtifact(
                "j4-reviewed-findings-v2", REVISION, SHA, findings, review);
        assertThat(reviewed.proof()).isEqualTo(new J4DeploymentProofBinding(REVISION, SHA));
        when(claim.packageHash()).thenReturn(OTHER_SHA);
        assertInvalid(() -> new J4ReviewedFindingsArtifact(
                "j4-reviewed-findings-v2", REVISION, SHA, findings, review));
    }

    private J4WorkspaceArtifactSupport support() {
        return new J4WorkspaceArtifactSupport(
                mock(WorkspaceExecutionArtifactStore.class),
                mock(WorkspaceJourneyContextArtifactReader.class),
                new ObjectMapper().findAndRegisterModules());
    }

    private J4CapturedCharter charter(
            String objective,
            List<String> checks,
            List<String> stops,
            int minutes,
            List<String> actions,
            String environment,
            String policy
    ) {
        return new J4CapturedCharter(
                "qa-context-exploration-charter-v2", objective, "https://localhost",
                "https://localhost:443", checks, stops, minutes, actions, environment,
                policy, REVISION, SHA, NOW);
    }

    private J4UiAuditArtifact audit(
            String schema,
            ExplorationRun run,
            String runHash,
            String traceHash,
            UUID accessibilityId,
            String accessibilityHash,
            Map<String, Integer> counts,
            String status,
            List<J4AuditCandidate> candidates
    ) {
        return new J4UiAuditArtifact(schema, REVISION, SHA, run, runHash, traceHash,
                accessibilityId, accessibilityHash, counts, status, candidates);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeDecode(
            J4WorkspaceArtifactSupport support,
            String json,
            String artifactType,
            Class<T> type
    ) throws Exception {
        Method decode = J4WorkspaceArtifactSupport.class.getDeclaredMethod(
                "decode", String.class, String.class, Class.class);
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
