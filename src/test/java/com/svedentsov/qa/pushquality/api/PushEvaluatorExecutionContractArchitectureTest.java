package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts;
import com.svedentsov.qa.pushquality.domain.PushOllamaRuntimeOptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushEvaluatorExecutionContractArchitectureTest {
    @Test
    void generatedSchemaFieldsMatchActualResponseRecords() throws Exception {
        JsonNode api = new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/openapi/push-quality-audit.json")));
        var names = new LinkedHashMap<Class<?>, String>();
        names.put(PushEvaluatorExecutionContractContracts.ExecutionContract.class, "PushEvaluatorExecutionContractV1");
        names.put(PushEvaluatorExecutionContractContracts.ExecutionContext.class, "PushEvaluatorExecutionContextV1");
        names.put(PushEvaluatorExecutionContractContracts.SavedConfiguration.class, "PushEvaluatorSavedExecutionConfigurationV1");
        names.put(PushEvaluatorExecutionContractContracts.InferenceConfiguration.class, "PushEvaluatorResolvedInferenceV1");
        names.put(PushEvaluatorExecutionContractContracts.RuntimeObservation.class, "PushEvaluatorRuntimeObservationV1");
        names.put(PushEvaluatorExecutionContractContracts.TransportConfiguration.class, "PushEvaluatorCurrentTransportV1");
        names.put(PushEvaluatorExecutionContractContracts.ModelObservation.class, "PushEvaluatorModelObservationV1");
        names.put(PushEvaluatorExecutionContractContracts.ReferenceDependency.class, "PushEvaluatorReferenceDependencyV1");
        names.put(PushOllamaRuntimeOptions.class, "PushEvaluatorResolvedInferenceOptionsV1");
        names.forEach((type, name) -> {
            var properties = api.path("components").path("schemas").path(name).path("properties");
            var fields = new java.util.ArrayList<String>();
            properties.fieldNames().forEachRemaining(fields::add);
            assertThat(fields).as(name).containsExactlyInAnyOrderElementsOf(Arrays.stream(type.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).toList());
        });
        var operation = api.path("paths").path("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/execution-contract").path("get");
        assertThat(operation.path("operationId").asText()).isEqualTo("getPushEvaluatorExecutionContract");
        Map<String, JsonNode> parameters = new LinkedHashMap<>();
        operation.path("parameters").forEach(value -> parameters.put(value.path("name").asText(), value));
        for (String name : java.util.List.of("profileId", "profileVersion", "versionId")) {
            assertThat(parameters.get(name).path("required").asBoolean()).as(name).isTrue();
        }
    }
}
