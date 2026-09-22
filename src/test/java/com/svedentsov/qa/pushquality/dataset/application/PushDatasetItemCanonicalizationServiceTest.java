package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.CanonicalItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.ValidationRequest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.ValidationResult;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.SchemaReference;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetItemCanonicalizationServiceTest {

    private static final String KNOWN_EVALUATOR = "EVAL_ALPHA";
    private final ObjectMapper mapper = new ObjectMapper();
    private final VersionedSubjectSchema schema =
        new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
    private final PushDatasetItemCanonicalizationService validator =
        new PushDatasetItemCanonicalizationService(
            new VersionedDatasetSubjectAdapterRegistry(List.of(
                new PushMessageEvaluatorDatasetSubjectAdapter()
            )),
            evaluatorLookup(Set.of(KNOWN_EVALUATOR)),
            mapper
        );

    @Test
    void canonicalizesEquivalentInputAndOracleWithStableHashes()
            throws Exception {
        ValidationResult first = validate(
            DatasetPurpose.HELD_OUT,
            KNOWN_EVALUATOR,
            """
                {
                  "body": "body",
                  "title": "Café"
                }
                """,
            """
                {
                  "evaluatorExpectations": [
                    {
                      "expectedFindingCodes": ["FINDING_B", "FINDING_A"],
                      "expectedScore": {"max": 1.0, "min": 0.0},
                      "expectedDecision": "PASS",
                      "evaluatorCode": "EVAL_ALPHA"
                    }
                  ],
                  "overallVerdict": "PASS"
                }
                """
        );
        ValidationResult equivalent = validate(
            DatasetPurpose.HELD_OUT,
            KNOWN_EVALUATOR,
            """
                {
                  "title": "Café",
                  "body": "body"
                }
                """,
            """
                {
                  "overallVerdict": "PASS",
                  "evaluatorExpectations": [
                    {
                      "evaluatorCode": "EVAL_ALPHA",
                      "expectedDecision": "PASS",
                      "expectedScore": {"min": 0, "max": 1},
                      "expectedFindingCodes": ["FINDING_A", "FINDING_B"]
                    }
                  ]
                }
                """
        );

        assertThat(first.valid()).isTrue();
        assertThat(equivalent.valid()).isTrue();
        CanonicalItem firstItem = first.canonicalItem();
        CanonicalItem equivalentItem = equivalent.canonicalItem();
        assertThat(firstItem.inputSha256())
            .isEqualTo(equivalentItem.inputSha256());
        assertThat(firstItem.oracleSha256())
            .isEqualTo(equivalentItem.oracleSha256());
        assertThat(firstItem.input().path("title").asText()).isEqualTo("Café");
        assertThat(findingCodes(firstItem))
            .containsExactly("FINDING_A", "FINDING_B");
    }

    @Test
    void heldOutOracleMustContainExactlyItsBoundTargetEvaluator()
            throws Exception {
        ValidationResult missing = validate(
            DatasetPurpose.HELD_OUT,
            KNOWN_EVALUATOR,
            input(),
            """
                {
                  "overallVerdict": "PASS",
                  "evaluatorExpectations": []
                }
                """
        );
        ValidationResult mismatched = validate(
            DatasetPurpose.HELD_OUT,
            KNOWN_EVALUATOR,
            input(),
            """
                {
                  "overallVerdict": "PASS",
                  "evaluatorExpectations": [
                    {
                      "evaluatorCode": "EVAL_BETA",
                      "expectedDecision": "PASS",
                      "expectedFindingCodes": []
                    }
                  ]
                }
                """
        );

        assertThat(missing.valid()).isFalse();
        assertThat(missing.violations().get(0).code())
            .isEqualTo("PUSH_DATASET_HELD_OUT_ORACLE_TARGET_REQUIRED");
        assertThat(mismatched.valid()).isFalse();
        assertThat(mismatched.violations().get(0).code())
            .isEqualTo("PUSH_DATASET_HELD_OUT_ORACLE_TARGET_MISMATCH");
    }

    @Test
    void rejectsUnknownEvaluatorAndAnyUnregisteredSchemaBundle()
            throws Exception {
        ValidationResult unknownEvaluator = validate(
            DatasetPurpose.REGRESSION,
            null,
            input(),
            """
                {
                  "overallVerdict": "PASS",
                  "evaluatorExpectations": [
                    {
                      "evaluatorCode": "EVAL_UNKNOWN",
                      "expectedDecision": "PASS",
                      "expectedFindingCodes": []
                    }
                  ]
                }
                """
        );
        ValidationResult wrongSchema = validator.validateAndCanonicalize(
            request(
                DatasetPurpose.REGRESSION,
                null,
                mapper.readTree(input()),
                mapper.readTree("""
                    {
                      "overallVerdict": "PASS",
                      "evaluatorExpectations": []
                    }
                    """),
                new SchemaReference("other-input-schema", 1, "a".repeat(64))
            )
        ).block(Duration.ofSeconds(5));

        assertThat(unknownEvaluator.valid()).isFalse();
        assertThat(unknownEvaluator.violations().get(0).code())
            .isEqualTo("PUSH_DATASET_EVALUATOR_CODE_UNKNOWN");
        assertThat(wrongSchema.valid()).isFalse();
        assertThat(wrongSchema.violations().get(0).code())
            .isEqualTo("PUSH_DATASET_SCHEMA_REFERENCE_MISMATCH");
    }

    @Test
    void rejectsOracleFindingListsAboveThePublishedBound() throws Exception {
        var oracle = mapper.createObjectNode().put("overallVerdict", "PASS");
        var expectation = oracle.putArray("evaluatorExpectations").addObject();
        expectation.put("evaluatorCode", KNOWN_EVALUATOR);
        expectation.put("expectedDecision", "PASS");
        var findings = expectation.putArray("expectedFindingCodes");
        for (int index = 0; index < 121; index++) {
            findings.add("FINDING_" + index);
        }

        ValidationResult result = validate(
            DatasetPurpose.REGRESSION,
            null,
            input(),
            mapper.writeValueAsString(oracle)
        );

        assertThat(result.valid()).isFalse();
        assertThat(result.violations()).singleElement().satisfies(violation ->
            assertThat(violation.code())
                .isEqualTo("PUSH_DATASET_ORACLE_FINDING_CODES_INVALID")
        );
    }

    private ValidationResult validate(
            DatasetPurpose purpose,
            String targetEvaluatorCode,
            String input,
            String oracle
    ) throws Exception {
        return validator.validateAndCanonicalize(request(
            purpose,
            targetEvaluatorCode,
            mapper.readTree(input),
            mapper.readTree(oracle),
            schema.inputSchema()
        )).block(Duration.ofSeconds(5));
    }

    private ValidationRequest request(
            DatasetPurpose purpose,
            String targetEvaluatorCode,
            JsonNode input,
            JsonNode oracle,
            SchemaReference inputSchema
    ) {
        return new ValidationRequest(
            purpose,
            targetEvaluatorCode,
            schema.subjectType(),
            schema.adapterVersion(),
            inputSchema,
            schema.expectedOutputSchema(),
            schema.oracleSchema(),
            schema.metricSet(),
            input,
            oracle
        );
    }

    private static PushDatasetEvaluatorCodeReadPort evaluatorLookup(
            Set<String> known
    ) {
        return code -> Mono.just(known.contains(code));
    }

    private static List<String> findingCodes(CanonicalItem item) {
        List<String> result = new ArrayList<>();
        item.oracle().path("evaluatorExpectations")
            .path(0)
            .path("expectedFindingCodes")
            .forEach(code -> result.add(code.asText()));
        return List.copyOf(result);
    }

    private static String input() {
        return """
            {
              "title": "title",
              "body": "body"
            }
            """;
    }
}
