package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenControlIsolationPort;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushGoldenControlIsolationApiContractArchitectureTest {
    @Test
    void canonicalOpenApiRequestAndReceiptMatchActualJavaRecords() {
        var parsed = new OpenAPIV3Parser().readLocation(
            "src/main/resources/openapi/push-evaluator-quality-v1.json", null, null);
        assertThat(parsed.getMessages()).isEmpty();
        var schemas = parsed.getOpenAPI().getComponents().getSchemas();
        assertRecord(schemas.get("AttestPushQualityGoldenControlIsolationRequestV1"),
            PushGoldenControlIsolationController.Request.class);
        assertRecord(schemas.get("PushQualityGoldenControlIsolationReceiptV1"),
            PushGoldenControlIsolationPort.Receipt.class);
        assertThat(schemas.get("PushQualityGoldenControlIsolationReceiptV1").getProperties().keySet())
            .doesNotContain("rows", "input", "oracle", "evidenceCanonicalJson", "bindingCanonicalJson");
    }

    @Test
    void canonicalOperationMatchesControllerRouteAndIdentityOnlyRequest() throws Exception {
        String prefix = PushGoldenControlIsolationController.class.getAnnotation(RequestMapping.class).value()[0];
        var method = PushGoldenControlIsolationController.class.getMethod("attest",
            UUID.class, UUID.class, UUID.class, String.class, PushGoldenControlIsolationController.Request.class);
        String route = prefix + method.getAnnotation(PostMapping.class).value()[0];
        var spec = new OpenAPIV3Parser().read("src/main/resources/openapi/push-evaluator-quality-v1.json");
        var operation = spec.getPaths().get(route).getPost();
        assertThat(operation.getOperationId()).isEqualTo("attestPushQualityGoldenControlIsolationV1");
        assertThat(operation.getRequestBody().getContent().get("application/json").getSchema().get$ref())
            .endsWith("/AttestPushQualityGoldenControlIsolationRequestV1");
        assertThat(operation.getResponses()).containsKeys("200", "201", "403", "409");
        assertThat(operation.getParameters()).extracting(value -> value.getName())
            .contains("Idempotency-Key")
            .doesNotContain("If-Match");
    }

    private static void assertRecord(Schema<?> schema, Class<?> recordType) {
        assertThat(schema).isNotNull();
        var components = recordType.getRecordComponents();
        String[] names = Arrays.stream(components).map(RecordComponent::getName).toArray(String[]::new);
        assertThat(schema.getProperties().keySet()).containsExactlyInAnyOrder(names);
        assertThat(schema.getRequired()).containsExactlyInAnyOrder(names);
        assertThat(schema.getAdditionalProperties()).isEqualTo(false);
        for (var component : components) {
            Schema<?> property = schema.getProperties().get(component.getName());
            if (component.getType() == UUID.class) {
                assertThat(property.getType()).isEqualTo("string");
                assertThat(property.getFormat()).isEqualTo("uuid");
            } else if (component.getType() == Instant.class) {
                assertThat(property.getType()).isEqualTo("string");
                assertThat(property.getFormat()).isEqualTo("date-time");
            } else if (component.getType() == boolean.class) {
                assertThat(property.getType()).isEqualTo("boolean");
            } else {
                assertThat(component.getType()).isEqualTo(String.class);
                assertThat(property.getType()).isEqualTo("string");
            }
        }
    }
}
