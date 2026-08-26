package com.svedentsov.qa.pushquality.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("push-quality-migration-contract")
class PushActiveRendererDecisionContractMigrationContractTest {

    private static final Set<String> TARGET_EVALUATORS = Set.of(
            "INSIGHT_RUSSIAN_AGREEMENT",
            "INSIGHT_RUSSIAN_COLLOCATION",
            "INSIGHT_RUSSIAN_GOVERNMENT",
            "INSIGHT_RUSSIAN_ORTHOGRAPHY",
            "INSIGHT_RUSSIAN_SYNTAX",
            "TOV_INSIGHT_UTILIZATION",
            "TOV_PRODUCT_SCENARIO_FIT",
            "TOV_RUSSIAN_AGREEMENT",
            "TOV_RUSSIAN_COLLOCATION",
            "TOV_RUSSIAN_GOVERNMENT",
            "TOV_RUSSIAN_ORTHOGRAPHY",
            "TOV_RUSSIAN_SYNTAX");

    @Test
    void normalizesAllAffectedActiveRendererDecisionObjects() throws Exception {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V707__Normalize_active_renderer_decision_contract.sql"));

        TARGET_EVALUATORS.forEach(code -> assertThat(migration).contains("'" + code + "'"));
        assertThat(migration)
                .contains("jsonb_build_object(")
                .contains("'noContextRequired'")
                .contains("'notApplicable'")
                .contains("'review'")
                .contains("'reviewFactCheck'")
                .contains("'deferred'")
                .contains("? 'blocked'")
                .contains("SAMOKAT-20260827-RENDERER-CONTRACT-V707")
                .contains("version.compiled_prompt <> source.compiled_prompt")
                .contains("version.prompt_digest <> source.prompt_digest");
    }
}
