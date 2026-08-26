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
class PushRussianLanguageCorrectnessMigrationContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();
    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V639__Add_russian_language_correctness_evaluator.sql"
    );
    private static final Path MANIFEST = Path.of(
        "docs/plans/push-content-quality-gate/"
            + "51i-editorial-evaluator-target-manifest.json"
    );
    private static final String START = "$pcqg_russian_language_v639$";
    private static final String END =
        "$pcqg_russian_language_v639$::jsonb";
    private static final Pattern UPDATE_TARGET = Pattern.compile(
        "(?im)^UPDATE\\s+([a-z_]+)"
    );

    @Test
    void seedsDedicatedRussianCorrectnessEvaluatorWithRendererParity()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        JsonNode payload = payload(migration);
        JsonNode manifest = MAPPER.readTree(Files.readString(MANIFEST));
        JsonNode target = null;
        for (JsonNode row : manifest.required("rows")) {
            if ("TOV_RUSSIAN_LANGUAGE_CORRECTNESS".equals(
                row.required("evaluatorCode").asText()
            )) {
                target = row;
                break;
            }
        }

        assertThat(target).isNotNull();
        assertThat(payload.required("evaluatorCode").asText())
            .isEqualTo("TOV_RUSSIAN_LANGUAGE_CORRECTNESS");
        assertThat(payload.required("familyCode").asText())
            .isEqualTo("STYLE");
        assertThat(payload.required("label").asText())
            .isEqualTo("Корректность русского языка");
        // V639 is an immutable historical seed. The live target manifest may
        // advance prompt wording/renderer versions without rewriting Flyway
        // history, while evaluator identity and reference isolation remain.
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
        assertThat(payload.required("modelConfiguration"))
            .isEqualTo(target.required("modelConfiguration"));
        JsonNode runtimeNode = withoutRetiredLaunchInputs(
            payload.required("runtimeConfiguration")
        );
        assertThat(runtimeNode)
            .isEqualTo(target.required("runtimeConfiguration"));
        assertThat(target.required("referenceEntryBindings")).isEmpty();

        GlobalEvaluatorContent content = MAPPER.treeToValue(
            payload.required("content"),
            GlobalEvaluatorContent.class
        );
        RuntimeConfiguration runtime = MAPPER.treeToValue(
            runtimeNode,
            RuntimeConfiguration.class
        );
        String rendered = new PushGlobalEvaluatorRenderer().render(
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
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

        assertThat(content.requiredReferenceTypes()).isEmpty();
        assertThat(content.missingContextOutcome().name())
            .isEqualTo("NO_CONTEXT_REQUIRED");
        assertThat(runtime.inputs()).noneMatch(input ->
            input.source().name().equals("PROJECT_REFERENCE"));
        assertThat(payload.required("compiledPrompt").asText())
            .isEqualTo(rendered)
            .contains(
                "Итог=(O+G+L+S)/4",
                "Восточная быстрая еда",
                "Привезём новое в азиатской готовой кухне",
                "итог=(1+0+0+1)/4=0,5",
                "Новинки азиатской кухни",
                "не исправляйте evidence"
            );
        assertThat(rendered.length()).isLessThanOrEqualTo(4_000);
        assertThat(rendered.getBytes(StandardCharsets.UTF_8).length)
            .isLessThanOrEqualTo(16_384);
        assertThat(compiler.digest(compiler.encode(rendered)))
            .isEqualTo(payload.required("promptDigest").asText());
        JsonNode boundary = payload.required("content")
            .required("examples").get(2);
        assertThat(boundary.required("expectedScore").decimalValue())
            .isEqualByComparingTo("0.5");
        assertThat(boundary.required("expectedEvidence")).hasSize(2);
        assertThat(boundary.required("expectedReason").asText())
            .contains("O=1", "G=0", "L=0", "S=1");
    }

    @Test
    void addsOneDefinitionAndOneImmutableInitialVersion()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        Matcher updates = UPDATE_TARGET.matcher(migration);

        assertThat(updates.find()).isTrue();
        assertThat(updates.group(1))
            .isEqualTo("push_evaluator_template_definitions");
        assertThat(updates.find()).isFalse();
        assertThat(migration)
            .contains(
                "Add a dedicated Russian-language correctness evaluator",
                "Existing template versions and historical audit snapshots remain immutable",
                "INSERT INTO push_evaluator_template_definitions",
                "INSERT INTO push_evaluator_template_versions",
                "1, NULL",
                "requiredReferenceTypes'='[]'::jsonb",
                "source'='PROJECT_REFERENCE'",
                "seed failed integrity checks"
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
