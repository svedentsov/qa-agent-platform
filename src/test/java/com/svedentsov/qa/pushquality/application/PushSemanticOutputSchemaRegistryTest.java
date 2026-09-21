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
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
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
import java.util.regex.Pattern;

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
            "reason", "evidence", "score"
        );
        assertThat(mapper.writeValueAsString(resultProperties))
            .startsWith("{\"reason\":")
            .containsSubsequence(
                "\"reason\":",
                "\"evidence\":",
                "\"score\":"
            );
        assertThat(result.get("required"))
            .asInstanceOf(InstanceOfAssertFactories.LIST)
            .containsExactly("reason", "evidence", "score");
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
        assertThat(PushEvaluatorReasonLanguagePolicy.JSON_SCHEMA_DESCRIPTION)
            .contains("Одно или два")
            .contains("первая буква должна быть прописной")
            .contains("коэффициентный префикс")
            .contains("должно заканчиваться точкой")
            .contains("вопросительным знаком либо многоточием");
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
            {"results":[{"score":0.5,"reason":"Непонятно.",\
            "evidence":[]}]}
            """))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"M=1; N=1; R=1; Итог.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.6375,"reason":"Оценка находится между якорями.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.6375,"reason":"Оценка и смысл понятны читателю.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.6375,"reason":"The score is partial.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.6375,
            "reason":"M=0.5; N=0.75; R=1; Итоговая оценка равна 0.75.",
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
    void scopesNumericEvidenceToDeclaredPushFields() {
        assertThat(evidenceFieldEnum(registry.responseSchema(
            numericInput()
        ).responseFormat().schema())).containsExactly(
            "title",
            "description"
        );
    }

    @Test
    void scopesRuleSpecificReasonPatternsWithoutChangingTheScoreShape() {
        Map<String, Object> formatReason = reasonSchema(
            registry.responseSchema(numericInputForRule(
                "TOV_FORMAT_FIT",
                EvaluatorRuleGroup.valueOf("FORMAT")
            )).responseFormat().schema()
        );
        Map<String, Object> coherenceReason = reasonSchema(
            registry.responseSchema(numericInputForRule(
                "TOV_PART_COHERENCE",
                EvaluatorRuleGroup.valueOf("FORMAT")
            )).responseFormat().schema()
        );
        Map<String, Object> noveltyReason = reasonSchema(
            registry.responseSchema(numericInputForRule(
                "TOV_MESSAGE_NOVELTY",
                EvaluatorRuleGroup.valueOf("ADVISORY")
            )).responseFormat().schema()
        );
        Map<String, Object> genericReason = reasonSchema(
            registry.responseSchema(numericInputForRule(
                "TOV_BRAND_PROMOTION_GROUNDING",
                EvaluatorRuleGroup.valueOf("ADVISORY")
            )).responseFormat().schema()
        );

        assertThat(formatReason).containsEntry(
            "pattern",
            PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN
        );
        assertThat(coherenceReason).containsEntry(
            "pattern",
            PushEvaluatorReasonLanguagePolicy.PART_COHERENCE_JSON_SCHEMA_PATTERN
        );
        assertThat(noveltyReason).containsEntry(
            "pattern",
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        );
        assertThat(genericReason)
            .doesNotContainKey("pattern")
            .containsEntry("minLength", 16)
            .containsEntry("maxLength", 1_000)
            .containsEntry(
                "description",
                PushEvaluatorReasonLanguagePolicy.JSON_SCHEMA_DESCRIPTION
            );
        assertThat(PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN)
            .doesNotContain("(?");
        assertThat(PushEvaluatorReasonLanguagePolicy.PART_COHERENCE_JSON_SCHEMA_PATTERN)
            .doesNotContain("(?");
        assertThat(PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN)
            .doesNotContain("(?");
        assertThat(PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN)
            .doesNotContain("\"")
            .doesNotContain("\\")
            .doesNotContain("\n", "\r", "\t");
        assertThat(PushEvaluatorReasonLanguagePolicy.PART_COHERENCE_JSON_SCHEMA_PATTERN)
            .doesNotContain("\"")
            .doesNotContain("\\")
            .doesNotContain("\n", "\r", "\t");
        assertThat(PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN)
            .doesNotContain("\"")
            .doesNotContain("\\")
            .doesNotContain("\n", "\r", "\t");

        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN
        ).matcher(
            "Оценка формата: связность — 0,5, условия — 0.75, понятность — 1, "
                + "пригодность — 1, итоговая оценка — 0.8125. Сообщение "
                + "соответствует заданному формату."
        ).matches()).isTrue();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN
        ).matcher(
            "Оценка формата: связность — 1, условия — 1, понятность — 1, "
                + "итоговая оценка — 0,75."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN
        ).matcher(
            "Оценка формата: связность — 1.1, условия — 1, понятность — 1, "
                + "пригодность — 1, итоговая оценка — 1. Сообщение "
                + "соответствует заданному формату."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN
        ).matcher(
            "Оценка формата: связность — 1, условия — 1, понятность — 1, "
                + "пригодность — 1, итоговая оценка — 0.12345. Сообщение "
                + "соответствует заданному формату."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.PART_COHERENCE_JSON_SCHEMA_PATTERN
        ).matcher(
            "M=0,5; N=0.75; R=1; (M+N+R)/3 = 0.75. Заголовок связан "
                + "описанием."
        ).matches()).isTrue();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.PART_COHERENCE_JSON_SCHEMA_PATTERN
        ).matcher(
            "M=1; N=1; R=1; Заголовок связан описанием."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.PART_COHERENCE_JSON_SCHEMA_PATTERN
        ).matcher(
            "M=1.25; N=1; R=1; (M+N+R)/3 = 1.08. Заголовок связан "
                + "описанием."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение отличается от корпуса исторических публикаций."
        ).matches()).isTrue();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение и отличается от корпуса."
        ).matches()).isTrue();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение «важно» для корпуса."
        ).matches()).isTrue();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение \"важно\" для корпуса."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение \\важно для корпуса."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Reason: сообщение отличается от корпуса."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение отличается."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "сообщение отличается от корпуса."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "С" + "а".repeat(24) + " слово слово."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение отличается от" + " слова".repeat(19) + "."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение отличается от" + " слова".repeat(18) + "."
        ).matches()).isTrue();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
        ).matcher(
            "Сообщение" + " ".repeat(5) + "отличается от корпуса."
        ).matches()).isFalse();
        assertThat(Pattern.compile(
            PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN
        ).matcher(
            "Оценка формата    : связность — 1, условия — 1, понятность — 1, "
                + "пригодность — 1, итоговая оценка — 1. Сообщение "
                + "соответствует формату."
        ).matches()).isFalse();
    }

    @Test
    void scopesNoveltyEvidenceContractByScoreWithoutChangingGenericShapes()
        throws Exception {
        Map<String, Object> noveltySchema = registry.responseSchema(
            numericInputForRule(
                "TOV_MESSAGE_NOVELTY",
                EvaluatorRuleGroup.valueOf("ADVISORY"),
                true
            )
        ).responseFormat().schema();
        Map<String, Object> noveltyResult = resultSchema(noveltySchema);
        Map<String, Object> noveltyReason = reasonSchema(
            registry.responseSchema(numericInputForRule(
                "TOV_MESSAGE_NOVELTY",
                EvaluatorRuleGroup.valueOf("ADVISORY"),
                false
            )).responseFormat().schema()
        );

        assertThat(noveltyResult).containsKey("oneOf");
        List<?> branches = (List<?>) noveltyResult.get("oneOf");
        assertThat(branches).hasSize(2);
        for (Object branchValue : branches) {
            @SuppressWarnings("unchecked")
            Map<String, Object> branch = (Map<String, Object>) branchValue;
            @SuppressWarnings("unchecked")
            Map<String, Object> properties = (Map<String, Object>)
                branch.get("properties");
            assertThat(properties.keySet()).containsExactly(
                "reason", "score", "evidence"
            );
            assertThat(branch.get("required"))
                .asInstanceOf(InstanceOfAssertFactories.LIST)
                .containsExactly("reason", "score", "evidence");
            assertThat(properties.get("reason"))
                .isEqualTo(noveltyReason);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> perfect = (Map<String, Object>) branches.getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> perfectProperties = (Map<String, Object>)
            perfect.get("properties");
        assertThat(perfectProperties.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("const", 1);
        assertThat(perfectProperties.get("evidence"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minItems", 0)
            .containsEntry("maxItems", 4);

        @SuppressWarnings("unchecked")
        Map<String, Object> nonPerfect = (Map<String, Object>) branches.get(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> nonPerfectProperties = (Map<String, Object>)
            nonPerfect.get("properties");
        assertThat(nonPerfectProperties.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("type", "number")
            .containsEntry("minimum", 0)
            .containsEntry("exclusiveMaximum", 1)
            .containsEntry("multipleOf", new BigDecimal("0.0001"));
        assertThat(nonPerfectProperties.get("evidence"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minItems", 1)
            .containsEntry("maxItems", 4);

        Schema validator = validators.getSchema(mapper.valueToTree(
            noveltySchema
        ));
        for (String score : List.of("0", "0.0001", "0.37", "0.75", "0.9999")) {
            assertThat(validator.validate(noveltyOutput(score, "[]")))
                .as("low score %s without evidence", score)
                .isNotEmpty();
            assertThat(validator.validate(noveltyOutput(
                score,
                "[{\"field\":\"title\",\"quote\":\"Short title\","
                    + "\"occurrence\":1}]"
            ))).as("low score %s with evidence", score).isEmpty();
        }
        assertThat(validator.validate(noveltyOutput("1", "[]"))).isEmpty();
        assertThat(validator.validate(noveltyOutput(
            "1",
            "[{\"field\":\"title\",\"quote\":\"Short title\","
                + "\"occurrence\":1}]"
        ))).isEmpty();

        Map<String, Object> noveltyWithoutRequiredEvidence = resultSchema(
            registry.responseSchema(numericInputForRule(
                "TOV_MESSAGE_NOVELTY",
                EvaluatorRuleGroup.valueOf("ADVISORY"),
                false
            )).responseFormat().schema()
        );
        assertThat(noveltyWithoutRequiredEvidence).doesNotContainKey("oneOf");

        Map<String, Object> genericWithRequiredEvidence = resultSchema(
            registry.responseSchema(numericInput(ScoreScaleMode.CONTINUOUS, true))
                .responseFormat().schema()
        );
        assertThat(genericWithRequiredEvidence).doesNotContainKey("oneOf");
        @SuppressWarnings("unchecked")
        Map<String, Object> genericProperties =
            (Map<String, Object>) genericWithRequiredEvidence.get("properties");
        assertThat(genericProperties.keySet()).containsExactly(
            "reason", "evidence", "score"
        );

        Map<String, Object> binaryNovelty = resultSchema(
            registry.responseSchema(numericInputForRule(
                "TOV_MESSAGE_NOVELTY",
                EvaluatorRuleGroup.valueOf("ADVISORY"),
                ScoreScaleMode.BINARY,
                true
            )).responseFormat().schema()
        );
        assertThat(binaryNovelty).doesNotContainKey("oneOf");
        @SuppressWarnings("unchecked")
        Map<String, Object> binaryProperties =
            (Map<String, Object>) binaryNovelty.get("properties");
        assertThat(binaryProperties.keySet()).containsExactly(
            "reason", "evidence", "score"
        );
        assertThat(binaryProperties.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("enum", List.of(BigDecimal.ZERO, BigDecimal.ONE));
    }

    @Test
    void scopesNumericEvidenceToDeclaredInsightFields() throws Exception {
        ConfigurableEvaluatorTaskInput input = numericInputWithSources(
            List.of(
                new InputVariable(
                    "insight_title",
                    InputSource.INSIGHT_TITLE,
                    true
                ),
                new InputVariable(
                    "insight_description",
                    InputSource.INSIGHT_DESCRIPTION,
                    true
                )
            )
        );
        Map<String, Object> schema = registry.responseSchema(input)
            .responseFormat().schema();

        assertThat(evidenceFieldEnum(schema)).containsExactly(
            "insight_title",
            "insight_description"
        );
        Schema validator = validators.getSchema(mapper.valueToTree(schema));
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"reason":"В описании инсайта есть ошибка.",
            "evidence":[{"field":"insight_description",
            "quote":"Описание инсайта","occurrence":1}],"score":0.5}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"reason":"Использовано недоступное поле пуша.",
            "evidence":[{"field":"description","quote":"Description",
            "occurrence":1}],"score":0.5}]}
            """))).isNotEmpty();
    }

    @Test
    void scopesMixedEvaluatorEvidenceToAllDeclaredMessageAndInsightFields() {
        ConfigurableEvaluatorTaskInput input = numericInputWithSources(
            List.of(
                new InputVariable("title", InputSource.TITLE, true),
                new InputVariable(
                    "description",
                    InputSource.DESCRIPTION,
                    true
                ),
                new InputVariable(
                    "insight_title",
                    InputSource.INSIGHT_TITLE,
                    true
                ),
                new InputVariable(
                    "insight_description",
                    InputSource.INSIGHT_DESCRIPTION,
                    true
                )
            )
        );

        assertThat(evidenceFieldEnum(registry.responseSchema(input)
            .responseFormat().schema())).containsExactly(
                "title",
                "description",
                "insight_title",
                "insight_description"
            );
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
            {"results":[{"score":1,"reason":"Критерий полностью соблюдён.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"Недопустимая середина",\
            "evidence":[]}]}
            """))).isNotEmpty();
    }

    @Test
    void keepsRequiredEvidenceOutOfTheProviderBranchDecision()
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
        Map<String, Object> resultProperties = (Map<String, Object>)
            result.get("properties");

        assertThat(result).doesNotContainKey("oneOf");
        assertThat(resultProperties.keySet()).containsExactly(
            "reason", "evidence", "score"
        );
        assertThat(resultProperties.get("score"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minimum", 0)
            .containsEntry("maximum", 1);
        assertThat(resultProperties.get("evidence"))
            .asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("minItems", 0)
            .containsEntry("maxItems", 4);

        Schema validator = validators.getSchema(mapper.valueToTree(schema));
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":1,"reason":"Нарушений критерия не обнаружено.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":1,"reason":"Нарушений критерия не обнаружено.",\
            "evidence":[{"field":"description","quote":"твердые",\
            "occurrence":1}]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"Обнаружено частичное отклонение.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0.5,"reason":"Обнаружено частичное отклонение.",\
            "evidence":[{"field":"title","quote":"Short",\
            "occurrence":1}]}]}
            """))).isEmpty();
    }

    @Test
    void keepsBinaryEvidenceInvariantForTheDecoder() throws Exception {
        var schema = registry.responseSchema(
            numericInput(ScoreScaleMode.BINARY, true)
        ).responseFormat().schema();
        Schema validator = validators.getSchema(mapper.valueToTree(schema));

        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":1,"reason":"Критерий полностью соблюдён.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0,"reason":"Обнаружено явное нарушение.",\
            "evidence":[]}]}
            """))).isEmpty();
        assertThat(validator.validate(mapper.readTree("""
            {"results":[{"score":0,"reason":"Обнаружено явное нарушение.",\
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

    private static ConfigurableEvaluatorTaskInput numericInputForRule(
        String ruleCode,
        EvaluatorRuleGroup family
    ) {
        return numericInputForRule(ruleCode, family, false);
    }

    private static ConfigurableEvaluatorTaskInput numericInputForRule(
        String ruleCode,
        EvaluatorRuleGroup family,
        boolean evidenceRequired
    ) {
        return numericInputForRule(
            ruleCode,
            family,
            ScoreScaleMode.CONTINUOUS,
            evidenceRequired
        );
    }

    private static ConfigurableEvaluatorTaskInput numericInputForRule(
        String ruleCode,
        EvaluatorRuleGroup family,
        ScoreScaleMode mode,
        boolean evidenceRequired
    ) {
        ConfigurableEvaluatorTaskInput categorical = input();
        ConfigurableEvaluatorItem original = categorical.items().getFirst();
        return new ConfigurableEvaluatorTaskInput(
            family,
            categorical.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorItem(
                original.itemRef(),
                original.contentHash(),
                EvaluatorRuleCode.of(ruleCode, family),
                original.content(),
                original.evidenceWindows()
            )),
            categorical.promptSelectionDigest(),
            numericRuntime(mode, evidenceRequired)
        );
    }

    private static RuntimeConfiguration numericRuntime(
        ScoreScaleMode mode,
        boolean evidenceRequired
    ) {
        return numericRuntime(
            mode,
            evidenceRequired,
            RuntimeConfiguration.DEFAULT_LLM.inputs()
        );
    }

    private static RuntimeConfiguration numericRuntime(
        ScoreScaleMode mode,
        boolean evidenceRequired,
        List<InputVariable> inputs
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
            inputs,
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                evidenceRequired,
                scale
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
    }

    private static ConfigurableEvaluatorTaskInput numericInputWithSources(
        List<InputVariable> inputs
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            HASH,
            "Short title",
            "Description",
            List.of(),
            List.of(),
            null,
            "Заголовок инсайта",
            "Описание инсайта"
        );
        ConfigurableEvaluatorTaskInput categorical = input();
        ConfigurableEvaluatorItem original = categorical.items().getFirst();
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
            original.itemRef(),
            content.contentHash(),
            original.ruleCode(),
            content,
            original.evidenceWindows()
        );
        return new ConfigurableEvaluatorTaskInput(
            categorical.evaluatorGroup(),
            categorical.evaluatorVersion(),
            List.of(item),
            categorical.promptSelectionDigest(),
            numericRuntime(ScoreScaleMode.CONTINUOUS, true, inputs)
        );
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> reasonSchema(
        Map<String, Object> schema
    ) {
        Map<String, Object> result = resultSchema(schema);
        Map<String, Object> resultProperties = (Map<String, Object>)
            result.get("properties");
        return (Map<String, Object>) resultProperties.get("reason");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resultSchema(
        Map<String, Object> schema
    ) {
        Map<String, Object> properties = (Map<String, Object>)
            schema.get("properties");
        Map<String, Object> results = (Map<String, Object>)
            properties.get("results");
        return (Map<String, Object>)
            ((List<?>) results.get("items")).getFirst();
    }

    private JsonNode noveltyOutput(String score, String evidence)
        throws Exception {
        return mapper.readTree("""
            {"results":[{"reason":"Сообщение отличается от корпуса.",
            "score":%s,"evidence":%s}]}
            """.formatted(score, evidence));
    }

    @SuppressWarnings("unchecked")
    private static List<String> evidenceFieldEnum(
        Map<String, Object> schema
    ) {
        Map<String, Object> rootProperties = (Map<String, Object>)
            schema.get("properties");
        Map<String, Object> results = (Map<String, Object>)
            rootProperties.get("results");
        Map<String, Object> result = (Map<String, Object>)
            ((List<?>) results.get("items")).getFirst();
        Map<String, Object> resultProperties = (Map<String, Object>)
            result.get("properties");
        Map<String, Object> evidence = (Map<String, Object>)
            resultProperties.get("evidence");
        Map<String, Object> evidenceItem = (Map<String, Object>)
            evidence.get("items");
        Map<String, Object> evidenceProperties = (Map<String, Object>)
            evidenceItem.get("properties");
        Map<String, Object> field = (Map<String, Object>)
            evidenceProperties.get("field");
        return (List<String>) field.get("enum");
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
