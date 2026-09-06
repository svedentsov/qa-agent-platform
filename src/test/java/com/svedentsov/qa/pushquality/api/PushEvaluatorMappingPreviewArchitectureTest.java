package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingPreviewService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.*;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushEvaluatorMappingPreviewArchitectureTest {
    @Test void generatedSchemasMatchAllActualDtoFieldsAndRequestBounds() throws Exception {
        var api = new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/openapi/push-quality-audit.json")));
        var schemas = api.path("components").path("schemas");
        var names = Map.ofEntries(
            Map.entry(PushEvaluatorMappingPreviewController.Request.class, "PushEvaluatorMappingPreviewRequestV1"),
            Map.entry(PreviewRequest.class, "PushEvaluatorMappingPreviewRequestV1"), Map.entry(Preview.class, "PushEvaluatorMappingPreviewV1"),
            Map.entry(PreviewContext.class, "PushEvaluatorMappingPreviewContextV1"), Map.entry(DatasetSelection.class, "PushEvaluatorMappingDatasetV1"),
            Map.entry(ReferenceSelection.class, "PushEvaluatorMappingReferenceV1"), Map.entry(InputMapping.class, "PushEvaluatorInputMappingV1"),
            Map.entry(ConditionMapping.class, "PushEvaluatorMappingConditionV1"), Map.entry(PreviewRow.class, "PushEvaluatorMappingPreviewRowV1"),
            Map.entry(SourceItem.class, "PushEvaluatorMappingSourceItemV1"), Map.entry(SourceItemsPage.class, "PushEvaluatorMappingSourceItemsV1"));
        names.forEach((type, name) -> {
            var fields = new java.util.ArrayList<String>();
            schemas.path(name).path("properties").fieldNames().forEachRemaining(fields::add);
            assertThat(fields).as(name).containsExactlyInAnyOrderElementsOf(Arrays.stream(type.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).toList());
        });
        var ids = schemas.path("PushEvaluatorMappingPreviewRequestV1").path("properties").path("itemIds");
        assertThat(ids.path("minItems").asInt()).isEqualTo(1);
        assertThat(ids.path("maxItems").asInt()).isEqualTo(MAX_ITEMS);
        assertThat(ids.path("uniqueItems").asBoolean()).isTrue();
        assertThat(schemas.path("PushEvaluatorInputMappingV1").path("properties").path("valuePreview").path("maxLength").asInt())
            .isEqualTo(MAX_VALUE_CODE_POINTS);
        var operation = api.path("paths").path("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/input-mapping-preview").path("post");
        assertThat(operation.path("operationId").asText()).isEqualTo("previewPushEvaluatorInputMapping");
        assertThat(operation.path("requestBody").path("required").asBoolean()).isTrue();
        assertThat(operation.path("responses").path("200").isMissingNode()).isFalse();
        var source = api.path("paths").path("/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions/{revisionId}/input-items").path("get");
        assertThat(source.path("operationId").asText()).isEqualTo("listPushEvaluatorMappingSourceItems");
        assertThat(schemas.path("PushEvaluatorMappingSourceItemsV1").path("properties").path("limit").path("maximum").asInt())
            .isEqualTo(PushEvaluatorMappingSourceReader.MAX_PAGE_SIZE);
    }

    @Test void previewStateVocabularyCoversTheRuntimeAndCannotAcquireDispatchDependencies() {
        assertThat(Arrays.stream(SourceValueState.values()).map(Enum::name)).containsExactlyElementsOf(
            Arrays.stream(PushEvaluatorInputResolver.SourceState.values()).map(Enum::name).toList());
        assertThat(Arrays.stream(MappingState.values()).map(Enum::name)).containsExactlyElementsOf(
            Arrays.stream(PushEvaluatorInputResolver.ResolutionState.values()).map(Enum::name).toList());
        assertThat(Arrays.stream(InputInvocationState.values()).map(Enum::name)).containsAll(
            Arrays.stream(PushEvaluatorInputResolver.InvocationState.values()).map(Enum::name).toList());
        assertThat(PushEvaluatorMappingSourceReader.MAX_ITEMS).isEqualTo(MAX_ITEMS);
        assertThat(Arrays.stream(PushEvaluatorMappingPreviewService.class.getConstructors()[0].getParameterTypes())
            .map(Class::getSimpleName)).containsExactly("PushEvaluatorExecutionContextReader", "PushGlobalEvaluatorPort",
                "PushEvaluatorPromptCompiler", "PushEvaluatorPromptLineageCompiler", "PushEvaluatorMappingSourceReader",
                "PushEvaluatorProjectReferenceResolver");
    }
}
