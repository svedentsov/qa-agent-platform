package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericEvaluatorTemplateMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V596__Create_numeric_evaluator_template_successors.sql"
    );
    private static final Path GENERATOR = Path.of(
        "scripts/push-quality/"
            + "generate-pcqg-e11-numeric-template-migration.mjs"
    );
    private static final Path EVIDENCE_MATRIX = Path.of(
        "docs/plans/push-content-quality-gate/"
            + "48c-numeric-evaluator-prompt-migration-matrix.json"
    );
    private static final String START = "$pcqg_e11_v596$\n";
    private static final String END = "\n$pcqg_e11_v596$::jsonb";

    @Test
    void versionsEveryBootstrapPromptWithAnIndividuallyVisibleNumericRubric()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        int start = migration.indexOf(START);
        int end = migration.indexOf(END, start + START.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        JsonNode rows = new ObjectMapper().readTree(
            migration.substring(start + START.length(), end)
        );

        assertThat(rows.isArray()).isTrue();
        assertThat(rows.size()).isEqualTo(51);
        Set<String> codes = new HashSet<>();
        Set<String> promptDigests = new HashSet<>();
        Set<String> anchorDigests = new HashSet<>();
        for (JsonNode row : rows) {
            String code = row.required("evaluatorCode").asText();
            assertThat(codes.add(code)).as(code).isTrue();
            JsonNode content = row.required("content");
            JsonNode rubric = content.required("numericRubric");
            JsonNode runtime = row.required("runtimeConfiguration");
            JsonNode scale = runtime.required("output")
                .required("scoreScale");
            String prompt = row.required("compiledPrompt").asText();

            assertThat(content.required("contentVersion").asText())
                .as(code)
                .isEqualTo("push-evaluator-template-content-v3");
            assertThat(content.required("rendererConfiguration")
                .required("configurationVersion").asText())
                .isEqualTo(
                    "push-evaluator-template-renderer-configuration-v2"
                );
            assertThat(rubric.required("rubricVersion").asText())
                .isEqualTo("push-evaluator-numeric-rubric-v1");
            assertThat(rubric.required("judgeRole").asText()).isNotBlank();
            assertThat(rubric.required("metricDefinition").asText())
                .isNotBlank();
            assertThat(rubric.required("procedure").isEmpty()).isFalse();
            assertThat(rubric.required("highScoreCriteria").isEmpty())
                .isFalse();
            assertThat(rubric.required("lowScoreCriteria").isEmpty())
                .isFalse();
            assertThat(rubric.required("reasonPolicy").asText()).isNotBlank();
            assertThat(rubric.required("evidencePolicy").asText())
                .isNotBlank();

            assertThat(content.required("examples").size()).isEqualTo(3);
            assertThat(content.required("examples").findValuesAsText("kind"))
                .containsExactlyInAnyOrder("GOOD", "BAD", "BOUNDARY");
            assertThat(content.required("examples")
                .findValues("expectedScore"))
                .allSatisfy(score -> assertThat(score.isNumber()).isTrue());
            assertThat(content.required("examples")
                .findValues("expectedOutcome"))
                .allSatisfy(outcome -> assertThat(outcome.isNull()).isTrue());

            assertThat(runtime.required("configurationVersion").asText())
                .isEqualTo("push-configurable-evaluator-runtime-v2");
            assertThat(runtime.required("output")
                .required("schemaVersion").asText())
                .isEqualTo("configurable-evaluator-score-v2");
            int anchorCount = scale.required("anchors").size();
            assertThat(anchorCount).isIn(2, 5);
            assertThat(scale.required("allowedValues").size())
                .isEqualTo(anchorCount);
            assertThat(anchorDigests.add(sha256(
                scale.required("anchors").toString()
            ))).as(code).isTrue();
            scale.required("anchors").forEach(anchor -> assertThat(prompt)
                .contains(anchor.required("description").asText()));

            assertThat(prompt.getBytes(StandardCharsets.UTF_8).length)
                .isLessThanOrEqualTo(16_384);
            assertThat(prompt).contains(
                rubric.required("judgeRole").asText(),
                rubric.required("metricDefinition").asText(),
                rubric.required("reasonPolicy").asText(),
                rubric.required("evidencePolicy").asText(),
                "Ожидаемый score: 1",
                "Ожидаемый score: 0"
            ).doesNotContain(
                "COMPLIANT",
                "VIOLATION",
                "REVIEW",
                "ABSTAIN",
                "SOURCE_EXCEPTION",
                "TOVSRC-",
                "NORMALIZED_",
                "evidenceIndex."
            );
            if (anchorCount == 5) {
                assertThat(prompt).contains("Ожидаемый score: 0.5");
            }
            String digest = sha256(prompt);
            assertThat(row.required("promptDigest").asText())
                .isEqualTo(digest);
            assertThat(promptDigests.add(digest)).as(code).isTrue();
        }

        assertThat(codes).hasSize(51);
        assertThat(promptDigests).hasSize(51);
        assertThat(anchorDigests).hasSize(51);
        JsonNode evidence = new ObjectMapper().readTree(
            Files.readString(EVIDENCE_MATRIX)
        );
        assertThat(evidence.required("rows").size()).isEqualTo(51);
        assertThat(evidence.required("rows").findValuesAsText(
            "evaluatorCode"
        )).containsExactlyInAnyOrderElementsOf(codes);
        assertThat(evidence.required("rows").findValuesAsText(
            "intermediatePromptDigest"
        )).containsExactlyInAnyOrderElementsOf(promptDigests);
        assertThat(evidence.required("rows").findValuesAsText(
            "structuralContractStatus"
        )).containsOnly("PASS");
        assertThat(evidence.required("rows").findValuesAsText(
            "individualReviewStatus"
        )).containsOnly("PENDING");
        assertThat(migration)
            .contains("INSERT INTO push_evaluator_template_versions")
            .contains("UPDATE push_evaluator_template_definitions")
            .contains("COALESCE(MAX(existing.version_number), 0) + 1")
            .contains("definition.current_version_id=base.id")
            .contains("definition.production_version_id=base.id")
            .contains("version.id IS NULL")
            .doesNotContain("base.version_number + 1")
            .doesNotContain("UPDATE push_evaluator_template_versions");
        assertThat(Files.readString(GENERATOR))
            .contains("Expected exact 51-row inventories")
            .contains("--check");
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(
                value.getBytes(StandardCharsets.UTF_8)
            )
        );
    }
}
