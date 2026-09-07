package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.svedentsov.qa.pushquality.application.PushProjectSemanticBudgetPort;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushProjectSemanticBudgetApiArchitectureTest {
    private static final String BASE = "/api/v1/projects/{projectId}/push-quality/semantic-budget";

    @Test void publicRecordWhitelistsMatchClosedGeneratedSchemas() throws Exception {
        var schemas = api().path("components").path("schemas");
        Map.of(PushProjectSemanticBudgetController.UpdateRequest.class, "PushProjectSemanticBudgetUpdateV1",
            PushProjectSemanticBudgetPort.Limits.class, "PushProjectSemanticBudgetLimitsV1",
            PushProjectSemanticBudgetPort.Policy.class, "PushProjectSemanticBudgetPolicyV1",
            PushProjectSemanticBudgetPort.Counters.class, "PushProjectSemanticBudgetCountersV1",
            PushProjectSemanticBudgetPort.Spend.class, "PushProjectSemanticSpendV1",
            PushProjectSemanticBudgetPort.Snapshot.class, "PushProjectSemanticBudgetV1").forEach((type, name) -> {
                var schema = schemas.path(name);
                var fields = Arrays.stream(type.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
                assertThat(schema.path("additionalProperties").asBoolean(true)).as(name).isFalse();
                assertThat(fieldNames(schema.path("properties"))).as(name).containsExactlyInAnyOrderElementsOf(fields);
                assertThat(values(schema.path("required"))).as(name).containsExactlyInAnyOrderElementsOf(fields);
                assertThat(fields).doesNotContain("actor", "createdBy", "inputJson", "oracle", "prompt", "exchange", "lease");
            });
    }

    @Test void requestNumbersAreRequiredExactNonnegativeInt64Values() throws Exception {
        var properties = api().path("components").path("schemas").path("PushProjectSemanticBudgetUpdateV1").path("properties");
        for (var field : PushProjectSemanticBudgetController.UpdateRequest.class.getDeclaredFields()) {
            if (field.isSynthetic()) continue;
            var property = properties.path(field.getName());
            assertThat(property.path("type").asText()).isEqualTo("integer");
            assertThat(property.path("format").asText()).isEqualTo("int64");
            assertThat(property.path("minimum").asLong(-1)).isZero();
            assertThat(field.getAnnotation(NotNull.class)).isNotNull();
            assertThat(field.getAnnotation(Min.class).value()).isZero();
            assertThat(field.getAnnotation(JsonDeserialize.class).using())
                .isEqualTo(PushProjectSemanticBudgetController.ExactLongDeserializer.class);
        }
    }

    @Test void policyAndUnknownSpendRemainExplicitlyNullableWithSeparateExecutionScopes() throws Exception {
        var schemas = api().path("components").path("schemas");
        var snapshot = schemas.path("PushProjectSemanticBudgetV1").path("properties");
        assertThat(values(snapshot.path("schemaVersion").path("enum"))).containsExactly(PushProjectSemanticBudgetPort.Snapshot.VERSION);
        assertThat(snapshot.path("policy").path("nullable").asBoolean()).isTrue();
        var spend = schemas.path("PushProjectSemanticSpendV1").path("properties");
        assertThat(values(spend.path("scope").path("enum"))).containsExactlyElementsOf(
            Arrays.stream(PushProjectSemanticBudgetPort.SpendScope.values()).map(Enum::name).toList());
        assertThat(spend.path("currency").path("nullable").asBoolean()).isTrue();
        assertThat(spend.path("confirmedCost").path("nullable").asBoolean()).isTrue();
        assertThat(spend.path("knownCostSubtotal").path("nullable").asBoolean()).isFalse();
    }

    @Test void bothProjectScopedOperationsDeclareActualHeadersAndPermissionsWithoutVolatileEtag() throws Exception {
        var path = api().path("paths").path(BASE);
        var ids = new ArrayList<String>();
        for (String verb : List.of("get", "put")) {
            var operation = path.path(verb);
            ids.add(operation.path("operationId").asText());
            var headers = operation.path("responses").path("200").path("headers");
            assertThat(fieldNames(headers)).containsExactly("Cache-Control");
            assertThat(values(headers.path("Cache-Control").path("schema").path("enum"))).containsExactly("no-store");
            assertThat(operation.path("description").asText()).contains("PUSH_QUALITY_PROFILE_READ");
            assertThat(operation.path("responses").path("200").path("content").path("application/json").path("schema").path("$ref").asText())
                .isEqualTo("#/components/schemas/PushProjectSemanticBudgetV1");
        }
        assertThat(ids).containsExactlyInAnyOrderElementsOf(Arrays.stream(PushProjectSemanticBudgetController.class.getDeclaredMethods())
            .filter(method -> method.isAnnotationPresent(Operation.class)).map(method -> method.getAnnotation(Operation.class).operationId()).toList());
        assertThat(path.path("get").path("requestBody").isMissingNode()).isTrue();
        assertThat(path.path("put").path("requestBody").path("required").asBoolean()).isTrue();
        assertThat(path.path("put").path("description").asText()).contains("admin-control-plane PUSH_QUALITY_PROMPT_EDIT", "412", "expectedRevision=0");
    }

    private static JsonNode api() throws Exception {
        return new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/openapi/push-quality-audit.json")));
    }
    private static List<String> fieldNames(JsonNode node) {
        var result = new ArrayList<String>(); node.fieldNames().forEachRemaining(result::add); return result;
    }
    private static List<String> values(JsonNode node) {
        var result = new ArrayList<String>(); node.forEach(value -> result.add(value.asText())); return result;
    }
}
