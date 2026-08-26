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
class PushMetaphorNaturalnessReferenceIsolationMigrationContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();
    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V638__Remove_metaphor_editorial_lexicon_input.sql"
    );
    private static final Path MANIFEST = Path.of(
        "docs/plans/push-content-quality-gate/"
            + "51i-editorial-evaluator-target-manifest.json"
    );
    private static final String START =
        "$pcqg_metaphor_naturalness_v638$";
    private static final String END =
        "$pcqg_metaphor_naturalness_v638$::jsonb";
    private static final Pattern UPDATE_TARGET = Pattern.compile(
        "(?im)^UPDATE\\s+([a-z_]+)"
    );

    @Test
    void publishesMetaphorEvaluatorWithoutUnrelatedProjectReference()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        JsonNode payload = payload(migration);
        JsonNode manifest = MAPPER.readTree(Files.readString(MANIFEST));
        JsonNode target = null;
        for (JsonNode row : manifest.required("rows")) {
            if ("TOV_METAPHOR_NATURALNESS".equals(
                row.required("evaluatorCode").asText()
            )) {
                target = row;
                break;
            }
        }

        assertThat(target).isNotNull();
        assertThat(payload.required("evaluatorCode").asText())
            .isEqualTo("TOV_METAPHOR_NATURALNESS");
        // V638 is an immutable historical seed. The current manifest may
        // legitimately evolve prompt wording and renderer presentation, so
        // compare only the stable evaluator/reference-isolation contract.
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
            "TOV_METAPHOR_NATURALNESS",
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
        assertThat(runtime.inputs())
            .noneMatch(input -> input.source().name()
                .equals("PROJECT_REFERENCE"));
        assertThat(payload.required("compiledPrompt").asText())
            .isEqualTo(rendered)
            .doesNotContain("reference_editorial_lexicon");
        assertThat(rendered.length()).isLessThanOrEqualTo(4_000);
        assertThat(rendered.getBytes(StandardCharsets.UTF_8).length)
            .isLessThanOrEqualTo(16_384);
        assertThat(compiler.digest(compiler.encode(rendered)))
            .isEqualTo(payload.required("promptDigest").asText());
    }

    @Test
    void advancesOnlyDefinitionPointerAndKeepsHistoryImmutable()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        Matcher updates = UPDATE_TARGET.matcher(migration);

        assertThat(updates.find()).isTrue();
        assertThat(updates.group(1))
            .isEqualTo("push_evaluator_template_definitions");
        assertThat(updates.find()).isFalse();
        assertThat(migration)
            .contains(
                "Remove the unrelated editorial lexicon",
                "Existing template versions and historical audit snapshots remain immutable",
                "INSERT INTO push_evaluator_template_versions",
                "successor.base_version_id",
                "requiredReferenceTypes'<>'[]'::jsonb",
                "source'='PROJECT_REFERENCE'",
                "reference-isolated successor failed integrity checks"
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
