package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore.StoredArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionSnapshotHasher;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceJourneyContextArtifactValidatorTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final WorkspaceJourneyContextArtifactValidator validator =
            new WorkspaceJourneyContextArtifactValidator(mapper);

    @Test
    void requirementContextIsBoundToExactKindTypeVersionAndTypedPayload() throws Exception {
        Requirement requirement = new Requirement(
                UUID.randomUUID(), "Checkout", "Customer can complete checkout",
                List.of(new AcceptanceCriterion(
                        "ac-1", "Approved payment creates an order", true)),
                List.of("One order per payment"), List.of(), List.of("REQ-17"));
        String payload = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-requirement-snapshot-v1",
                "requirement", requirement));
        StoredArtifact artifact = artifact(
                "qa.context.requirement-snapshot", payload);

        var validated = validator.validate(ContextKind.REQUIREMENT_SNAPSHOT, 1, artifact);

        assertThat(validated.requirement()).isEqualTo(requirement);
        assertThat(validated.schema().artifactType())
                .isEqualTo("qa.context.requirement-snapshot");
        assertThatThrownBy(() -> validator.validate(
                ContextKind.REQUIREMENT_SNAPSHOT, 2, artifact))
                .isInstanceOf(SecurityException.class)
                .hasMessage("QA_ASSISTANT_CONTEXT_SCHEMA_BINDING_INVALID");
        assertThatThrownBy(() -> validator.validate(
                ContextKind.REQUIREMENT_SNAPSHOT, 1,
                artifact("qa.context.change-set", payload)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("QA_ASSISTANT_CONTEXT_SCHEMA_BINDING_INVALID");
    }

    @Test
    void requirementContextRejectsSchemaAndShapeSubstitution() throws Exception {
        String wrongSchema = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-change-set-v1",
                "requirement", Map.of("title", "substitution")));
        assertThatThrownBy(() -> validator.validate(
                ContextKind.REQUIREMENT_SNAPSHOT, 1,
                artifact("qa.context.requirement-snapshot", wrongSchema)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("QA_ASSISTANT_CONTEXT_PAYLOAD_SCHEMA_INVALID");

        String extraAuthorityField = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-requirement-snapshot-v1",
                "requirement", Map.of("title", "incomplete"),
                "approved", true));
        assertThatThrownBy(() -> validator.validate(
                ContextKind.REQUIREMENT_SNAPSHOT, 1,
                artifact("qa.context.requirement-snapshot", extraAuthorityField)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J1_REQUIREMENT_CONTEXT_SHAPE_INVALID");
    }

    @Test
    void changeSetContextRequiresExactResolvedCommitsAndEvidence() throws Exception {
        String payload = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-change-set-v1",
                "repositoryId", "qa-agent-platform",
                "baseRef", "main",
                "baseCommit", "1".repeat(40),
                "headRef", "feature/j2",
                "headCommit", "2".repeat(40),
                "observedAt", "2026-07-12T10:00:00Z",
                "evidenceHash", "3".repeat(64)));

        var validated = validator.validate(
                ContextKind.CHANGE_SET, 1, artifact("qa.context.change-set", payload));

        assertThat(validated.changeSet()).isEqualTo(new WorkspaceJourneyChangeSetContext(
                "qa-agent-platform", "main", "1".repeat(40),
                "feature/j2", "2".repeat(40),
                Instant.parse("2026-07-12T10:00:00Z"), "3".repeat(64)));
    }

    @Test
    void changeSetContextRejectsMovingRefsWithoutCommitsAndExtraAuthorityFields() throws Exception {
        String missingCommits = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-change-set-v1",
                "repositoryId", "qa-agent-platform",
                "baseRef", "main",
                "headRef", "feature/j2",
                "observedAt", "2026-07-12T10:00:00Z",
                "evidenceHash", "3".repeat(64)));
        assertThatThrownBy(() -> validator.validate(
                ContextKind.CHANGE_SET, 1,
                artifact("qa.context.change-set", missingCommits)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_CHANGE_SET_CONTEXT_SHAPE_INVALID");

        String extraApproval = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-change-set-v1",
                "repositoryId", "qa-agent-platform",
                "baseRef", "main",
                "baseCommit", "1".repeat(40),
                "headRef", "feature/j2",
                "headCommit", "2".repeat(40),
                "observedAt", "2026-07-12T10:00:00Z",
                "evidenceHash", "3".repeat(64),
                "approved", true));
        assertThatThrownBy(() -> validator.validate(
                ContextKind.CHANGE_SET, 1,
                artifact("qa.context.change-set", extraApproval)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_CHANGE_SET_CONTEXT_SHAPE_INVALID");
    }

    @Test
    void j5ContextsRequireExactOpenApiCodeAndAccessPolicyShapes() throws Exception {
        String openApi = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-openapi-snapshot-v1",
                "specificationId", "orders-api",
                "specificationVersion", "1.0",
                "documentHash", "1".repeat(64),
                "endpoints", List.of(Map.of(
                        "operationId", "getOrder",
                        "pathTemplate", "/orders/{orderId}",
                        "method", "GET",
                        "sensitivity", "SENSITIVE",
                        "requestSchemaHash", "",
                        "responseSchemaHash", "2".repeat(64),
                        "pathParameters", List.of("orderId"),
                        "resourceIdentifierParameters", List.of("orderId"))),
                "observedAt", "2026-07-12T10:00:00Z"));
        String code = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-code-snapshot-v1",
                "repositoryId", "orders-repository",
                "commitHash", "3".repeat(40),
                "treeHash", "4".repeat(64),
                "files", List.of(Map.of(
                        "path", "src/main/java/example/OrderController.java",
                        "contentHash", "5".repeat(64))),
                "observedAt", "2026-07-12T10:00:00Z"));
        String access = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-access-policy-v1",
                "openApiDocumentHash", "1".repeat(64),
                "codeTreeHash", "4".repeat(64),
                "rules", List.of(Map.of(
                        "ruleId", "orders-own-resource",
                        "operationId", "getOrder",
                        "effect", "ALLOW",
                        "principal", "ROLE_USER",
                        "resourceBoundary", "OWN_RESOURCE",
                        "certainty", "CONFIRMED",
                        "criticality", "CRITICAL",
                        "evidenceKind", "CODE_RULE",
                        "evidenceContentHash", "6".repeat(64))),
                "unknownOperationIds", List.of(),
                "observedAt", "2026-07-12T10:00:00Z"));

        assertThat(validator.validate(ContextKind.OPENAPI_SNAPSHOT, 1,
                artifact("qa.context.openapi-snapshot", openApi)).payload().path("endpoints").size())
                .isEqualTo(1);
        assertThat(validator.validate(ContextKind.CODE_SNAPSHOT, 1,
                artifact("qa.context.code-snapshot", code)).payload().path("files").size())
                .isEqualTo(1);
        assertThat(validator.validate(ContextKind.ACCESS_POLICY, 1,
                artifact("qa.context.access-policy", access)).payload().path("rules").size())
                .isEqualTo(1);
    }

    @Test
    void j5ContextRejectsAuthorityFieldsAndNestedShapeSubstitution() throws Exception {
        String substituted = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-openapi-snapshot-v1",
                "specificationId", "orders-api",
                "specificationVersion", "1.0",
                "documentHash", "1".repeat(64),
                "endpoints", List.of(Map.of(
                        "operationId", "getOrder",
                        "pathTemplate", "/orders/{orderId}",
                        "method", "GET",
                        "sensitivity", "SENSITIVE",
                        "requestSchemaHash", "",
                        "responseSchemaHash", "2".repeat(64),
                        "pathParameters", List.of("orderId", "orderId"),
                        "resourceIdentifierParameters", List.of("orderId"),
                        "approved", true)),
                "observedAt", "2026-07-12T10:00:00Z"));

        assertThatThrownBy(() -> validator.validate(ContextKind.OPENAPI_SNAPSHOT, 1,
                artifact("qa.context.openapi-snapshot", substituted)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J5_OPENAPI_CONTEXT_ENDPOINTS_INVALID");
    }

    @Test
    void j7ContextsRequireExactTypedCandidateAndSixUniqueSourceRuns() throws Exception {
        String candidate = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-release-candidate-v1",
                "releaseId", "release-42",
                "releaseVersion", "2.4.0",
                "candidateId", "rc-3",
                "environment", "staging",
                "sourceRevision", "a".repeat(40),
                "asOf", "2026-07-12T10:00:00Z"));
        String quality = """
                {
                  "schemaVersion":"qa-context-quality-evidence-v1",
                  "sourceRuns":[
                    {"source":"J1_REQUIREMENTS","runId":"00000000-0000-0000-0000-000000000001"},
                    {"source":"J2_REGRESSION","runId":"00000000-0000-0000-0000-000000000002"},
                    {"source":"J3_DEFECT_RETEST","runId":"00000000-0000-0000-0000-000000000003"},
                    {"source":"J4_EXPLORATORY_UI","runId":"00000000-0000-0000-0000-000000000004"},
                    {"source":"J5_SECURITY","runId":"00000000-0000-0000-0000-000000000005"},
                    {"source":"J6_TEST_DATA","runId":"00000000-0000-0000-0000-000000000006"}
                  ]
                }
                """;

        var candidateResult = validator.validate(ContextKind.RELEASE_CANDIDATE, 1,
                artifact("qa.context.release-candidate", candidate));
        var qualityResult = validator.validate(ContextKind.QUALITY_EVIDENCE, 1,
                artifact("qa.context.quality-evidence", quality));

        assertThat(candidateResult.releaseCandidate().sourceRevision()).isEqualTo("a".repeat(40));
        assertThat(candidateResult.releaseCandidate().asOf())
                .isEqualTo(Instant.parse("2026-07-12T10:00:00Z"));
        assertThat(qualityResult.qualityEvidence().sourceRuns()).hasSize(6);
        assertThat(qualityResult.qualityEvidence().sourceRuns().values())
                .doesNotHaveDuplicates();
    }

    @Test
    void j7ContextRejectsExtraAndMissingFieldsOnRepeatedVerification() throws Exception {
        String candidateWithClientAuthority = mapper.writeValueAsString(Map.of(
                "schemaVersion", "qa-context-release-candidate-v1",
                "releaseId", "release-42",
                "releaseVersion", "2.4.0",
                "candidateId", "rc-3",
                "environment", "staging",
                "sourceRevision", "a".repeat(40),
                "asOf", "2026-07-12T10:00:00Z",
                "approved", true));
        String qualityWithoutJ6 = """
                {
                  "schemaVersion":"qa-context-quality-evidence-v1",
                  "sourceRuns":[
                    {"source":"J1_REQUIREMENTS","runId":"00000000-0000-0000-0000-000000000001"},
                    {"source":"J2_REGRESSION","runId":"00000000-0000-0000-0000-000000000002"},
                    {"source":"J3_DEFECT_RETEST","runId":"00000000-0000-0000-0000-000000000003"},
                    {"source":"J4_EXPLORATORY_UI","runId":"00000000-0000-0000-0000-000000000004"},
                    {"source":"J5_SECURITY","runId":"00000000-0000-0000-0000-000000000005"}
                  ]
                }
                """;

        assertThatThrownBy(() -> validator.validate(ContextKind.RELEASE_CANDIDATE, 1,
                artifact("qa.context.release-candidate", candidateWithClientAuthority)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J7_RELEASE_CANDIDATE_CONTEXT_SHAPE_INVALID");
        assertThatThrownBy(() -> validator.validate(ContextKind.QUALITY_EVIDENCE, 1,
                artifact("qa.context.quality-evidence", qualityWithoutJ6)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J7_QUALITY_EVIDENCE_CONTEXT_SHAPE_INVALID");
    }

    private StoredArtifact artifact(String type, String payload) {
        byte[] bytes = payload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return new StoredArtifact(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "tenant-a", UUID.randomUUID(), UUID.randomUUID(), type,
                WorkspaceExecutionSnapshotHasher.sha256(payload), bytes.length,
                payload, Instant.parse("2026-07-12T10:00:00Z"));
    }
}
