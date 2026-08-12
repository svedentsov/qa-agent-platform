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
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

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
                .isEqualTo("push_configurable_evaluator_content_shape_v1");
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
                "abstainReason",
                "itemRef",
                "contentHash",
                "ruleCode"
        );
    }

    @Test
    void acceptsOnlyTheExactVersionGroupRuleAndResultCount() throws Exception {
        Schema validator = validator();
        JsonNode valid = mapper.readTree(validOutput());

        assertThat(validator.validate(valid)).isEmpty();
        assertThat(validator.validate(mapper.readTree(
                validOutput().replace("evaluator-version-7", "evaluator-version-8")
        ))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree(
                validOutput().replace("CONTENT_SHAPE", "LEGAL")
        ))).isNotEmpty();
        assertThat(validator.validate(mapper.readTree(
                validOutput().replace("QUALITY_TITLE_LENGTH", "QUALITY_OTHER")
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

    private static String validOutput() {
        return validOutputWithResults(resultJson());
    }

    private static String validOutputWithResults(String results) {
        return """
                {
                  "schemaVersion": "configurable-evaluator-v1",
                  "evaluatorGroup": "CONTENT_SHAPE",
                  "evaluatorVersion": "evaluator-version-7",
                  "results": [
                %s
                  ]
                }
                """.formatted(results);
    }

    private static String resultJson() {
        return """
                    {
                      "itemRef": "row-1",
                      "contentHash": "%s",
                      "ruleCode": "QUALITY_TITLE_LENGTH",
                      "outcome": "COMPLIANT",
                      "reasonCode": "RULE_COMPLIANT",
                      "evidence": null,
                      "rationaleCode": null,
                      "abstainReason": null
                    }""".formatted(HASH);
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
