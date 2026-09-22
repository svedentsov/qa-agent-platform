package com.svedentsov.qa.pushquality.dataset.api;

import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetReadinessPolicyCharacterizationTest {

    private static final Path SCOPE = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "00-product-scope-and-data-contract.md"
    );
    private static final Path OPENAPI = Path.of(
        "src/main/resources/openapi/push-quality-v1.json"
    );
    private static final Path GOLDEN_READINESS = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/domain/"
            + "PushGoldenWorkingRevisionGate.java"
    );
    private static final Path RUN_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushDatasetTestRunService.java"
    );

    @Test
    void publicLabelVocabularyAndBoundedReadinessResultAreExplicit() throws IOException {
        var result = new OpenAPIV3Parser().readLocation(OPENAPI.toString(), null, null);
        String scope = Files.readString(SCOPE);

        assertThat(result.getMessages()).isEmpty();
        var schemas = result.getOpenAPI().getComponents().getSchemas();
        assertThat(schemas.get("PushDatasetLabelStatus").getEnum())
            .containsExactly("UNLABELED", "LABELED", "REVIEWED", "ADJUDICATED");
        assertThat(schemas.get("PushDatasetReadinessPreflight").getProperties())
            .containsKey("gaps");
        var gaps = (io.swagger.v3.oas.models.media.Schema<?>) schemas
            .get("PushDatasetReadinessPreflight")
            .getProperties()
            .get("gaps");
        assertThat(gaps.getMaxItems()).isEqualTo(100);
        assertThat(scope)
            .contains("### P0-05: review, adjudication и coverage policy")
            .contains("dual review")
            .contains("NOT_APPLICABLE")
            .contains("bounded payload-free gap report");
    }

    @Test
    void goldenReadinessEvidenceAndIndependentControlStayPayloadFreeAndBounded()
        throws IOException {
        String readiness = Files.readString(GOLDEN_READINESS);
        String runService = Files.readString(RUN_SERVICE);

        assertThat(readiness)
            .contains("int requiredItems", "int immutableItems", "int labeledItems")
            .contains("int exactOracleItems", "int distinctInputs");
        assertThat(runService)
            .contains("MIN_INDEPENDENT_CONTROL_ITEMS = 120")
            .contains("item.labelStatus()!=LabelStatus.UNLABELED");
    }
}
