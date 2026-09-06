package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestLaunchPolicy;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestResultService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.MAX_REFERENCE_ENTRY_SELECTION;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushEvaluatorDiagnosticApiArchitectureTest {
    private static final String BASE="/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs";

    @Test void publicWhitelistMatchesClosedGeneratedSchemasWithoutInternalMaterial() throws Exception {
        var schemas=api().path("components").path("schemas");
        Map.of(PushEvaluatorTestRunController.LaunchRequest.class,"PushEvaluatorDiagnosticLaunchRequestV1",
            PushEvaluatorTestRunController.EmptyRequest.class,"PushEvaluatorDiagnosticEmptyRequestV1",
            PushEvaluatorTestRunResponse.class,"PushEvaluatorDiagnosticTestRunV1",
            PushEvaluatorTestRunResponse.Progress.class,"PushEvaluatorDiagnosticProgressV1",
            PushEvaluatorTestRunResponse.Item.class,"PushEvaluatorDiagnosticItemV1",
            PushEvaluatorTestResultController.Response.class,"PushEvaluatorDiagnosticResultsV1",
            PushEvaluatorTestResultController.AttemptsResponse.class,"PushEvaluatorDiagnosticAttemptsV1",
            PushEvaluatorTestResultService.Item.class,"PushEvaluatorDiagnosticResultItemV1").forEach((type,name)->{
                var schema=schemas.path(name);
                assertThat(schema.path("additionalProperties").asBoolean(true)).as(name).isFalse();
                assertThat(fieldNames(schema.path("properties"))).as(name).containsExactlyInAnyOrderElementsOf(
                    Arrays.stream(type.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList());
            });
        assertThat(fieldNames(schemas.path("PushEvaluatorDiagnosticTestRunV1").path("properties")))
            .doesNotContain("material","dependencies","createdBy","inputJson","oracle","approvalId","lease","idempotencyKeyHash");
        assertThat(Files.readString(Path.of("src/main/resources/frontend/src/features/push-quality/pushQualityAuditApiContract.generated.ts")))
            .contains("export type PushEvaluatorDiagnosticEmptyRequestV1 = Record<string, never>;");
    }

    @Test void requestBoundsAndRuntimeStateVocabularyCannotDrift() throws Exception {
        var schemas=api().path("components").path("schemas");
        var request=schemas.path("PushEvaluatorDiagnosticLaunchRequestV1");
        assertThat(values(request.path("required"))).containsExactly("datasetId","datasetRevisionId","itemIds");
        var ids=request.path("properties").path("itemIds");
        assertThat(ids.path("minItems").asInt()).isEqualTo(1);
        assertThat(ids.path("maxItems").asInt()).isEqualTo(PushEvaluatorMappingSourceReader.MAX_TEST_ITEMS);
        assertThat(ids.path("uniqueItems").asBoolean()).isTrue();
        for(String field:List.of("referenceVersions","referenceEntries")) {
            var references=request.path("properties").path(field);
            assertThat(references.path("additionalProperties").asBoolean(true)).isFalse();
            assertThat(fieldNames(references.path("properties"))).containsExactlyElementsOf(Arrays.stream(ReferenceType.values()).map(Enum::name).toList());
        }
        request.path("properties").path("referenceEntries").path("properties").forEach(entries->
            assertThat(entries.path("maxItems").asInt()).isEqualTo(MAX_REFERENCE_ENTRY_SELECTION));
        Map.of(PushEvaluatorTestRunPort.Status.class,"PushEvaluatorDiagnosticStatusV1",
            PushEvaluatorTestRunPort.ItemStatus.class,"PushEvaluatorDiagnosticItemStatusV1",
            PushEvaluatorTestRunPort.SelectionMode.class,"PushEvaluatorDiagnosticSelectionModeV1").forEach((type,name)->
                assertThat(values(schemas.path(name).path("enum"))).containsExactlyElementsOf(Arrays.stream(type.getEnumConstants()).map(Enum::name).toList()));
        var result=schemas.path("PushEvaluatorDiagnosticTestRunV1").path("properties");
        assertThat(values(result.path("evidenceRole").path("enum"))).containsExactly("DIAGNOSTIC");
        assertThat(values(result.path("executionKind").path("enum"))).containsExactly("EVALUATOR_TEST");
        assertThat(values(result.path("datasetPurpose").path("enum"))).containsExactly("REGRESSION","CALIBRATION");
    }

    @Test void fourExactVersionOperationsDeclareActualResponseCodesHeadersAndOptionalEmptyBodies() throws Exception {
        var paths=api().path("paths");
        var operationIds=new ArrayList<String>();
        for(var route:List.of(new String[]{"","post","202","launchPushEvaluatorDiagnosticTestRun"},
            new String[]{"/{runId}","get","200","readPushEvaluatorDiagnosticTestRun"},
            new String[]{"/{runId}/cancel","post","200","cancelPushEvaluatorDiagnosticTestRun"},
            new String[]{"/{runId}/retry","post","202","retryPushEvaluatorDiagnosticTestRun"})) {
            var operation=paths.path(BASE+route[0]).path(route[1]); operationIds.add(operation.path("operationId").asText());
            assertThat(operation.path("operationId").asText()).isEqualTo(route[3]);
            var headers=operation.path("responses").path(route[2]).path("headers");
            assertThat(fieldNames(headers)).containsExactlyInAnyOrder("Cache-Control","ETag","Location");
            assertThat(values(headers.path("Cache-Control").path("schema").path("enum"))).containsExactly("no-store");
            assertThat(operation.path("description").asText()).contains("PUSH_QUALITY_PROFILE_READ","not independent control/readiness evidence");
            if(route[0].endsWith("cancel") || route[0].endsWith("retry")) assertThat(operation.path("requestBody").path("required").asBoolean(true)).isFalse();
            if(route[0].isEmpty() || route[0].endsWith("retry")) {
                var key=java.util.stream.StreamSupport.stream(operation.path("parameters").spliterator(),false)
                    .filter(p->"Idempotency-Key".equals(p.path("name").asText())).findFirst().orElseThrow();
                assertThat(key.path("required").asBoolean()).isTrue();
                assertThat(key.path("schema").path("minLength").asInt()).isEqualTo(1);
                assertThat(key.path("schema").path("maxLength").asInt()).isEqualTo(255);
            }
        }
        assertThat(operationIds).containsExactlyInAnyOrderElementsOf(Arrays.stream(PushEvaluatorTestRunController.class.getDeclaredMethods())
            .filter(method->method.isAnnotationPresent(Operation.class)).map(method->method.getAnnotation(Operation.class).operationId()).toList());
    }

    @Test void bothLaunchRolloutControlsRemainDefaultOff() {
        assertThat(Arrays.stream(PushEvaluatorTestLaunchPolicy.class.getConstructors()[0].getParameters())
            .map(parameter->parameter.getAnnotation(Value.class).value()))
            .containsExactly("${app.pushquality.evaluator-test-run-api.commands-enabled:false}","${app.pushquality.evaluator-test-run-worker.enabled:false}");
    }

    @Test void savedResultsDeclareTheBoundedProjectionAndSourceIndependentReader() throws Exception {
        var operation=api().path("paths").path(BASE+"/{runId}/results").path("get");
        assertThat(operation.path("operationId").asText()).isEqualTo("readPushEvaluatorDiagnosticResults");
        assertThat(operation.path("description").asText()).contains("PUSH_QUALITY_PROFILE_READ","not independent control/readiness evidence");
        assertThat(fieldNames(operation.path("responses").path("200").path("headers"))).containsExactly("Cache-Control");
        var schema=api().path("components").path("schemas").path("PushEvaluatorDiagnosticResultsV1");
        assertThat(schema.path("properties").path("items").path("maxItems").asInt()).isEqualTo(PushEvaluatorMappingSourceReader.MAX_TEST_ITEMS);
        var item=api().path("components").path("schemas").path("PushEvaluatorDiagnosticResultItemV1");
        assertThat(values(item.path("properties").path("availability").path("enum")))
            .containsExactlyElementsOf(Arrays.stream(PushEvaluatorTestResultService.Availability.values()).map(Enum::name).toList());
        assertThat(item.path("properties").path("result").path("nullable").asBoolean()).isTrue();
    }

    @Test void diagnosticAttemptReadsReuseExactLineageAndSavedValuesContracts() throws Exception {
        var document=api();
        for(var route:List.of(new String[]{"/{runId}/attempts","readPushEvaluatorDiagnosticAttempts","PushEvaluatorDiagnosticAttemptsV1"},
            new String[]{"/{runId}/attempts/{attemptId}/members/{memberId}/result","readPushEvaluatorDiagnosticAttemptResult","PushEvaluatorAttemptResultV1"})) {
            var operation=document.path("paths").path(BASE+route[0]).path("get");
            assertThat(operation.path("operationId").asText()).isEqualTo(route[1]);
            assertThat(operation.path("description").asText()).contains("PUSH_QUALITY_PROFILE_READ","not independent control/readiness evidence");
            assertThat(operation.path("responses").path("200").path("content").path("application/json").path("schema").path("$ref").asText())
                .isEqualTo("#/components/schemas/"+route[2]);
            assertThat(fieldNames(operation.path("responses").path("200").path("headers"))).containsExactly("Cache-Control");
            assertThat(values(operation.path("responses").path("200").path("headers").path("Cache-Control").path("schema").path("enum")))
                .containsExactly("no-store");
        }
        var attempts=document.path("components").path("schemas").path("PushEvaluatorDiagnosticAttemptsV1").path("properties").path("attempts");
        assertThat(attempts.path("maxItems").asInt()).isEqualTo(PushEvaluatorTestResultService.MAX_DIAGNOSTIC_ATTEMPTS);
        assertThat(attempts.path("items").path("$ref").asText()).isEqualTo("#/components/schemas/PushEvaluatorExecutionAttemptLineageV1");
    }

    private static JsonNode api() throws Exception { return new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/openapi/push-quality-audit.json"))); }
    private static List<String> fieldNames(JsonNode node) { var result=new ArrayList<String>(); node.fieldNames().forEachRemaining(result::add); return result; }
    private static List<String> values(JsonNode node) { var result=new ArrayList<String>(); node.forEach(value->result.add(value.asText())); return result; }
}
