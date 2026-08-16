package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;

import java.util.Iterator;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticOutputSchemaRegistryTest {

    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup FAMILY =
            EvaluatorRuleGroup.valueOf("CONTENT_SHAPE");
    private final ObjectMapper mapper = new ObjectMapper();
    private final PushSemanticOutputSchemaRegistry registry =
            new PushSemanticOutputSchemaRegistry();
    private final SchemaRegistry validators =
            SchemaRegistry.withDefaultDialect(
                    SpecificationVersion.DRAFT_2020_12
            );

    @Test
    void scopesTheStrictProviderSchemaToExactlyOneConfiguredEvaluator() {
        var scoped = registry.responseSchema(input());
        Map<String, Object> schema = scoped.responseFormat().schema();

        assertThat(scoped.responseFormat().strict()).isTrue();
        assertThat(scoped.responseFormat().name())
                .isEqualTo("push_configurable_evaluator_content_shape_v2");
        assertThat(scoped.schemaDigest()).matches("[0-9a-f]{64}");
        assertThat(schema).containsEntry(
                "$schema",
                "http://json-schema.org/draft-07/schema#"
        );
        assertClosedObjects(mapper.valueToTree(schema));

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>)
                schema.get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> results = (Map<String, Object>)
                properties.get("results");
        assertThat(results)
                .containsEntry("minItems", 1)
                .containsEntry("maxItems", 1)
                .containsEntry("additionalItems", false)
                .doesNotContainKey("prefixItems");
        assertThat(results.get("items"))
                .asInstanceOf(InstanceOfAssertFactories.LIST)
                .hasSize(1);

        @SuppressWarnings("unchecked")
        Map<String, Object> resultTuple = (Map<String, Object>)
                ((List<?>) results.get("items")).getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> compliantVariant = (Map<String, Object>)
                ((List<?>) resultTuple.get("oneOf")).getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> resultProperties = (Map<String, Object>)
                compliantVariant.get("properties");
        assertThat(resultProperties.keySet()).containsExactly(
                "outcome",
                "reasonCode",
                "evidence",
                "rationaleCode",
                "abstainReason"
        );
    }

    @Test
    void acceptsOnlyTheCompactDecisionAndExactResultCount() throws Exception {
        Schema validator = validator();
        JsonNode valid = mapper.readTree(validOutput());

        assertThat(validator.validate(valid)).isEmpty();
        assertThat(validator.validate(mapper.readTree(
                validOutput().replace(
                        "\"results\"",
                        "\"evaluatorVersion\": \"hidden\", \"results\""
                )
        ))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree(
                validOutputWithResults(resultJson() + ",\n" + resultJson())
        ))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree(
                validOutput().replace(
                        "\"abstainReason\": null",
                        "\"abstainReason\": null, \"hiddenScore\": 99"
                )
        ))).isNotEmpty();
    }

    @Test
    void scopesContinuousNumericEvaluatorToTheWholeUnitInterval() throws Exception {
        ConfigurableEvaluatorTaskInput input = numericInput();
        var scoped = registry.responseSchema(input);
        Map<String, Object> schema = scoped.responseFormat().schema();

        assertThat(scoped.responseFormat().name())
            .isEqualTo("push_configurable_evaluator_content_shape_score_v2");
        assertThat(scoped.schemaDigest()).matches("[0-9a-f]{64}");
        assertClosedObjects(mapper.valueToTree(schema));

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>)
            schema.get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> results = (Map<String, Object>)
            properties.get("results");
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>)
            ((List<?>) results.get("items")).getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> resultProperties = (Map<String, Object>)
            result.get("properties");

        assertThat(resultProperties.keySet()).containsExactly(
            "score", "reason", "evidence"
        );
        assertThat(resultProperties.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minimum", 0)
            .containsEntry("maximum", 1)
            .containsEntry("multipleOf", new BigDecimal("0.0001"))
            .doesNotContainKey("enum");
        assertThat(resultProperties.get("reason"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .doesNotContainKey("pattern")
            .containsEntry(
                "description",
                PushEvaluatorReasonLanguagePolicy.JSON_SCHEMA_DESCRIPTION
            );
        assertThat(mapper.writeValueAsString(schema))
            .doesNotContain("outcome")
            .doesNotContain("reasonCode")
            .doesNotContain("abstainReason")
            .doesNotContain("verdict")
            .doesNotContain("weight");

        Schema validator = validators.getSchema(mapper.valueToTree(schema));
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"Частичное соответствие",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.6375,"reason":"Между якорями",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.6375,"reason":"The score is partial.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":1.01,"reason":"Вне диапазона",\
            "evidence":[]}]}
            """))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.12345,"reason":"Слишком точное значение",\
            "evidence":[]}]}
            """))).isNotEmpty();
    }

    @Test
    void scopesBinaryNumericEvaluatorToZeroOrOne() throws Exception {
        var input = numericInput(ScoreScaleMode.BINARY);
        var schema = registry.responseSchema(input).responseFormat().schema();
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> results = (Map<String, Object>) properties.get("results");
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>)
            ((List<?>) results.get("items")).getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> resultProperties = (Map<String, Object>)
            result.get("properties");

        assertThat(resultProperties.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("enum", List.of(BigDecimal.ZERO, BigDecimal.ONE))
            .doesNotContainKeys("minimum", "maximum");

        Schema validator = validators.getSchema(mapper.valueToTree(schema));
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":1,"reason":"Соответствует",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"Недопустимая середина",\
            "evidence":[]}]}
            """))).isNotEmpty();
    }

    @Test
    void scopesRequiredEvidenceToNonPerfectNumericScores()
        throws Exception {
        var schema = registry.responseSchema(
            numericInput(ScoreScaleMode.CONTINUOUS, true)
        ).responseFormat().schema();
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>)
            schema.get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> results = (Map<String, Object>)
            properties.get("results");
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>)
            ((List<?>) results.get("items")).getFirst();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> variants = (List<Map<String, Object>>)
            (List<?>) result.get("oneOf");
        @SuppressWarnings("unchecked")
        Map<String, Object> perfect = (Map<String, Object>)
            variants.getFirst().get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> nonPerfect = (Map<String, Object>)
            variants.getLast().get("properties");

        assertThat(perfect.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("const", BigDecimal.ONE);
        assertThat(perfect.get("evidence"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minItems", 0)
            .containsEntry("maxItems", 4);
        assertThat(nonPerfect.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minimum", 0)
            .containsEntry("maximum", new BigDecimal("0.9999"));
        assertThat(nonPerfect.get("evidence"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minItems", 1)
            .containsEntry("maxItems", 4);

        Schema validator = validators.getSchema(mapper.valueToTree(schema));
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":1,"reason":"Нарушений нет",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"Есть отклонение",\
            "evidence":[]}]}
            """))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"Есть отклонение",\
            "evidence":[{"field":"title","quote":"Short",\
            "occurrence":1}]}]}
            """))).isEmpty();
    }

    @Test
    void scopesRequiredEvidenceToBinaryZero() throws Exception {
        var schema = registry.responseSchema(
            numericInput(ScoreScaleMode.BINARY, true)
        ).responseFormat().schema();
        Schema validator = validators.getSchema(mapper.valueToTree(schema));

        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":1,"reason":"Соответствует",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0,"reason":"Есть нарушение",\
            "evidence":[]}]}
            """))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0,"reason":"Есть нарушение",\
            "evidence":[{"field":"title","quote":"Short",\
            "occurrence":1}]}]}
            """))).isEmpty();
    }

    private Schema validator() {
        return validators.getSchema(mapper.valueToTree(
                registry.responseSchema(input()).responseFormat().schema()
        ));
    }

    private static ConfigurableEvaluatorTaskInput input() {
        SemanticContentItem content = new SemanticContentItem(
                "row-1",
                HASH,
                "ru-RU",
                "PROMO",
                "platform-v1",
                "Short title",
                "Description",
                List.of()
        );
        return new ConfigurableEvaluatorTaskInput(
                FAMILY,
                "evaluator-version-7",
                List.of(new ConfigurableEvaluatorItem(
                        content.itemRef(),
                        content.contentHash(),
                        EvaluatorRuleCode.of("QUALITY_TITLE_LENGTH", FAMILY),
                        content,
                        List.of(new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                5,
                                "Short"
                        ))
                )),
                "b".repeat(64)
        );
    }

    private static ConfigurableEvaluatorTaskInput numericInput() {
        return numericInput(ScoreScaleMode.CONTINUOUS);
    }

    private static ConfigurableEvaluatorTaskInput numericInput(
        ScoreScaleMode mode
    ) {
        return numericInput(mode, false);
    }

    private static ConfigurableEvaluatorTaskInput numericInput(
        ScoreScaleMode mode,
        boolean evidenceRequired
    ) {
        ConfigurableEvaluatorTaskInput categorical = input();
        return new ConfigurableEvaluatorTaskInput(
            categorical.evaluatorGroup(),
            categorical.evaluatorVersion(),
            categorical.items(),
            categorical.promptSelectionDigest(),
            numericRuntime(mode, evidenceRequired)
        );
    }

    private static RuntimeConfiguration numericRuntime(
        ScoreScaleMode mode,
        boolean evidenceRequired
    ) {
        ScoreScale scale = new ScoreScale(
            ScoreScale.CURRENT_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            mode,
            mode == ScoreScaleMode.BINARY
                ? List.of(BigDecimal.ZERO, BigDecimal.ONE)
                : List.of(),
            mode == ScoreScaleMode.BINARY
                ? List.of(
                    new ScoreAnchor(BigDecimal.ZERO, "Не соответствует", "Критерий не выполнен"),
                    new ScoreAnchor(BigDecimal.ONE, "Соответствует", "Критерий выполнен полностью")
                )
                : List.of(
                    new ScoreAnchor(BigDecimal.ZERO, "Не соответствует", "Критерий не выполнен"),
                    new ScoreAnchor(new BigDecimal("0.5"), "Частично", "Критерий выполнен частично"),
                    new ScoreAnchor(BigDecimal.ONE, "Соответствует", "Критерий выполнен полностью")
                )
        );
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                evidenceRequired,
                scale
            ),
            FailureAction.MARK_FAILED
        );
    }

    private static String validOutput() {
        return validOutputWithResults(resultJson());
    }

    private static String validOutputWithResults(String results) {
        return """
                {
                  "results": [
                %s
                  ]
                }
                """.formatted(results);
    }

    private static String resultJson() {
        return """
                    {
                      "outcome": "COMPLIANT",
                      "reasonCode": "RULE_COMPLIANT",
                      "evidence": null,
                      "rationaleCode": null,
                      "abstainReason": null
                    }""";
    }

    private static void assertClosedObjects(JsonNode node) {
        if (node.isObject()) {
            if (node.path("type").asText().equals("object")) {
                assertThat(node.path("additionalProperties").asBoolean())
                        .isFalse();
            }
            Iterator<JsonNode> values = node.elements();
            while (values.hasNext()) {
                assertClosedObjects(values.next());
            }
        } else if (node.isArray()) {
            node.forEach(PushSemanticOutputSchemaRegistryTest
                    ::assertClosedObjects);
        }
    }
}
