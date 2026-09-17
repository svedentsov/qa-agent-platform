package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetValueService;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushGoldenDatasetValueApiContractArchitectureTest {

    @Test
    void canonicalOpenApiMatchesControllerAndReadModels() throws Exception {
        var parsed = new OpenAPIV3Parser().readLocation(
            "src/main/resources/openapi/push-evaluator-quality-v1.json",
            null,
            null
        );
        assertThat(parsed.getMessages()).isEmpty();
        var openApi = parsed.getOpenAPI();
        String prefix = PushGoldenDatasetValueController.class
            .getAnnotation(RequestMapping.class).value()[0];
        var method = PushGoldenDatasetValueController.class.getMethod(
            "list", UUID.class, UUID.class, int.class, int.class
        );
        String route = prefix + method.getAnnotation(GetMapping.class)
            .value()[0];
        var operation = openApi.getPaths().get(route).getGet();

        assertThat(operation.getOperationId())
            .isEqualTo("listPushQualityGoldenDatasetValuesV1");
        assertThat(operation.getParameters())
            .extracting(parameter -> parameter.getName() == null
                ? referencedParameterName(parameter.get$ref())
                : parameter.getName())
            .containsExactlyElementsOf(List.of(
                "projectId", "goldenDatasetId", "offset", "limit"
            ));
        assertThat(operation.getResponses()).containsKeys(
            "200", "400", "403", "404", "409"
        );
        assertThat(operation.getResponses().get("200").getContent()
            .get("application/json").getSchema().get$ref())
            .endsWith("/PushQualityGoldenDatasetValuePageV1");

        var schemas = openApi.getComponents().getSchemas();
        assertRecordProperties(
            schemas.get("PushQualityGoldenDatasetValueV1")
                .getProperties().keySet(),
            PushGoldenDatasetValueService.Value.class
        );
        assertRecordProperties(
            schemas.get("PushQualityGoldenDatasetValuePageV1")
                .getProperties().keySet(),
            PushGoldenDatasetValueService.Page.class
        );
        assertThat(schemas.get("PushQualityGoldenDatasetValueV1")
            .getProperties().keySet())
            .doesNotContain(
                "encryptedArtifactLocator", "artifactLocator", "description",
                "userId", "subjectGroupKey", "locale", "platform",
                "campaignType", "campaignContext", "evaluatorCode"
            )
            .contains("title", "body", "insightTitle", "insightDescription");
    }

    private static void assertRecordProperties(
        Set<?> properties,
        Class<?> recordType
    ) {
        String[] components = Arrays.stream(recordType.getRecordComponents())
            .map(component -> component.getName())
            .toArray(String[]::new);
        assertThat(properties.stream().map(String::valueOf))
            .containsExactlyInAnyOrder(components);
    }

    private static String referencedParameterName(String reference) {
        return switch (reference) {
            case "#/components/parameters/ProjectId" -> "projectId";
            case "#/components/parameters/GoldenDatasetId" ->
                "goldenDatasetId";
            default -> throw new AssertionError(
                "Unexpected parameter reference: " + reference
            );
        };
    }
}
