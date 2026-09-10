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
        "src/main/resources/openapi/push-quality-v1.json"
    );
    private static final Path RUN_CONTRACT = Path.of(
        "src/main/resources/openapi/push-quality-dataset-runs-v1.json"
    );

    @Test
    void documentsCanonicalProjectScopedDatasetSurfaceAndExplicitBoundaries()
        throws Exception {
        var result = new OpenAPIV3Parser().readLocation(CONTRACT.toString(), null, null);

        assertThat(result.getMessages()).isEmpty();
        assertThat(result.getOpenAPI()).isNotNull();
        var paths = result.getOpenAPI().getPaths();
        assertThat(paths).containsKeys(
            "/api/v1/projects/{projectId}/push-quality/datasets",
            "/api/v1/projects/{projectId}/push-quality/dataset-capabilities",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/ready-preflight",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/publish",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/report",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/commit",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports/{exportJobId}/download",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items/{itemId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/item-facets"
        ).doesNotContainKeys(
            "/api/v1/projects/{projectId}/push-quality/datasets:idempotent",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items:idempotent"
        );
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets"
        ).getPost()).isNotNull();
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items"
        ).getPost()).isNotNull();
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports"
        ).getPost()).isNotNull();
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}"
                + "/imports/{importJobId}/commit"
        ).getPost()).isNotNull();
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports"
        ).getPost()).isNotNull();
        assertThat(paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}"
                + "/exports/{exportJobId}/download"
        ).getGet()).isNotNull();

        String source = Files.readString(CONTRACT);
        assertThat(source)
            .contains("If-Match", "application/problem+json", "maxItems\": 120")
            .doesNotContain(":idempotent");

        var schemas = result.getOpenAPI().getComponents().getSchemas();
        assertThat(schemas.get("PushDatasetCatalog").getAdditionalProperties())
            .isEqualTo(false);
        assertThat(schemas.get("PushDatasetDetail").getProperties())
            .containsKeys(
                "capabilities",
                "targetEvaluatorCode",
                "anchorEvaluatorVersionId"
            );
        assertThat(schemas.get("PushDatasetCatalogEntry").getProperties())
            .containsKeys("targetEvaluatorCode", "anchorEvaluatorVersionId");
        assertThat(schemas.get("PushDatasetInput").getAdditionalProperties())
            .isEqualTo(false);
        var findingCodes = (io.swagger.v3.oas.models.media.Schema<?>) schemas
            .get("PushDatasetEvaluatorExpectation")
            .getProperties()
            .get("expectedFindingCodes");
        assertThat(findingCodes.getMaxItems()).isEqualTo(120);
        assertThat(schemas.get("PushDatasetImportReport").getAdditionalProperties())
            .isEqualTo(false);
        assertThat(schemas.get("PushDatasetImportJob").getProperties())
            .containsKey("committedRevision");
        assertThat(schemas.get("PushDatasetExportJob").getAdditionalProperties())
            .isEqualTo(false);
        assertThat(schemas.get("PushDatasetExportJob").getProperties())
            .containsKeys(
                "exportJobId",
                "resolvedRevision",
                "oracleProfile",
                "queryFingerprint",
                "manifestSha256",
                "expiresAt",
                "links"
            )
            .doesNotContainKeys("querySpec", "payload", "oracle");
    }

    @Test
    void documentsCanonicalReadyTestRevisionCollectionWithoutTemporalAlias()
        throws Exception {
        var result = new OpenAPIV3Parser().readLocation(
            RUN_CONTRACT.toString(), null, null
        );

        assertThat(result.getMessages()).isEmpty();
        var paths = result.getOpenAPI().getPaths();
        assertThat(paths).containsKeys(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions/{revisionId}",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/test-revisions",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/test-runs",
            "/api/v1/projects/{projectId}/push-quality/dataset-test-runs/{runId}"
        ).doesNotContainKeys(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions",
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions:idempotent"
        );
        var collection = paths.get(
            "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/test-revisions"
        );
        assertThat(collection.getGet()).isNotNull();
        assertThat(collection.getPost()).isNotNull();
        assertThat(collection.getPost().getParameters())
            .extracting(parameter -> parameter.get$ref() == null
                ? parameter.getName() : parameter.get$ref())
            .containsExactly(
                "#/components/parameters/IfMatch",
                "#/components/parameters/IdempotencyKey"
            );
        var revision = result.getOpenAPI().getComponents().getSchemas()
            .get("DatasetRevision");
        assertThat(revision.getProperties()).containsKeys(
            "sourceReadyManifestId", "sourceReadyManifestSha256"
        );
        assertThat(revision.getRequired()).doesNotContain(
            "sourceReadyManifestId", "sourceReadyManifestSha256"
        );
        assertThat(Files.readString(RUN_CONTRACT))
            .contains("exact current published ready manifest")
            .contains("full oracle snapshots")
            .doesNotContain(":idempotent");
    }
}
