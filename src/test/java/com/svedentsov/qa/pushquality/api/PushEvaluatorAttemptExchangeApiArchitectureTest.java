package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView;
import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

@Tag("push-quality-architecture")
class PushEvaluatorAttemptExchangeApiArchitectureTest {
    @Test void closedProjectionExactlyMatchesBothHttpRoutesAndGeneratedContract() throws Exception {
        var api=new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/openapi/push-quality-audit.json")));
        var schemas=api.path("components").path("schemas");
        Map.of(PushEvaluatorAttemptExchangeView.class,"PushEvaluatorAttemptExchangeV1",
            PushEvaluatorAttemptExchangeView.Part.class,"PushEvaluatorAttemptExchangePartV1",
            PushEvaluatorAttemptExchangeView.Metadata.class,"PushEvaluatorAttemptExchangeMetadataV1",
            PushEvaluatorAttemptExchangeView.Usage.class,"PushEvaluatorAttemptExchangeUsageV1",
            PushEvaluatorAttemptExchangeBindingPort.Selection.class,"PushEvaluatorAttemptExchangeSelectionV1").forEach((type,name)->{
                var schema=schemas.path(name);
                assertThat(schema.path("additionalProperties").asBoolean(true)).as(name).isFalse();
                assertThat(names(schema.path("properties"))).as(name).containsExactlyInAnyOrderElementsOf(
                    Arrays.stream(type.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList());
            });
        var ids=new ArrayList<String>();
        for(boolean diagnostic:List.of(false,true)) {
            String base="/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}";
            var operation=api.path("paths").path(base+(diagnostic?"/versions/{versionId}/test-runs":"/executions")
                +"/{runId}/attempts/{attemptId}/members/{memberId}/exchange").path("get");
            ids.add(operation.path("operationId").asText());
            assertThat(operation.path("description").asText()).contains("PUSH_QUALITY_PROFILE_READ","PUSH_QUALITY_LLM_TRACE_READ",
                "any shared subject","no provider call");
            var response=operation.path("responses").path("200");
            assertThat(response.path("content").path("application/json").path("schema").path("$ref").asText())
                .isEqualTo("#/components/schemas/PushEvaluatorAttemptExchangeV1");
            assertThat(response.path("headers").path("Cache-Control").path("schema").path("enum").get(0).asText()).isEqualTo("no-store");
            var parameters=new ArrayList<String>(); operation.path("parameters").forEach(p->parameters.add(p.path("name").asText()));
            assertThat(parameters).contains("projectId","evaluatorCode","runId","attemptId","memberId")
                .doesNotContain("semanticBatchId","physicalExchangeId","profileId");
            assertThat(parameters.contains("versionId")).isEqualTo(diagnostic);
        }
        assertThat(ids).containsExactlyInAnyOrderElementsOf(Arrays.stream(PushEvaluatorAttemptExchangeController.class.getDeclaredMethods())
            .filter(method->method.isAnnotationPresent(Operation.class)).map(method->method.getAnnotation(Operation.class).operationId()).toList());
        assertThat(Files.readString(Path.of("src/main/resources/frontend/src/features/push-quality/pushQualityAuditApiContract.generated.ts")))
            .contains("export type PushEvaluatorAttemptExchangeV1", "getPushEvaluatorAttemptExchange", "getPushEvaluatorTestAttemptExchange");
    }

    @Test void commonReaderCannotInvokeProviderRebuildPromptsOrReadPrivateArtifacts() {
        assertThat(Arrays.stream(PushEvaluatorAttemptExchangeService.class.getDeclaredFields()).map(field->field.getType().getSimpleName()))
            .doesNotContain("PushSemanticBatchReader", "PushSemanticStageResultReadPort", "PushSemanticProviderRequestFactory",
                "PushSemanticOllamaCapabilityProbe", "PushEvaluatorExecutionContractService", "LlmClient");
    }

    private static List<String> names(JsonNode node) { var result=new ArrayList<String>();node.fieldNames().forEachRemaining(result::add);return result; }
}
