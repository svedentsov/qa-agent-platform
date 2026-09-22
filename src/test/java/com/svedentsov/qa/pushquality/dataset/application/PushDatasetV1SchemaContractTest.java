package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.reference;
import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetV1SchemaContractTest {

    private static final Path CONTRACT = Path.of(
        "src/main/resources/openapi/push-quality-v1.json"
    );

    @Test
    void publishesApprovedInputAndOracleSchemaReferences() {
        VersionedSubjectSchema schema = new PushMessageEvaluatorDatasetSubjectAdapter()
            .subjectSchema();

        assertThat(schema.inputSchema()).isEqualTo(reference("push-dataset-input-v1", 1));
        assertThat(schema.oracleSchema()).isEqualTo(reference("push-dataset-oracle-v1", 1));
    }

    @Test
    void documentsClosedOracleScoreFindingAndRedactionSemantics() {
        var result = new OpenAPIV3Parser().readLocation(CONTRACT.toString(), null, null);

        assertThat(result.getMessages()).isEmpty();
        var schemas = result.getOpenAPI().getComponents().getSchemas();
        Schema<?> input = schemas.get("PushDatasetInput");
        Schema<?> expectedResult = schemas.get("PushDatasetExpectedResult");
        Schema<?> expectation = schemas.get("PushDatasetEvaluatorExpectation");

        assertThat(input.getAdditionalProperties()).isEqualTo(false);
        assertThat(input.getProperties()).containsOnlyKeys(
            "title", "body", "insightTitle", "insightDescription"
        );
        assertThat(expectedResult.getAdditionalProperties()).isEqualTo(false);
        assertThat(expectedResult.getProperties()).containsOnlyKeys(
            "overallVerdict", "evaluatorExpectations"
        );
        assertThat(property(expectation, "expectedFindingCodes").getUniqueItems()).isTrue();
        assertThat(property(expectation, "expectedFindingCodes").getMaxItems()).isEqualTo(120);
        assertThat(property(expectation, "expectedFindingCodes").getItems().getPattern())
            .isEqualTo("^[A-Z][A-Z0-9_]{0,119}$");
        assertThat(schemas.get("PushDatasetItem").getProperties())
            .containsKeys("expectedResult", "expectedResultVisible");
    }

    private static Schema<?> property(Schema<?> schema, String name) {
        return (Schema<?>) schema.getProperties().get(name);
    }
}
