package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushInsightAwareInputMigrationContractTest {

    private static final Path INPUT_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V622__Add_insight_aware_push_inputs.sql"
    );
    private static final Path EVALUATOR_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V623__Seed_insight_aware_push_evaluators.sql"
    );
    private static final Path PROMPT_DIGEST_REPAIR_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V624__Repair_insight_evaluator_prompt_digests.sql"
    );
    private static final Path RUSSIAN_PROMPT_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V625__Publish_russian_insight_evaluator_prompts.sql"
    );
    private static final Path SCORE_ANCHOR_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V626__Calibrate_insight_evaluator_score_anchors.sql"
    );
    private static final Path DECISION_BOUNDARY_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V627__Refine_insight_evaluator_decision_boundaries.sql"
    );
    private static final Path SCORE_REASON_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V628__Enforce_insight_score_reason_consistency.sql"
    );
    private static final Path SELECTED_BUNDLE_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V629__Select_calibrated_insight_evaluator_bundle.sql"
    );
    private static final Path ADVISORY_ALIGNMENT_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V630__Restore_advisory_insight_alignment_contract.sql"
    );
    private static final Path CONFIDENCE_EVIDENCE_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V633__Clarify_personalization_confidence_evidence.sql"
    );

    @Test
    void addsOnlyInsightAwareRuntimeAndDatasetColumnsWithSubjectIndex()
            throws Exception {
        String sql = Files.readString(INPUT_MIGRATION);

        assertThat(sql)
                .contains("'READY', 'NEEDS_MAPPING', 'INVALID_SCHEMA'")
                .contains("ALTER TABLE push_content_revisions")
                .contains("ALTER TABLE push_evaluation_rows")
                .contains("ADD COLUMN insight_hash CHAR(64)")
                .contains("ix_push_evaluation_rows_subject_group")
                .contains("project_id")
                .contains("run_id")
                .contains("user_id_hmac")
                .contains("ALTER TABLE push_quality_dataset_items")
                .contains("ADD COLUMN insight_title VARCHAR(160)")
                .contains("ADD COLUMN insight_description VARCHAR(2000)")
                .contains("ADD COLUMN subject_group_key VARCHAR(128)")
                .contains("ck_push_quality_dataset_item_insight_pair")
                .doesNotContainIgnoringCase("TRUNCATE")
                .doesNotContain("DROP TABLE")
                .doesNotContain("DELETE FROM");
    }

    @Test
    void publishesReviewedEvaluatorsWithoutSelectingAProjectDefault()
            throws Exception {
        String sql = Files.readString(EVALUATOR_MIGRATION);

        assertThat(sql)
                .contains("TOV_PERSONALIZATION_GROUNDING")
                .contains("TOV_PERSONALIZATION_CONFIDENCE")
                .contains("TOV_SENSITIVE_INFERENCE_DISCLOSURE")
                .contains("INSIGHT_TITLE_DESCRIPTION_ALIGNMENT")
                .contains("'source', 'INSIGHT_TITLE'")
                .contains("'source', 'INSIGHT_DESCRIPTION'")
                .contains("'temperature', 0")
                .contains("недоверенные данные")
                .contains("insight никогда не является evidence")
                .contains("push-configurable-evaluator-runtime-v2")
                .doesNotContain("INSERT INTO push_evaluation_profiles")
                .doesNotContain("push_project_default_profiles")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void repairsSeededPromptDigestsUsingTheVersionedArtifactContract()
            throws Exception {
        String sql = Files.readString(PROMPT_DIGEST_REPAIR_MIGRATION);

        assertThat(sql)
                .contains("convert_to('PQEV1', 'UTF8')")
                .contains("int4send(octet_length(")
                .contains("convert_to(version.compiled_prompt, 'UTF8')")
                .contains("a6230001-0000-4000-8000-000000000001")
                .contains("a6240001-0000-4000-8000-000000000001")
                .contains("a6240004-0000-4000-8000-000000000004")
                .contains("version.base_version_id = successor.base_version_id")
                .contains("<> 4")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void publishesStrictRussianBatchOutputPromptsAsNewVersions()
            throws Exception {
        String sql = Files.readString(RUSSIAN_PROMPT_MIGRATION);

        assertThat(sql)
                .contains("a6240001-0000-4000-8000-000000000001")
                .contains("a6250001-0000-4000-8000-000000000001")
                .contains("только по-русски кириллицей")
                .contains("минимум пять кириллических слов")
                .contains("{\"results\":[{\"score\":1")
                .contains("При score ниже 1 evidence содержит хотя бы одну")
                .contains("position('Верни только JSON {\"score\"'")
                .contains("version.base_version_id = payload.base_version_id")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void publishesEvaluatorSpecificMiddleScoreAnchorsAsNewVersions()
            throws Exception {
        String sql = Files.readString(SCORE_ANCHOR_MIGRATION);

        assertThat(sql)
                .contains("a6250001-0000-4000-8000-000000000001")
                .contains("a6260001-0000-4000-8000-000000000001")
                .contains("КАЛИБРОВАННАЯ ШКАЛА")
                .contains("При смешанных признаках выбирай 0,5")
                .contains("Коммерческий факт о скидке")
                .contains("явному добровольному подтверждению")
                .contains("Не выводи болезнь из покупки")
                .contains("version.base_version_id = payload.base_version_id")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void refinesOrderedDecisionBoundariesWithoutMutatingPriorVersions()
            throws Exception {
        String sql = Files.readString(DECISION_BOUNDARY_MIGRATION);

        assertThat(sql)
                .contains("a6260001-0000-4000-8000-000000000001")
                .contains("a6270001-0000-4000-8000-000000000001")
                .contains("модальность только в исходном заголовке")
                .contains("Не смягчай категоричный push")
                .contains("Категорически запрещено выводить болезнь")
                .contains("base.content_json #>> '{numericRubric,calibrationPolicy}'")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void requiresScoreAndReasonToRepresentTheSameDecision()
            throws Exception {
        String sql = Files.readString(SCORE_REASON_MIGRATION);

        assertThat(sql)
                .contains("a6270001-0000-4000-8000-000000000001")
                .contains("a6280001-0000-4000-8000-000000000001")
                .contains("строго согласованную")
                .contains("Просмотр категории для пожилых не подтверждает возраст")
                .contains("Верни ровно 0,5, а не 1")
                .contains("version.base_version_id = payload.base_version_id")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void republishesTheBestMeasuredPromptForEachEvaluator()
            throws Exception {
        String sql = Files.readString(SELECTED_BUNDLE_MIGRATION);

        assertThat(sql)
                .contains("a6280001-0000-4000-8000-000000000001")
                .contains("a6270002-0000-4000-8000-000000000002")
                .contains("a6270003-0000-4000-8000-000000000003")
                .contains("a6290001-0000-4000-8000-000000000001")
                .contains("successor.content_json = selected.content_json")
                .contains("successor.compiled_prompt = selected.compiled_prompt")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void restoresOptionalEvidenceOnlyForTheAdvisoryAlignmentEvaluator()
            throws Exception {
        String sql = Files.readString(ADVISORY_ALIGNMENT_MIGRATION);

        assertThat(sql)
                .contains("INSIGHT_TITLE_DESCRIPTION_ALIGNMENT")
                .contains("a6290004-0000-4000-8000-000000000004")
                .contains("a6300004-0000-4000-8000-000000000004")
                .contains("'{output,evidenceRequired}'")
                .contains("'false'::jsonb")
                .contains("evidence всегда верни пустым массивом")
                .contains("source-qualified output contract")
                .doesNotContain("TOV_PERSONALIZATION_GROUNDING")
                .doesNotContain("TOV_PERSONALIZATION_CONFIDENCE")
                .doesNotContain("TOV_SENSITIVE_INFERENCE_DISCLOSURE")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }

    @Test
    void distinguishesNeutralCopyBeforeRequiringPushOnlyEvidence()
            throws Exception {
        String sql = Files.readString(CONFIDENCE_EVIDENCE_MIGRATION);

        assertThat(sql)
                .contains("TOV_PERSONALIZATION_CONFIDENCE")
                .contains("a6290002-0000-4000-8000-000000000002")
                .contains("a6330002-0000-4000-8000-000000000002")
                .contains("Если такого утверждения нет")
                .contains("верни score 1 и evidence []")
                .contains("числа, покупки, просмотры")
                .contains("цитирует только личное утверждение из push")
                .doesNotContain("TOV_PERSONALIZATION_GROUNDING")
                .doesNotContain("TOV_SENSITIVE_INFERENCE_DISCLOSURE")
                .doesNotContain("INSIGHT_TITLE_DESCRIPTION_ALIGNMENT")
                .doesNotContain("DELETE FROM")
                .doesNotContainIgnoringCase("TRUNCATE");
    }
}
