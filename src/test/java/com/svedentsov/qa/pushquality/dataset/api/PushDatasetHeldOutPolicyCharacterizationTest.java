package com.svedentsov.qa.pushquality.dataset.api;

import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetHeldOutPolicyCharacterizationTest {

    private static final Path OPENAPI = Path.of(
        "src/main/resources/openapi/push-quality-v1.json"
    );

    @Test
    void canonicalSurfaceMakesHeldOutTargetAndOracleVisibilityExplicit() {
        var result = new OpenAPIV3Parser().readLocation(OPENAPI.toString(), null, null);

        assertThat(result.getMessages()).isEmpty();
        var schemas = result.getOpenAPI().getComponents().getSchemas();
        assertThat(schemas.get("PushDatasetPurpose").getEnum())
            .containsExactly("REGRESSION", "CALIBRATION", "HELD_OUT");
        assertThat(schemas.get("PushDatasetCreateRequest").getProperties())
            .containsKeys("targetEvaluatorCode", "anchorEvaluatorVersionId");
        assertThat(schemas.get("PushDatasetItem").getProperties())
            .containsKeys("expectedResult", "expectedResultVisible");
        assertThat(schemas.get("PushDatasetExportJob").getProperties())
            .containsKeys("oracleProfile", "queryFingerprint", "manifestSha256")
            .doesNotContainKeys("querySpec", "payload", "oracle");
        assertThat(result.getOpenAPI().getPaths())
            .containsKey(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports"
            )
            .containsKey(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports/{importJobId}/report"
            )
            .containsKey(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/exports"
            );
    }
}
