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
class PushQualityGoldenProgramV757MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V757__Create_all_llm_golden_dataset_program.sql"
    );
    private static final Path OPEN_API = Path.of(
        "src/main/resources/openapi/push-evaluator-quality-v1.json"
    );
    private static final Path GENERATED_TYPES = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushEvaluatorQualityApiContract.generated.ts"
    );

    @Test
    void freezesOneExactAllLlmRegistryAgainstProductionAndProfileLineage()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("push_quality_golden_programs")
            .contains("push_quality_golden_evaluator_plans")
            .contains("active_catalog_digest")
            .contains("production_version_id")
            .contains("runtime_configuration_json ->> 'mechanism' = 'LLM'")
            .contains("profile_binding_snapshot")
            .contains("binding ->> 'evaluatorVersionId'")
            .contains("Golden registry freeze failed")
            .contains("qa_risk_mode IS NULL");
    }

    @Test
    void requiresFourDistinctActiveLocalHumanParticipants() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("push_quality_golden_program_participants")
            .contains("'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR', 'QA_LEAD'")
            .contains("uq_push_quality_golden_participant_role_active")
            .contains("uq_push_quality_golden_participant_user_active")
            .contains("membership.revoked_at IS NULL")
            .contains("participant.account_type = 'HUMAN'")
            .contains("participant.identity_source = 'LOCAL'")
            .contains("participant.interactive_login_allowed");
    }

    @Test
    void corpusFreezeIsRawTextFreeAndFailsClosedOnAnyOverlap() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("push_quality_golden_source_items")
            .contains("encrypted_artifact_locator")
            .contains("content_sha256")
            .contains("normalized_sha256")
            .contains("push_quality_golden_overlap_reviews")
            .contains("exact_overlap_count <> 0")
            .contains("normalized_overlap_count <> 0")
            .contains("pending_near_duplicate_count <> 0")
            .contains("source.source_created_at <= NEW.source_cutoff_at")
            .contains("Golden corpus freeze failed")
            .doesNotContain("push_title VARCHAR")
            .doesNotContain("push_body VARCHAR");
    }

    @Test
    void readinessUsesDoubleAnnotationAgreementAndCleanHeldOutPublication()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("minimum_oracle_positive")
            .contains("minimum_oracle_negative")
            .contains("minimum_agreement_alpha")
            .contains("maximum_agreement_ci_half_width")
            .contains("batch.source_type = 'GOLDEN_HELD_OUT'")
            .contains("batch.status = 'PUBLISHED'")
            .contains("revision.purpose = 'HELD_OUT'")
            .contains("revision.contamination_status = 'CLEAN'")
            .contains("revision_item.oracle_snapshot")
            .contains("Every Golden evaluator plan must be statistically READY");
    }

    @Test
    void everyProgramRevisionHasAppendOnlyEvidenceAndLeastPrivilegeAcl()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("push_quality_golden_program_events")
            .contains("DEFERRABLE INITIALLY DEFERRED")
            .contains("Golden program revision requires one append-only event")
            .contains("reject_pushquality_append_only_mutation()")
            .contains("PUSH_QUALITY_GOLDEN_CURATE")
            .contains("catalog_version = catalog_version + 1")
            .contains("REVOKE ALL ON TABLE")
            .contains("REVOKE EXECUTE ON FUNCTION");
    }

    @Test
    void openApiPublishesOnlyReadOnlyProjectScopedPreflight()
        throws IOException {
        JsonNode specification = new ObjectMapper().readTree(
            Files.readString(OPEN_API)
        );
        JsonNode path = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs~1preflight"
        );
        JsonNode operation = path.path("get");

        assertThat(path.has("post")).isFalse();
        assertThat(path.has("put")).isFalse();
        assertThat(path.has("patch")).isFalse();
        assertThat(path.has("delete")).isFalse();
        assertThat(operation.path("operationId").asText())
            .isEqualTo("getPushQualityGoldenProgramPreflightV1");
        assertThat(operation.path("parameters").toString())
            .contains(
                "#/components/parameters/ProjectId",
                "profilePublicationId",
                "uuid"
            );
        assertThat(operation.at(
            "/responses/200/content/application~1json/schema/$ref"
        ).asText()).endsWith("PushQualityGoldenPreflightV1");
        assertThat(operation.path("responses").has("401")).isTrue();
        assertThat(operation.path("responses").has("403")).isTrue();
        assertThat(operation.path("responses").has("404")).isTrue();
    }

    @Test
    void generatedFrontendContractMatchesGoldenPreflightOpenApi()
        throws IOException {
        String generated = Files.readString(GENERATED_TYPES);

        assertThat(generated)
            .contains("export type PushQualityGoldenPreflightV1")
            .contains("\"status\": \"BLOCKED\" | \"READY_TO_CREATE\"")
            .contains("\"activeLlmEvaluatorCount\": number")
            .contains("\"exactProfileBindingCount\": number")
            .contains("\"publishedPolicyCount\": number")
            .contains("export type PushQualityGoldenSamplePolicyV1")
            .contains("\"samplePolicy\": PushQualityGoldenSamplePolicyV1")
            .contains("\"getPushQualityGoldenProgramPreflightV1\"")
            .contains(
                "\"path\": \"/api/v1/projects/{projectId}/push-quality/"
                    + "golden-programs/preflight\""
            );
    }
}
