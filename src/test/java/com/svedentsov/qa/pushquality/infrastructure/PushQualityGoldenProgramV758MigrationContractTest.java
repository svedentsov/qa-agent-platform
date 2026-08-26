package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityGoldenProgramV758MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V758__Add_golden_program_command_idempotency.sql"
    );
    private static final Path OPEN_API = Path.of(
        "src/main/resources/openapi/push-evaluator-quality-v1.json"
    );
    private static final Path GENERATED_TYPES = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushEvaluatorQualityApiContract.generated.ts"
    );

    @Test
    void persistsOnlyImmutableHashesAndSerializesCommandIdentity()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("idempotency_key_hash CHAR(64)")
            .contains("request_fingerprint CHAR(64)")
            .contains("uq_push_quality_golden_program_command_identity")
            .contains("project_id, created_by, idempotency_key_hash")
            .contains("Golden DRAFT command identity is immutable")
            .contains("REVOKE ALL ON FUNCTION")
            .doesNotContain("idempotency_key VARCHAR")
            .doesNotContain("raw_idempotency");
    }

    @Test
    void checksRoleSpecificPermissionOnAssignmentAndAgainAtFreeze()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("push_quality_golden_role_allowed_v758")
            .contains("'REVIEWER_A' THEN 'PUSH_QUALITY_ANNOTATE'")
            .contains("'REVIEWER_B' THEN 'PUSH_QUALITY_ANNOTATE'")
            .contains("'ADJUDICATOR' THEN 'PUSH_QUALITY_ADJUDICATE'")
            .contains("'QA_LEAD' THEN 'PUSH_QUALITY_EVALUATOR_APPROVE'")
            .contains("trg_push_quality_golden_participant_permission_v758")
            .contains("trg_push_quality_golden_registry_permissions_v758")
            .contains("OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN'")
            .contains("GRANT EXECUTE ON FUNCTION")
            .contains("TO qa_runtime");
    }

    @Test
    void openApiExposesFlaggedIdempotentDraftCommandAndSeparateReadiness()
        throws IOException {
        JsonNode specification = new ObjectMapper().readTree(
            Files.readString(OPEN_API)
        );
        JsonNode operation = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs/post"
        );

        assertThat(operation.path("operationId").asText())
            .isEqualTo("createPushQualityGoldenProgramDraftV1");
        assertThat(operation.path("parameters").toString())
            .contains("IdempotencyKey", "CorrelationId");
        assertThat(operation.path("responses").has("200")).isTrue();
        assertThat(operation.path("responses").has("201")).isTrue();
        assertThat(operation.path("responses").has("409")).isTrue();
        assertThat(operation.at(
            "/requestBody/content/application~1json/schema/$ref"
        ).asText()).endsWith("CreatePushQualityGoldenProgramDraftRequestV1");
        JsonNode preflight = specification.path("components").path("schemas")
            .path("PushQualityGoldenPreflightV1");
        assertThat(preflight.path("required").toString())
            .contains("draftStatus", "draftBlockers");
        assertThat(specification.path("components").path("schemas")
            .path("PushQualityGoldenParticipantReadinessV1")
            .path("required").toString())
            .contains("distinctWorkflowTeamAvailable");
    }

    @Test
    void generatedFrontendContractMatchesDraftCommandOpenApi()
        throws IOException {
        String generated = Files.readString(GENERATED_TYPES);

        assertThat(generated)
            .contains("export type CreatePushQualityGoldenProgramDraftRequestV1")
            .contains("export type PushQualityGoldenProgramDraftV1")
            .contains("\"draftStatus\": \"BLOCKED\" | \"READY_TO_CREATE\"")
            .contains("\"draftBlockers\": Array<PushQualityGoldenBlockerV1>")
            .contains("\"distinctWorkflowTeamAvailable\": boolean")
            .contains("\"createPushQualityGoldenProgramDraftV1\"")
            .contains(
                "\"path\": \"/api/v1/projects/{projectId}/push-quality/"
                    + "golden-programs\""
            );
    }
}
