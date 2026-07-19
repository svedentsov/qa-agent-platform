package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseEvidenceSelectionRegistry.RegisteredSelection;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseGateApprovalCoordinator.ReviewRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleasePublicationGateway.PublicationReceipt;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J7WorkspaceArtifactBoundaryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final String REVISION = "a".repeat(40);
    private static final Instant NOW = Instant.parse("2026-07-14T10:00:00Z");

    @Test
    void supportRejectsInvalidDependenciesAmbiguousReferencesAndMalformedParents() throws Exception {
        WorkspaceJourneyContextArtifactReader reader = mock(WorkspaceJourneyContextArtifactReader.class);
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        assertThatThrownBy(() -> new J7WorkspaceArtifactSupport(null, store, MAPPER))
                .isInstanceOf(NullPointerException.class).hasMessage("contextReader");
        assertThatThrownBy(() -> new J7WorkspaceArtifactSupport(reader, null, MAPPER))
                .isInstanceOf(NullPointerException.class).hasMessage("artifactStore");
        assertThatThrownBy(() -> new J7WorkspaceArtifactSupport(reader, store, null))
                .isInstanceOf(NullPointerException.class).hasMessage("objectMapper");
        J7WorkspaceArtifactSupport support = support(reader, store);

        assertThatThrownBy(() -> support.artifacts((Object[]) null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(support::artifacts).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.artifacts("one")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.artifacts("one", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> support.artifacts("one", Map.of("v", 1), "one", Map.of("v", 2)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("J7_ARTIFACT_DUPLICATED");
        assertThat(support.artifacts(null, Map.of("v", 1))).containsOnlyKeys("");
        assertThat(support.hash(Map.of("v", 1))).matches("[0-9a-f]{64}");
        assertThat(support.stableUuid("x", null)).isEqualTo(support.stableUuid("x", null));
        assertThat(support.stableUuid("x", null)).isNotEqualTo(support.stableUuid("y", null));

        Command command = mock(Command.class);
        when(command.authority()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> support.context(command, "RELEASE_CANDIDATE").block())
                .isInstanceOf(SecurityException.class).hasMessage("J7_CONTEXT_AUTHORITY_MISSING");
        Authority authority = mock(Authority.class);
        when(authority.contextReferences()).thenReturn(List.of());
        when(command.authority()).thenReturn(Optional.of(authority));
        assertThatThrownBy(() -> support.context(command, "RELEASE_CANDIDATE").block())
                .isInstanceOf(SecurityException.class)
                .hasMessage("J7_CONTEXT_REFERENCE_NOT_EXACT:RELEASE_CANDIDATE");

        ParentArtifactSet parents = mock(ParentArtifactSet.class);
        when(parents.references()).thenReturn(List.of());
        when(command.parentArtifacts()).thenReturn(parents);
        assertThatThrownBy(() -> support.parent(command, "j7.selection", J7SelectionArtifact.class).block())
                .isInstanceOf(SecurityException.class).hasMessage("J7_PARENT_ARTIFACT_NOT_EXACT:j7.selection");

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
                    .isInstanceOf(SecurityException.class).hasMessage("J7_PARENT_ARTIFACT_SHAPE_INVALID");
        }
        assertThatThrownBy(() -> invokeDecode(support, "{", "x", Map.class))
                .isInstanceOf(SecurityException.class).hasMessage("J7_PARENT_ARTIFACT_DECODING_FAILED");
        assertThat(invokeDecode(support,
                "{\"schemaVersion\":\"workspace-step-artifact-v1\",\"artifactType\":\"x\",\"summary\":\"ok\",\"value\":{\"a\":1}}",
                "x", Map.class)).containsEntry("a", 1);
    }

    @Test
    void candidateContextRequiresExactShapeTextAndRevision() {
        J7WorkspaceArtifactSupport support = support(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class));
        ObjectNode valid = candidate();
        assertThat(support.candidate(valid).sourceRevision()).isEqualTo(REVISION);
        for (JsonNode malformed : List.of(
                MAPPER.nullNode(), MAPPER.createArrayNode(), MAPPER.createObjectNode(),
                valid.deepCopy().put("schemaVersion", "wrong"),
                valid.deepCopy().put("extra", "x"))) {
            assertThatThrownBy(() -> support.candidate(malformed))
                    .isInstanceOf(SecurityException.class)
                    .hasMessage("J7_RELEASE_CANDIDATE_CONTEXT_SHAPE_INVALID");
        }
        for (String field : List.of("releaseId", "releaseVersion", "candidateId",
                "environment", "sourceRevision", "asOf")) {
            ObjectNode missing = valid.deepCopy();
            missing.remove(field);
            assertThatThrownBy(() -> support.candidate(missing)).isInstanceOf(SecurityException.class);
            ObjectNode number = valid.deepCopy().put(field, 1);
            assertThatThrownBy(() -> support.candidate(number)).isInstanceOf(SecurityException.class);
            ObjectNode blank = valid.deepCopy().put(field, " ");
            assertThatThrownBy(() -> support.candidate(blank)).isInstanceOf(SecurityException.class);
        }
        assertThatThrownBy(() -> support.candidate(valid.deepCopy().put("sourceRevision", "x")))
                .isInstanceOf(SecurityException.class).hasMessage("J7_RELEASE_CANDIDATE_CONTEXT_INVALID");
        assertThatThrownBy(() -> support.candidate(valid.deepCopy().put("asOf", "not-an-instant")))
                .isInstanceOf(SecurityException.class).hasMessage("J7_RELEASE_CANDIDATE_CONTEXT_INVALID");
    }

    @Test
    void qualityEvidenceRequiresEverySourceExactlyOnceWithDistinctRunIds() {
        J7WorkspaceArtifactSupport support = support(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class));
        ObjectNode valid = evidence();
        assertThat(support.evidence(valid).sourceRunIds()).hasSize(JourneySource.values().length);
        for (JsonNode malformed : List.of(
                MAPPER.nullNode(), MAPPER.createArrayNode(), MAPPER.createObjectNode(),
                valid.deepCopy().put("schemaVersion", "wrong"),
                valid.deepCopy().put("sourceRuns", "wrong"),
                valid.deepCopy().set("sourceRuns", MAPPER.createArrayNode()),
                valid.deepCopy().put("extra", "x"))) {
            assertThatThrownBy(() -> support.evidence(malformed))
                    .isInstanceOf(SecurityException.class)
                    .hasMessage("J7_QUALITY_EVIDENCE_CONTEXT_SHAPE_INVALID");
        }
        ObjectNode wrongItemShape = evidence();
        ((ArrayNode) wrongItemShape.path("sourceRuns")).set(0, MAPPER.createArrayNode());
        assertThatThrownBy(() -> support.evidence(wrongItemShape))
                .isInstanceOf(SecurityException.class).hasMessage("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID");
        ObjectNode extraItemField = evidence();
        ((ObjectNode) extraItemField.path("sourceRuns").get(0)).put("extra", "x");
        assertThatThrownBy(() -> support.evidence(extraItemField))
                .isInstanceOf(SecurityException.class).hasMessage("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID");
        ObjectNode unknownSource = evidence();
        ((ObjectNode) unknownSource.path("sourceRuns").get(0)).put("source", "UNKNOWN");
        assertThatThrownBy(() -> support.evidence(unknownSource))
                .isInstanceOf(SecurityException.class).hasMessage("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID");
        ObjectNode invalidUuid = evidence();
        ((ObjectNode) invalidUuid.path("sourceRuns").get(0)).put("runId", "invalid");
        assertThatThrownBy(() -> support.evidence(invalidUuid))
                .isInstanceOf(SecurityException.class).hasMessage("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID");
        ObjectNode duplicated = evidence();
        String firstSource = duplicated.path("sourceRuns").get(0).path("source").asText();
        ((ObjectNode) duplicated.path("sourceRuns").get(1)).put("source", firstSource);
        assertThatThrownBy(() -> support.evidence(duplicated))
                .isInstanceOf(SecurityException.class).hasMessage("J7_QUALITY_EVIDENCE_SOURCE_DUPLICATED");
    }

    @Test
    void contextAndArtifactRecordsRejectMissingValuesIncompleteSourceSetsAndWrongBindings() {
        ContextReference reference = mock(ContextReference.class);
        assertThatThrownBy(() -> new J7Context(null, MAPPER.createObjectNode()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J7Context(reference, null)).isInstanceOf(NullPointerException.class);

        assertInvalid(() -> candidateRecord("wrong", REVISION, NOW));
        assertInvalid(() -> candidateRecord("qa-context-release-candidate-v1", null, NOW));
        assertInvalid(() -> candidateRecord("qa-context-release-candidate-v1", "x", NOW));
        assertThatThrownBy(() -> candidateRecord("qa-context-release-candidate-v1", REVISION, null))
                .isInstanceOf(NullPointerException.class);
        assertThat(candidateRecord("qa-context-release-candidate-v1", REVISION.toUpperCase(), NOW)
                .sourceRevision()).isEqualTo(REVISION);

        EnumMap<JourneySource, UUID> runs = sourceRuns();
        assertInvalid(() -> new J7QualityEvidenceContext("wrong", runs));
        assertInvalid(() -> new J7QualityEvidenceContext("qa-context-quality-evidence-v1", null));
        EnumMap<JourneySource, UUID> incomplete = new EnumMap<>(runs);
        incomplete.remove(JourneySource.values()[0]);
        assertInvalid(() -> new J7QualityEvidenceContext("qa-context-quality-evidence-v1", incomplete));
        EnumMap<JourneySource, UUID> duplicateIds = new EnumMap<>(runs);
        duplicateIds.put(JourneySource.values()[1], duplicateIds.get(JourneySource.values()[0]));
        assertInvalid(() -> new J7QualityEvidenceContext("qa-context-quality-evidence-v1", duplicateIds));
        assertThat(new J7QualityEvidenceContext("qa-context-quality-evidence-v1", runs).sourceRunIds())
                .containsExactlyInAnyOrderEntriesOf(runs);

        RegisteredSelection selection = mock(RegisteredSelection.class);
        assertInvalid(() -> new J7SelectionArtifact("wrong", selection));
        assertThatThrownBy(() -> new J7SelectionArtifact("j7-release-selection-artifact-v1", null))
                .isInstanceOf(NullPointerException.class);
        ReleaseGateAssessment assessment = mock(ReleaseGateAssessment.class);
        assertInvalid(() -> new J7AssessmentArtifact("wrong", assessment));
        assertThatThrownBy(() -> new J7AssessmentArtifact("j7-release-assessment-artifact-v1", null))
                .isInstanceOf(NullPointerException.class);
        assertInvalid(() -> new J7ContradictionArtifact("wrong", assessment, null, null, null));
        assertThatThrownBy(() -> new J7ContradictionArtifact(
                "j7-release-contradictions-artifact-v1", null, null, null, null))
                .isInstanceOf(NullPointerException.class);
        J7ContradictionArtifact contradictions = new J7ContradictionArtifact(
                "j7-release-contradictions-artifact-v1", assessment, null, null, null);
        assertThat(contradictions.issueKeys()).isEmpty();
        assertThat(contradictions.contradictionKeys()).isEmpty();
        assertThat(contradictions.waivableSignalIds()).isEmpty();
    }

    @Test
    void decisionAndPublicationArtifactsRequireExactDecisionReviewAndOutcomeBindings() {
        ReleaseGateAssessment assessment = mock(ReleaseGateAssessment.class);
        ReleaseGateDecision decision = mock(ReleaseGateDecision.class);
        ReviewRequest request = mock(ReviewRequest.class);
        UUID decisionId = UUID.randomUUID();
        when(assessment.decision()).thenReturn(decision);
        when(decision.decisionId()).thenReturn(decisionId);
        when(request.decisionId()).thenReturn(decisionId);
        assertInvalid(() -> new J7DecisionArtifact("wrong", assessment, request));
        assertThatThrownBy(() -> new J7DecisionArtifact("j7-release-decision-artifact-v1", null, request))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J7DecisionArtifact("j7-release-decision-artifact-v1", assessment, null))
                .isInstanceOf(NullPointerException.class);
        when(request.decisionId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> new J7DecisionArtifact("j7-release-decision-artifact-v1", assessment, request));
        when(request.decisionId()).thenReturn(decisionId);
        assertThat(new J7DecisionArtifact("j7-release-decision-artifact-v1", assessment, request).reviewRequest())
                .isSameAs(request);

        VerifiedDecisionReview review = mock(VerifiedDecisionReview.class);
        DecisionReviewClaim claim = mock(DecisionReviewClaim.class);
        PublicationReceipt receipt = mock(PublicationReceipt.class);
        UUID reviewId = UUID.randomUUID();
        when(review.claim()).thenReturn(claim);
        when(claim.reviewId()).thenReturn(reviewId);
        when(receipt.decisionId()).thenReturn(decisionId);
        when(receipt.reviewId()).thenReturn(reviewId);
        when(decision.outcome()).thenReturn(ReleaseOutcome.GO);
        when(receipt.outcome()).thenReturn(ReleaseOutcome.GO);
        when(receipt.releaseAuthorized()).thenReturn(true);
        assertInvalid(() -> new J7PublicationArtifact("wrong", assessment, review, receipt));
        assertThatThrownBy(() -> new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", null, review, receipt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, null, receipt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, review, null))
                .isInstanceOf(NullPointerException.class);
        when(receipt.decisionId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, review, receipt));
        when(receipt.decisionId()).thenReturn(decisionId);
        when(receipt.reviewId()).thenReturn(UUID.randomUUID());
        assertInvalid(() -> new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, review, receipt));
        when(receipt.reviewId()).thenReturn(reviewId);
        when(receipt.outcome()).thenReturn(ReleaseOutcome.NO_GO);
        assertInvalid(() -> new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, review, receipt));
        when(receipt.outcome()).thenReturn(ReleaseOutcome.GO);
        when(receipt.releaseAuthorized()).thenReturn(false);
        assertInvalid(() -> new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, review, receipt));
        when(receipt.releaseAuthorized()).thenReturn(true);
        assertThat(new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, review, receipt).receipt())
                .isSameAs(receipt);

        when(decision.outcome()).thenReturn(ReleaseOutcome.NO_GO);
        when(receipt.outcome()).thenReturn(ReleaseOutcome.NO_GO);
        when(receipt.releaseAuthorized()).thenReturn(false);
        assertThat(new J7PublicationArtifact(
                "j7-release-publication-artifact-v1", assessment, review, receipt).receipt())
                .isSameAs(receipt);
    }

    private J7WorkspaceArtifactSupport support(WorkspaceJourneyContextArtifactReader reader,
                                               WorkspaceExecutionArtifactStore store) {
        return new J7WorkspaceArtifactSupport(reader, store, MAPPER);
    }

    private ObjectNode candidate() {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("schemaVersion", "qa-context-release-candidate-v1");
        node.put("releaseId", "release");
        node.put("releaseVersion", "1.0.0");
        node.put("candidateId", "candidate");
        node.put("environment", "production");
        node.put("sourceRevision", REVISION);
        node.put("asOf", NOW.toString());
        return node;
    }

    private ObjectNode evidence() {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("schemaVersion", "qa-context-quality-evidence-v1");
        ArrayNode sourceRuns = node.putArray("sourceRuns");
        sourceRuns().forEach((source, runId) -> sourceRuns.addObject()
                .put("source", source.name()).put("runId", runId.toString()));
        return node;
    }

    private EnumMap<JourneySource, UUID> sourceRuns() {
        EnumMap<JourneySource, UUID> runs = new EnumMap<>(JourneySource.class);
        for (JourneySource source : JourneySource.values()) {
            runs.put(source, UUID.nameUUIDFromBytes(source.name().getBytes()));
        }
        return runs;
    }

    private J7ReleaseCandidateContext candidateRecord(String schema, String revision, Instant asOf) {
        return new J7ReleaseCandidateContext(schema, "release", "1.0.0", "candidate",
                "production", revision, asOf);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeDecode(J7WorkspaceArtifactSupport support, String json,
                               String artifactType, Class<T> type) throws Exception {
        Method decode = J7WorkspaceArtifactSupport.class.getDeclaredMethod(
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
