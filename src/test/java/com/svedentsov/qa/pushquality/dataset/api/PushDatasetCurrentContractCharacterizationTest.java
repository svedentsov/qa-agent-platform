package com.svedentsov.qa.pushquality.dataset.api;

import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetCurrentContractCharacterizationTest {

    private static final Path CONTRACT = Path.of(
        "src/main/resources/openapi/push-quality-v1.json"
    );

    @Test
    void fixesCanonicalInputPurposeLifecycleAndExpectedResultVocabulary() {
        var result = new OpenAPIV3Parser().readLocation(CONTRACT.toString(), null, null);

        assertThat(result.getMessages()).isEmpty();
        var schemas = result.getOpenAPI().getComponents().getSchemas();
        assertThat(schemas.get("PushDatasetInput").getProperties()).containsOnlyKeys(
            "title", "body", "insightTitle", "insightDescription"
        );
        assertThat(enumValues(schemas.get("PushDatasetPurpose"))).containsExactly(
            "REGRESSION", "CALIBRATION", "HELD_OUT"
        );
        assertThat(enumValues(schemas.get("PushDatasetLifecycle"))).containsExactly(
            "ACTIVE", "ARCHIVED", "DELETED"
        );
        assertThat(enumValues(schemas.get("PushDatasetLabelStatus"))).containsExactly(
            "UNLABELED", "LABELED", "REVIEWED", "ADJUDICATED"
        );
        assertThat(enumValues(schemas.get("PushDatasetDecision"))).containsExactly(
            "PASS", "WARN", "REVIEW", "BLOCK"
        );
        assertThat(schemas.get("PushDatasetExpectedResult").getProperties())
            .containsOnlyKeys("overallVerdict", "evaluatorExpectations");
    }

    @Test
    void exposesStrongPreconditionsOnEveryDatasetMutation() {
        var result = new OpenAPIV3Parser().readLocation(CONTRACT.toString(), null, null);
        var paths = result.getOpenAPI().getPaths();

        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}"
        ).getPatch().getParameters())
            .anySatisfy(parameter -> assertThat(parameter.getName()).isEqualTo("If-Match"));
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}"
        ).getPatch().getParameters())
            .anySatisfy(parameter -> assertThat(parameter.getName()).isEqualTo("If-Match"));
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports"
        ).getPost().getParameters())
            .anySatisfy(parameter -> assertThat(parameter.getName()).isEqualTo("If-Match"));
    }

    private static List<String> enumValues(Schema<?> schema) {
        return schema.getEnum().stream().map(String::valueOf).toList();
    }
}
