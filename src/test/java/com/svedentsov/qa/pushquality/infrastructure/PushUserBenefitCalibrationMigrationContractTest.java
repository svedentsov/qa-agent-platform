package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptCompiler;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptLintValidator;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorRenderer;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static com.svedentsov.qa.pushquality.infrastructure.PushMigrationContractJson.withoutRetiredLaunchInputs;

@Tag("push-quality-migration-contract")
class PushUserBenefitCalibrationMigrationContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();
    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V637__Calibrate_user_benefit_evaluator.sql"
    );
    private static final Path MANIFEST = Path.of(
        "docs/plans/push-content-quality-gate/"
            + "51i-editorial-evaluator-target-manifest.json"
    );
    private static final String START = "$pcqg_user_benefit_v637$";
    private static final String END = "$pcqg_user_benefit_v637$::jsonb";
    private static final Pattern UPDATE_TARGET = Pattern.compile(
        "(?im)^UPDATE\\s+([a-z_]+)"
    );

    @Test
    void publishesTheReviewedUserBenefitContractWithRendererParity()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        JsonNode payload = payload(migration);
        JsonNode manifest = MAPPER.readTree(Files.readString(MANIFEST));
        JsonNode target = null;
        for (JsonNode row : manifest.required("rows")) {
            if ("TOV_USER_BENEFIT".equals(
                row.required("evaluatorCode").asText()
            )) {
                target = row;
                break;
            }
        }

        assertThat(target).isNotNull();
        assertThat(payload.required("evaluatorCode").asText())
            .isEqualTo("TOV_USER_BENEFIT");
        // V637 is an immutable historical calibration. The current target
        // manifest is allowed to evolve prompt wording and examples; retain
        // parity only for the stable evaluator/context identity contract.
        assertThat(payload.required("content").required("objective"))
            .isEqualTo(target.required("content").required("objective"));
        assertThat(payload.required("content")
            .required("requiredReferenceTypes")).isEmpty();
        assertThat(target.required("content")
            .required("requiredReferenceTypes")).isEmpty();
        assertThat(payload.required("content")
            .required("missingContextOutcome"))
            .isEqualTo(target.required("content")
                .required("missingContextOutcome"));
        assertThat(payload.required("modelConfiguration")).isEqualTo(
            target.required("modelConfiguration")
        );
        JsonNode runtimeNode = withoutRetiredLaunchInputs(
            payload.required("runtimeConfiguration")
        );
        assertThat(runtimeNode).isEqualTo(
            target.required("runtimeConfiguration")
        );

        GlobalEvaluatorContent content = MAPPER.treeToValue(
            payload.required("content"),
            GlobalEvaluatorContent.class
        );
        RuntimeConfiguration runtime = MAPPER.treeToValue(
            runtimeNode,
            RuntimeConfiguration.class
        );
        String rendered = new PushGlobalEvaluatorRenderer().render(
            "TOV_USER_BENEFIT",
            content,
            runtime
        );
        var compiler = new PushEvaluatorPromptCompiler(
            new PushEvaluatorPromptLintValidator(),
            new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
            )
        );

        assertThat(payload.required("compiledPrompt").asText())
            .isEqualTo(rendered)
            .contains(
                "Точные базовые коэффициенты, не минимальные пороги",
                "score=max(коэффициенты)",
                "напиток к готовой еде",
                "максимум и итоговая оценка равны 0,67"
            )
            .doesNotContain(
                "Минимумы:",
                "{\"reason\":\"Есть ассортимент\""
            );
        assertThat(rendered.length()).isLessThanOrEqualTo(4_000);
        assertThat(rendered.getBytes(StandardCharsets.UTF_8).length)
            .isLessThanOrEqualTo(16_384);
        assertThat(compiler.digest(compiler.encode(rendered)))
            .isEqualTo(payload.required("promptDigest").asText());
        assertThat(payload.required("content").required("examples")
            .get(2).required("expectedScore").decimalValue())
            .isEqualByComparingTo("0.75");
        assertThat(payload.required("content").required("examples")
            .get(2).required("expectedEvidence"))
            .hasSize(2);
    }

    @Test
    void advancesOnlyTheDefinitionPointerAndKeepsHistoryImmutable()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        Matcher updates = UPDATE_TARGET.matcher(migration);

        assertThat(updates.find()).isTrue();
        assertThat(updates.group(1))
            .isEqualTo("push_evaluator_template_definitions");
        assertThat(updates.find()).isFalse();
        assertThat(migration)
            .contains(
                "Forward-only calibration of TOV_USER_BENEFIT",
                "Existing template versions and historical audit snapshots remain immutable",
                "INSERT INTO push_evaluator_template_versions",
                "successor.base_version_id",
                "definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id",
                "definition.current_version_id IS NOT DISTINCT FROM successor.base_version_id",
                "TOV_USER_BENEFIT calibrated successor failed integrity checks"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions",
                "TRUNCATE TABLE"
            );
    }

    private static JsonNode payload(String migration) throws Exception {
        int start = migration.indexOf(START);
        int end = migration.indexOf(END, start + START.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return MAPPER.readTree(
            migration.substring(start + START.length(), end)
        );
    }
}
