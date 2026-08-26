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
class PushQualityGoldenLabelingV761MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V761__Harden_golden_labeling_start.sql"
    );
    private static final Path OPEN_API = Path.of(
        "src/main/resources/openapi/push-evaluator-quality-v1.json"
    );
    private static final Path GENERATED_TYPES = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushEvaluatorQualityApiContract.generated.ts"
    );

    @Test
    void neverBlocksSecurityRevocation() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("membership revocation is deliberately never blocked")
            .contains("program must then be")
            .contains("cancelled and restarted")
            .doesNotContain("guard_push_quality_golden_membership_revoke_v761")
            .doesNotContain("Active Golden workflow membership cannot be revoked")
            .doesNotContain("BEFORE UPDATE ON project_memberships");
    }

    @Test
    void revalidatesWorkflowTeamAndIndependentCuratorAtEveryReleaseTransition()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("OLD.status = 'CORPUS_FROZEN' AND NEW.status = 'LABELING'")
            .contains("OLD.status = 'LABELING' AND NEW.status = 'READY_TO_PUBLISH'")
            .contains("OLD.status = 'READY_TO_PUBLISH' AND NEW.status = 'PUBLISHED'")
            .contains("membership.revoked_at IS NULL")
            .contains("participant.revoked_at IS NULL")
            .contains("push_quality_golden_role_allowed_v758")
            .contains("count(DISTINCT participant.participant_role)")
            .contains("count(DISTINCT participant.participant_user_id)")
            .contains("Golden release transition requires current project-scoped curator authority")
            .contains("Golden participants and curators must be independent from evaluators and corpus preparation");
    }

    @Test
    void freezesRegistryAndCorpusEvidenceBeforeLabeling() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("Golden registry evidence is immutable after freeze")
            .contains("Golden corpus evidence is immutable after freeze")
            .contains("NEW.source_manifest IS DISTINCT FROM OLD.source_manifest")
            .contains("NEW.contamination_evidence")
            .contains("IS DISTINCT FROM OLD.contamination_evidence")
            .contains("BEFORE UPDATE ON push_quality_golden_programs")
            .contains("push_quality_golden_curator_allowed_v761(UUID, UUID)")
            .contains("REVOKE ALL ON FUNCTION")
            .contains("GRANT EXECUTE ON FUNCTION")
            .contains("FROM qa_runtime");
    }

    @Test
    void permitsTheExactZeroAgreementIntervalProducedByPerfectAgreement()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("DROP CONSTRAINT ck_push_quality_golden_plan_values")
            .contains("agreement_ci_half_width >= 0")
            .doesNotContain("agreement_ci_half_width > 0");
    }

    @Test
    void publishesSeparateReadinessAssessmentAndWaveExpansionCommands()
        throws IOException {
        JsonNode specification = new ObjectMapper().readTree(
            Files.readString(OPEN_API)
        );
        JsonNode assess = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs~1{programId}~1readiness~1assess/post"
        );
        JsonNode expand = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs~1{programId}~1labeling~1expand/post"
        );
        String generated = Files.readString(GENERATED_TYPES);

        assertThat(assess.path("operationId").asText())
            .isEqualTo("assessPushQualityGoldenReadinessV1");
        assertThat(expand.path("operationId").asText())
            .isEqualTo("expandPushQualityGoldenLabelingWaveV1");
        assertThat(assess.path("parameters").toString())
            .contains("IfMatch", "IdempotencyKey");
        assertThat(expand.path("parameters").toString())
            .contains("IfMatch", "IdempotencyKey");
        assertThat(generated)
            .contains("export type PushQualityGoldenReadinessV1")
            .contains("export type PushQualityGoldenWaveExpansionV1")
            .contains("\"assessPushQualityGoldenReadinessV1\"")
            .contains("\"expandPushQualityGoldenLabelingWaveV1\"");
    }

    @Test
    void materializesOneImmutableHeldOutReleaseBeforeSeparateQaDecision()
        throws IOException {
        String ddl = Files.readString(MIGRATION);
        JsonNode specification = new ObjectMapper().readTree(
            Files.readString(OPEN_API)
        );
        JsonNode materialize = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs~1{programId}~1release-candidates/post"
        );
        JsonNode status = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs~1{programId}~1release-status/get"
        );
        JsonNode decision = specification.at(
            "/paths/~1api~1v1~1projects~1{projectId}~1push-quality"
                + "~1golden-programs~1{programId}~1release-candidates"
                + "~1{candidateId}~1decision/post"
        );
        String generated = Files.readString(GENERATED_TYPES);

        assertThat(ddl)
            .contains("CREATE TABLE push_quality_golden_release_candidates")
            .contains("CREATE TABLE push_quality_golden_release_decisions")
            .contains("CREATE FUNCTION push_quality_golden_release_oracle_v761")
            .contains("dataset.purpose = 'HELD_OUT'")
            .contains("revision.contamination_status <> 'UNKNOWN'")
            .contains("Golden release dataset is immutable after materialization")
            .contains("participant.participant_role = 'QA_LEAD'")
            .contains("evidence.contamination_status = 'CLEAN'");
        assertThat(materialize.path("operationId").asText())
            .isEqualTo("materializePushQualityGoldenReleaseCandidateV1");
        assertThat(status.path("operationId").asText())
            .isEqualTo("getPushQualityGoldenReleaseStatusV1");
        assertThat(decision.path("operationId").asText())
            .isEqualTo("decidePushQualityGoldenReleaseCandidateV1");
        assertThat(generated)
            .contains("export type PushQualityGoldenReleaseCandidateV1")
            .contains("export type PushQualityGoldenReleaseStatusV1")
            .contains("export type PushQualityGoldenReleaseDecisionV1");
    }
}
