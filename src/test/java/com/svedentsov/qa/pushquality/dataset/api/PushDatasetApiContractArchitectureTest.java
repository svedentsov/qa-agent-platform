package com.svedentsov.qa.pushquality.dataset.api;

import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushDatasetApiContractArchitectureTest {

    private static final Path CONTRACT = Path.of(
        "src/main/resources/openapi/push-quality-datasets-v1.json"
    );
    private static final Path RUN_CONTRACT = Path.of(
        "src/main/resources/openapi/push-quality-dataset-runs-v1.json"
    );

    @Test
    void documentsCrudQualityRevisionConcurrencyAndMvpExclusions() throws Exception {
        var result = new OpenAPIV3Parser().readLocation(CONTRACT.toString(), null, null);
        assertThat(result.getMessages()).isEmpty();
        assertThat(result.getOpenAPI()).isNotNull();
        assertThat(result.getOpenAPI().getPaths()).containsKeys(
            "/api/v1/projects/{projectId}/push-quality/datasets",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/quality-runs"
        );
        String source = Files.readString(CONTRACT);
        assertThat(source)
            .contains("If-Match")
            .contains("PREDICTIONS_FROZEN")
            .contains("HELD_OUT")
            .doesNotContain("/import", "/export");
    }

    @Test
    void documentsImmutableTrustedRunsRetriesAndSuites() throws Exception {
        var result = new OpenAPIV3Parser().readLocation(
            RUN_CONTRACT.toString(), null, null
        );
        assertThat(result.getMessages()).isEmpty();
        assertThat(result.getOpenAPI()).isNotNull();
        assertThat(result.getOpenAPI().getPaths()).containsKeys(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions/{revisionId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions/{revisionId}/contamination-attestations",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/test-runs",
            "/api/v1/projects/{projectId}/push-quality/dataset-test-runs/{runId}",
            "/api/v1/projects/{projectId}/push-quality/dataset-test-runs/{runId}/items",
            "/api/v1/projects/{projectId}/push-quality/dataset-test-runs/{runId}/retry",
            "/api/v1/projects/{projectId}/push-quality/dataset-test-suites",
            "/api/v1/projects/{projectId}/push-quality/dataset-test-suites/{suiteId}"
        );
        String source = Files.readString(RUN_CONTRACT);
        assertThat(source)
            .contains("Idempotency-Key")
            .contains("HELD_OUT")
            .contains("contaminationStatus")
            .contains("CONTAMINATED")
            .contains("detailsRedacted")
            .doesNotContain("/import", "/export");
    }
}
