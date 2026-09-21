package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptCompiler;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptLintValidator;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorRenderer;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PROMPT_TOKEN_BUDGET;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushModeAwareNumericEvaluatorArtifactsMigrationContractTest {

    private static final int LEGACY_MAX_PROMPT_CHARACTERS = 4_000;
    private static final int LEGACY_MAX_PROMPT_BYTES = 16_384;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Encoding MODEL_ENCODING = Encodings
        .newDefaultEncodingRegistry()
        .getEncoding(EncodingType.O200K_BASE.getName())
        .orElseThrow();
    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V602__Create_mode_aware_numeric_evaluator_template_successors.sql"
    );
    private static final String APPLIED_V602_SHA256 =
        "9a88ab675ecdaa2cf70c612fca2eaf163a86416629becf86c90f2d4ee1474864";
    private static final String START = "$pcqg_e11_v602$\n";
    private static final String END = "\n$pcqg_e11_v602$::jsonb";
    private static final Set<String> BINARY_CODES = Set.of(
        "TOV_AGE_RATING",
        "TOV_EMOJI_COUNT",
        "TOV_EMOJI_SPACING",
        "TOV_FLAG_EMOJI",
        "TOV_KEYCAP_DIGIT",
        "TOV_QUESTION_MARK",
        "TOV_RAW_EXTERNAL_LINK",
        "TOV_RELATIVE_LENGTH",
        "TOV_TITLE_LENGTH"
    );
    private static final Pattern MODEL_OWNED_OUTCOME_VOCABULARY =
        Pattern.compile(
            "(?i)(COMPLIANT|VIOLATION|REVIEW|ABSTAIN|SOURCE_EXCEPTION|"
                + "TOVSRC-|expectedOutcome|allowedOutcomes|"
                + "\\\"(?:status|verdict|outcome)\\\")"
        );
    private static final Pattern UPDATE_TARGET = Pattern.compile(
        "(?im)^UPDATE\\s+([a-z_]+)"
    );

    @Test
    void keepsAllModeAwareTemplatesAndCalibrationCasesAligned()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        JsonNode templates = embeddedPayload(migration);
        JsonNode matrix = calibrationMatrix(templates);

        assertThat(templates.isArray()).isTrue();
        assertThat(templates.size()).isEqualTo(51);
        assertThat(matrix.required("schemaVersion").asText())
            .isEqualTo("pcqg-e11-mode-aware-calibration-cases-v2");
        assertThat(matrix.required("sourceMigration").asText())
            .isEqualTo("V602");
        assertThat(matrix.required("evaluatorCount").asInt()).isEqualTo(51);
        assertThat(matrix.required("caseCount").asInt()).isEqualTo(153);
        assertThat(matrix.required("binaryEvaluatorCount").asInt())
            .isEqualTo(9);
        assertThat(matrix.required("continuousEvaluatorCount").asInt())
            .isEqualTo(42);
        assertThat(matrix.required("rows").size()).isEqualTo(51);

        Map<String, JsonNode> matrixByCode = rowsByCode(
            matrix.required("rows")
        );
        Set<String> templateCodes = new HashSet<>();
        Set<String> promptDigests = new HashSet<>();
        Set<String> contentDigests = new HashSet<>();
        Set<String> binaryCodes = new HashSet<>();
        int calibrationCaseCount = 0;
        int referenceRowCount = 0;
        int referenceSlotCount = 0;
        var promptCompiler = new PushEvaluatorPromptCompiler(
            new PushEvaluatorPromptLintValidator(),
            new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
            )
        );
        var renderer = new PushGlobalEvaluatorRenderer();

        for (JsonNode template : templates) {
            String code = template.required("evaluatorCode").asText();
            assertThat(templateCodes.add(code)).as(code).isTrue();
            JsonNode matrixRow = matrixByCode.get(code);
            assertThat(matrixRow).as(code).isNotNull();

            JsonNode content = template.required("content");
            JsonNode runtime = template.required("runtimeConfiguration");
            JsonNode output = runtime.required("output");
            JsonNode scale = output.required("scoreScale");
            String mode = scale.required("mode").asText();
            String prompt = template.required("compiledPrompt").asText();

            assertThat(runtime.required("configurationVersion").asText())
                .as(code)
                .isEqualTo("push-configurable-evaluator-runtime-v2");
            assertThat(output.required("schemaVersion").asText())
                .as(code)
                .isEqualTo("configurable-evaluator-score-v2");
            assertThat(output.required("allowedOutcomes").isEmpty())
                .as(code)
                .isTrue();
            assertThat(scale.required("scaleVersion").asText())
                .as(code)
                .isEqualTo("push-evaluator-score-scale-v2");
            assertThat(scale.required("direction").asText())
                .as(code)
                .isEqualTo("HIGHER_IS_BETTER");

            if ("BINARY".equals(mode)) {
                binaryCodes.add(code);
                assertThat(decimalValues(scale.required("allowedValues")))
                    .as(code)
                    .containsExactly(BigDecimal.ZERO, BigDecimal.ONE);
                assertThat(scale.required("anchors").size()).as(code)
                    .isEqualTo(2);
            } else {
                assertThat(mode).as(code).isEqualTo("CONTINUOUS");
                assertThat(scale.required("allowedValues").isEmpty())
                    .as(code)
                    .isTrue();
                assertThat(scale.required("anchors").size()).as(code)
                    .isGreaterThanOrEqualTo(3);
            }
            scale.required("anchors").forEach(anchor -> assertBoundedScore(
                code,
                anchor.required("value")
            ));

            assertThat(prompt.length()).as(code)
                .isLessThanOrEqualTo(LEGACY_MAX_PROMPT_CHARACTERS);
            assertThat(prompt.getBytes(StandardCharsets.UTF_8).length).as(code)
                .isLessThanOrEqualTo(LEGACY_MAX_PROMPT_BYTES);
            assertThat(MODEL_ENCODING.countTokens(prompt)).as(code)
                .isLessThanOrEqualTo(PROMPT_TOKEN_BUDGET);
            assertThat(promptCompiler.lint(prompt)).as(code)
                .noneMatch(issue ->
                    issue.severity() == IssueSeverity.ERROR
                        && !"PROMPT_INTERNAL_EVALUATOR_CODE_FORBIDDEN".equals(
                            issue.code()
                        )
                );
            String rendered = renderer.render(
                code,
                MAPPER.treeToValue(content, GlobalEvaluatorContent.class),
                MAPPER.treeToValue(
                    supportedRuntime(runtime),
                    RuntimeConfiguration.class
                )
            );
            assertThat(rendered).as(code)
                .isNotBlank()
                .contains("{\"score\"", "\"reason\"", "\"evidence\"");
            assertThat(MODEL_OWNED_OUTCOME_VOCABULARY.matcher(prompt).find())
                .as(code)
                .isFalse();
            assertThat(prompt).as(code).contains(
                "{\"score\"",
                "\"reason\"",
                "\"evidence\""
            );

            String promptDigest = template.required("promptDigest").asText();
            String contentDigest = template.required("contentDigest").asText();
            assertThat(promptDigest).as(code).matches("[0-9a-f]{64}")
                .isEqualTo(artifactDigest(prompt));
            assertThat(contentDigest).as(code).matches("[0-9a-f]{64}")
                .isEqualTo(sha256(stableJson(content)));
            assertThat(promptDigests.add(promptDigest)).as(code).isTrue();
            assertThat(contentDigests.add(contentDigest)).as(code).isTrue();

            assertMatrixRowMatchesTemplate(code, template, matrixRow);
            calibrationCaseCount += matrixRow.required("cases").size();

            Set<String> requiredReferences = textSet(
                content.required("requiredReferenceTypes")
            );
            Set<String> matrixReferences = normalizedReferenceTypes(
                matrixRow.required("requiredDictionaries")
            );
            assertThat(requiredReferences).as(code)
                .containsExactlyInAnyOrderElementsOf(matrixReferences);
            if (!requiredReferences.isEmpty()) {
                referenceRowCount++;
                referenceSlotCount += requiredReferences.size();
            }
        }

        assertThat(templateCodes).containsExactlyInAnyOrderElementsOf(
            matrixByCode.keySet()
        );
        assertThat(binaryCodes).containsExactlyInAnyOrderElementsOf(
            BINARY_CODES
        );
        assertThat(templateCodes).hasSize(51);
        assertThat(promptDigests).hasSize(51);
        assertThat(contentDigests).hasSize(51);
        assertThat(calibrationCaseCount).isEqualTo(153);
        assertThat(referenceRowCount).isEqualTo(28);
        assertThat(referenceSlotCount).isEqualTo(50);
        assertFrequencyContextIsRequired(templates, matrixByCode);
    }

    @Test
    void keepsEveryEvidenceQuoteLiteralAndUnambiguousAtOccurrenceOne()
        throws Exception {
        JsonNode templates = embeddedPayload(Files.readString(MIGRATION));
        int evidenceCount = 0;

        for (JsonNode template : templates) {
            String code = template.required("evaluatorCode").asText();
            for (JsonNode example : template.required("content")
                .required("examples")) {
                String scenario = example.required("kind").asText();
                for (JsonNode evidence : example.required("expectedEvidence")) {
                    evidenceCount++;
                    String field = evidence.required("field").asText();
                    assertThat(field).as(code + "/" + scenario)
                        .isIn("title", "description");
                    String quote = evidence.required("exactExcerpt").asText();
                    assertThat(quote).as(code + "/" + scenario).isNotBlank();
                    String source = example.required(field).asText();
                    assertThat(countOccurrences(source, quote))
                        .as(code + "/" + scenario + "/" + field
                            + "/" + quote)
                        .isEqualTo(1);
                }
            }
        }

        assertThat(evidenceCount).isEqualTo(228);
    }

    @Test
    void createsOnlyForwardSuccessorsAndMovesDefinitionPointers()
        throws Exception {
        byte[] migrationBytes = Files.readAllBytes(MIGRATION);
        String migration = new String(migrationBytes, StandardCharsets.UTF_8);
        assertThat(sha256(migrationBytes)).isEqualTo(APPLIED_V602_SHA256);
        List<String> updateTargets = new ArrayList<>();
        Matcher updates = UPDATE_TARGET.matcher(migration);
        while (updates.find()) {
            updateTargets.add(updates.group(1));
        }

        assertThat(migration).contains(
            "forward-only mode-aware numeric prompt successors",
            "Applied V596-V600 artifacts remain immutable",
            "operator-created",
            "INSERT INTO push_evaluator_template_versions",
            "COALESCE(MAX(v.version_number),0)+1",
            "definition.current_version_id=base.id",
            "definition.production_version_id=base.id",
            "WHERE NOT EXISTS",
            "definition.current_version_id=(item->>'baseVersionId')::uuid",
            "definition.production_version_id=(item->>'baseVersionId')::uuid",
            "successor.id IS NULL",
            "successor.id IS NOT NULL",
            "AND base.id IS NOT NULL",
            "successor.base_version_id IS NOT DISTINCT FROM (item->>'baseVersionId')::uuid",
            "definition.current_version_id IS NOT DISTINCT FROM definition.production_version_id",
            "definition.current_version_id IS DISTINCT FROM (item->>'baseVersionId')::uuid",
            "pending_reconciliation_count",
            "require authenticated API reconciliation",
            "RAISE NOTICE",
            "unsafe definition state"
        ).doesNotContain(
            "UPDATE push_evaluator_template_versions",
            "DELETE FROM push_evaluator_template_versions",
            "DELETE FROM push_evaluator_template_definitions",
            "TRUNCATE TABLE",
            "ALTER TABLE push_evaluator_template_versions"
        );
        assertThat(updateTargets).containsExactly(
            "push_evaluator_template_definitions"
        );
    }

    private static JsonNode embeddedPayload(String migration) throws Exception {
        int start = migration.indexOf(START);
        int end = migration.indexOf(END, start + START.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return MAPPER.readTree(
            migration.substring(start + START.length(), end)
        );
    }

    private static JsonNode calibrationMatrix(JsonNode templates) {
        ObjectNode matrix = MAPPER.createObjectNode();
        ArrayNode rows = matrix.putArray("rows");
        int binaryCount = 0;
        int caseCount = 0;

        for (JsonNode template : templates) {
            JsonNode runtime = template.required("runtimeConfiguration");
            JsonNode output = runtime.required("output");
            JsonNode scale = output.required("scoreScale");
            String mode = scale.required("mode").asText();
            if ("BINARY".equals(mode)) {
                binaryCount++;
            }

            ObjectNode row = rows.addObject();
            row.put("code", template.required("evaluatorCode").asText());
            row.put("evaluatorCode", template.required("evaluatorCode")
                .asText());
            row.put("templateVersionId", template.required("versionId")
                .asText());
            row.put("promptDigest", template.required("promptDigest")
                .asText());
            row.put("scoreScaleVersion", scale.required("scaleVersion")
                .asText());
            row.put("runtimeVersion", runtime.required("configurationVersion")
                .asText());
            row.put("schemaVersion", output.required("schemaVersion")
                .asText());
            row.put("scoreScaleMode", mode);
            if ("BINARY".equals(mode)) {
                ArrayNode allowedScores = row.putArray("allowedScores");
                allowedScores.add(BigDecimal.ZERO);
                allowedScores.add(BigDecimal.ONE);
                row.put("outcomeMapping", "BINARY_SCORE_0_OR_1");
            } else {
                row.putNull("allowedScores");
                row.put("outcomeMapping", "CONTINUOUS_SCORE_0_TO_1");
            }
            row.set("requiredDictionaries", template.required("content")
                .required("requiredReferenceTypes"));

            ArrayNode cases = row.putArray("cases");
            for (JsonNode example : template.required("content")
                .required("examples")) {
                ObjectNode calibrationCase = cases.addObject();
                calibrationCase.put("scenario", example.required("kind")
                    .asText());
                calibrationCase.put("ordinal", cases.size());
                calibrationCase.set("title", example.required("title"));
                calibrationCase.set("description", example.required(
                    "description"
                ));
                calibrationCase.set("expectedScore", example.required(
                    "expectedScore"
                ));
                calibrationCase.set("expectedReason", example.required(
                    "expectedReason"
                ));
                calibrationCase.set("expectedEvidence", example.required(
                    "expectedEvidence"
                ));
                calibrationCase.set("context", example.required("context"));
                JsonNode proposedTotal = example.path("context")
                    .path("proposedTotalInSevenDays");
                if (!proposedTotal.isMissingNode()) {
                    calibrationCase.set(
                        "proposedTotalInSevenDays",
                        proposedTotal
                    );
                }
                caseCount++;
            }
        }

        matrix.put(
            "schemaVersion",
            "pcqg-e11-mode-aware-calibration-cases-v2"
        );
        matrix.put("sourceMigration", "V602");
        matrix.put("evaluatorCount", templates.size());
        matrix.put("caseCount", caseCount);
        matrix.put("binaryEvaluatorCount", binaryCount);
        matrix.put(
            "continuousEvaluatorCount",
            templates.size() - binaryCount
        );
        return matrix;
    }

    private static JsonNode supportedRuntime(JsonNode runtime) {
        ObjectNode copy = runtime.deepCopy();
        ArrayNode supportedInputs = MAPPER.createArrayNode();
        Set<String> supportedSources = Set.of(
            "CAMPAIGN_CONTEXT",
            "INSIGHT_TITLE",
            "INSIGHT_DESCRIPTION",
            "TITLE",
            "DESCRIPTION",
            "PROJECT_REFERENCE"
        );
        for (JsonNode input : runtime.required("inputs")) {
            if (supportedSources.contains(input.required("source").asText())) {
                supportedInputs.add(input);
            }
        }
        copy.set("inputs", supportedInputs);
        return copy;
    }

    private static Map<String, JsonNode> rowsByCode(JsonNode rows) {
        Map<String, JsonNode> result = new HashMap<>();
        rows.forEach(row -> {
            String code = row.required("code").asText();
            assertThat(row.required("evaluatorCode").asText()).as(code)
                .isEqualTo(code);
            assertThat(result.put(code, row)).as(code).isNull();
        });
        return result;
    }

    private static void assertMatrixRowMatchesTemplate(
        String code,
        JsonNode template,
        JsonNode matrixRow
    ) {
        JsonNode scale = template.required("runtimeConfiguration")
            .required("output")
            .required("scoreScale");
        String mode = scale.required("mode").asText();
        assertThat(matrixRow.required("templateVersionId").asText())
            .as(code)
            .isEqualTo(template.required("versionId").asText());
        assertThat(matrixRow.required("promptDigest").asText()).as(code)
            .isEqualTo(template.required("promptDigest").asText());
        assertThat(matrixRow.required("scoreScaleVersion").asText()).as(code)
            .isEqualTo(scale.required("scaleVersion").asText());
        assertThat(matrixRow.required("runtimeVersion").asText()).as(code)
            .isEqualTo("push-configurable-evaluator-runtime-v2");
        assertThat(matrixRow.required("schemaVersion").asText()).as(code)
            .isEqualTo("configurable-evaluator-score-v2");
        assertThat(matrixRow.required("scoreScaleMode").asText()).as(code)
            .isEqualTo(mode);

        if ("BINARY".equals(mode)) {
            assertThat(decimalValues(matrixRow.required("allowedScores")))
                .as(code)
                .containsExactly(BigDecimal.ZERO, BigDecimal.ONE);
            assertThat(matrixRow.required("outcomeMapping").asText()).as(code)
                .isEqualTo("BINARY_SCORE_0_OR_1");
        } else {
            assertThat(matrixRow.required("allowedScores").isNull()).as(code)
                .isTrue();
            assertThat(matrixRow.required("outcomeMapping").asText()).as(code)
                .isEqualTo("CONTINUOUS_SCORE_0_TO_1");
        }

        Map<String, JsonNode> examplesByKind = new HashMap<>();
        template.required("content").required("examples").forEach(example ->
            examplesByKind.put(example.required("kind").asText(), example)
        );
        assertThat(examplesByKind.keySet()).as(code)
            .containsExactlyInAnyOrder("GOOD", "BAD", "BOUNDARY");
        assertThat(matrixRow.required("cases").size()).as(code).isEqualTo(3);
        int expectedOrdinal = 1;
        for (JsonNode calibrationCase : matrixRow.required("cases")) {
            String scenario = calibrationCase.required("scenario").asText();
            assertThat(calibrationCase.required("ordinal").asInt()).as(code)
                .isEqualTo(expectedOrdinal++);
            assertBoundedScore(
                code + "/" + scenario,
                calibrationCase.required("expectedScore")
            );
            BigDecimal expectedScore = calibrationCase
                .required("expectedScore")
                .decimalValue();
            assertThat(expectedScore.stripTrailingZeros().scale())
                .as(code + "/" + scenario)
                .isLessThanOrEqualTo(4);
            if ("BINARY".equals(mode)) {
                assertThat(expectedScore).as(code + "/" + scenario)
                    .isIn(BigDecimal.ZERO, BigDecimal.ONE);
            }
            JsonNode example = examplesByKind.get(scenario);
            assertThat(example).as(code + "/" + scenario).isNotNull();
            assertThat(example.required("title")).as(code + "/" + scenario)
                .isEqualTo(calibrationCase.required("title"));
            assertThat(example.required("description"))
                .as(code + "/" + scenario)
                .isEqualTo(calibrationCase.required("description"));
            assertThat(example.required("expectedScore"))
                .as(code + "/" + scenario)
                .isEqualTo(calibrationCase.required("expectedScore"));
            assertThat(example.required("expectedReason"))
                .as(code + "/" + scenario)
                .isEqualTo(calibrationCase.required("expectedReason"));
            assertThat(example.required("expectedEvidence"))
                .as(code + "/" + scenario)
                .isEqualTo(calibrationCase.required("expectedEvidence"));
            assertThat(example.required("context"))
                .as(code + "/" + scenario)
                .isEqualTo(calibrationCase.required("context"));
        }
    }

    private static void assertFrequencyContextIsRequired(
        JsonNode templates,
        Map<String, JsonNode> matrixByCode
    ) {
        JsonNode frequency = null;
        for (JsonNode template : templates) {
            if ("TOV_CULTURAL_REFERENCE_FREQUENCY".equals(
                template.required("evaluatorCode").asText()
            )) {
                frequency = template;
                break;
            }
        }
        assertThat(frequency).isNotNull();
        List<JsonNode> campaignContextInputs = new ArrayList<>();
        frequency.required("runtimeConfiguration").required("inputs")
            .forEach(input -> {
                if ("CAMPAIGN_CONTEXT".equals(
                    input.required("source").asText()
                )) {
                    campaignContextInputs.add(input);
                }
            });
        assertThat(campaignContextInputs).hasSize(1);
        assertThat(campaignContextInputs.getFirst().required("name").asText())
            .isEqualTo("campaign_context");
        assertThat(campaignContextInputs.getFirst().required("required")
            .asBoolean()).isTrue();

        JsonNode matrixRow = matrixByCode.get(
            "TOV_CULTURAL_REFERENCE_FREQUENCY"
        );
        List<String> proposedTotals = new ArrayList<>();
        matrixRow.required("cases").forEach(calibrationCase ->
            proposedTotals.add(calibrationCase.required(
                "proposedTotalInSevenDays"
            ).asText())
        );
        assertThat(proposedTotals).containsExactly("2", "4", "3");
    }

    private static List<BigDecimal> decimalValues(JsonNode array) {
        List<BigDecimal> values = new ArrayList<>();
        array.forEach(value -> values.add(value.decimalValue()));
        return values;
    }

    private static Set<String> textSet(JsonNode array) {
        Set<String> result = new HashSet<>();
        array.forEach(value -> assertThat(result.add(value.asText()))
            .as(value.asText())
            .isTrue());
        return result;
    }

    private static Set<String> normalizedReferenceTypes(JsonNode array) {
        Set<String> result = new HashSet<>();
        array.forEach(value -> {
            String type = value.asText();
            if ("PRODUCT_CATALOG_SNAPSHOT".equals(type)) {
                type = "PRODUCT_CATALOG";
            }
            assertThat(result.add(type)).as(type).isTrue();
        });
        return result;
    }

    private static void assertBoundedScore(String label, JsonNode score) {
        assertThat(score.isNumber()).as(label).isTrue();
        assertThat(score.decimalValue()).as(label)
            .isBetween(BigDecimal.ZERO, BigDecimal.ONE);
    }

    private static int countOccurrences(String source, String quote) {
        int count = 0;
        int fromIndex = 0;
        while (fromIndex <= source.length() - quote.length()) {
            int occurrence = source.indexOf(quote, fromIndex);
            if (occurrence < 0) {
                break;
            }
            count++;
            fromIndex = occurrence + 1;
        }
        return count;
    }

    private static String stableJson(JsonNode value) throws Exception {
        if (value.isArray()) {
            List<String> elements = new ArrayList<>();
            value.forEach(element -> {
                try {
                    elements.add(stableJson(element));
                } catch (Exception exception) {
                    throw new IllegalStateException(exception);
                }
            });
            return "[" + String.join(",", elements) + "]";
        }
        if (value.isObject()) {
            List<String> fields = new ArrayList<>();
            value.properties().forEach(entry -> {
                try {
                    fields.add(MAPPER.writeValueAsString(entry.getKey())
                        + ":" + stableJson(entry.getValue()));
                } catch (Exception exception) {
                    throw new IllegalStateException(exception);
                }
            });
            fields.sort(String::compareTo);
            return "{" + String.join(",", fields) + "}";
        }
        return MAPPER.writeValueAsString(value);
    }

    private static String artifactDigest(String value) throws Exception {
        byte[] prompt = value.getBytes(StandardCharsets.UTF_8);
        byte[] artifact = ByteBuffer.allocate(9 + prompt.length)
            .put(new byte[]{'P', 'Q', 'E', 'V', '1'})
            .putInt(prompt.length)
            .put(prompt)
            .array();
        return sha256(artifact);
    }

    private static String sha256(String value) throws Exception {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(value)
        );
    }
}
