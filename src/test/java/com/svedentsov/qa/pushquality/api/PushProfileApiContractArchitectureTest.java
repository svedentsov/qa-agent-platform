package com.svedentsov.qa.pushquality.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushProfileApiContractArchitectureTest {

    private static final Path V1_CONTRACT = Path.of(
            "src/main/resources/openapi/push-quality-v1.json"
    );
    private static final Path AUDIT_CONTRACT = Path.of(
            "src/main/resources/openapi/push-quality-audit.json"
    );
    private static final Path V1_GENERATED_CLIENT = Path.of(
            "src/main/resources/frontend/src/features/push-quality/"
                    + "pushQualityApiContract.generated.ts"
    );

    @Test
    void genericProfileControllersExposeOnlyCanonicalV1Routes() {
        Set<String> paths = controllerPaths();
        Set<String> operationIds = controllerOperationIds();

        assertThat(paths)
                .isNotEmpty()
                .allMatch(path -> path.startsWith("/api/v1/"))
                .contains(
                        "/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-capabilities",
                        "/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/"
                                + "{familyId}/versions/{version}/drafts",
                        "/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/"
                                + "{familyId}/drafts",
                         "/api/v1/projects/{projectId}"
                                 + "/push-evaluation-profile-drafts/"
                                 + "{draftId}/publish",
                         "/api/v1/projects/{projectId}"
                                 + "/push-evaluation-profile-drafts/"
                                 + "{draftId}/publish-exact-successor-"
                                 + "and-make-default"
                 );
        assertThat(operationIds)
                .contains(
                        "getPushEvaluationProfileV1Catalog",
                         "getPushEvaluationProfileV1Capabilities",
                         "createRecommendedPushProfileV1Draft",
                         "createPushProfileV1VersionDraft",
                         "reopenPushProfileV1AbandonedDraft",
                         "publishPushProfileV1Draft",
                         "publishExactSuccessorAndMakeDefaultPushProfileV1Draft"
                 )
                .noneMatch(value -> value.contains("ToneOfVoice")
                        || value.contains("Calibration")
                        || value.contains("Preview")
                        || value.contains("DevelopmentCheck"));
    }

    @Test
    void exactSuccessorPublicationIsOneStrictAtomicProfileCommand() {
        OpenAPI openApi = parsedCanonicalV1();
        String path = "/api/v1/projects/{projectId}"
                + "/push-evaluation-profile-drafts/{draftId}"
                + "/publish-exact-successor-and-make-default";
        var operation = openApi.getPaths().get(path).getPost();
        Schema<?> request = openApi.getComponents().getSchemas()
                .get("PublishExactSuccessorAndMakeDefaultRequest");
        Schema<?> expectedHead = openApi.getComponents().getSchemas()
                .get("PushExactSuccessorEvaluatorHeadExpectation");

        assertThat(operation.getOperationId()).isEqualTo(
                "publishExactSuccessorAndMakeDefaultPushProfileV1Draft"
        );
        assertThat(operation.getParameters())
                .filteredOn(parameter -> parameter.getIn().equals("header"))
                .extracting(parameter -> parameter.getName())
                .containsExactlyInAnyOrder("If-Match", "Idempotency-Key");
        assertThat(operation.getParameters())
                .filteredOn(parameter -> parameter.getIn().equals("header"))
                .allMatch(parameter -> Boolean.TRUE.equals(
                        parameter.getRequired()
                ));
        assertThat(operation.getRequestBody().getRequired()).isTrue();
        assertThat(operation.getRequestBody().getContent()
                .get("application/json").getSchema().get$ref())
                .endsWith("/PublishExactSuccessorAndMakeDefaultRequest");
        assertThat(request.getAdditionalProperties()).isEqualTo(false);
        assertThat(request.getRequired()).containsExactlyInAnyOrder(
                "expectedSourceProfileId",
                "expectedSourceVersion",
                "expectedSourceSnapshotDigest",
                "expectedSourceDefault",
                "expectedTargetVersion",
                "expectedActiveEvaluatorCount",
                "expectedActiveEvaluatorCatalogDigest",
                "expectedActiveEvaluatorHeads"
        );
        assertThat(expectedHead.getAdditionalProperties()).isEqualTo(false);
        assertThat(expectedHead.getRequired()).containsExactlyInAnyOrder(
                "evaluatorCode",
                "evaluatorVersionId",
                "policyVersion"
        );
    }

    @Test
    void evaluatorLibraryRoutesAreCanonicalV1WithoutLegacyDuplicates() {
        OpenAPI openApi = parsedV1();
        Set<String> evaluatorPaths = controllerPaths(
                evaluatorV1Controllers()
        );

        assertThat(evaluatorPaths)
                .isNotEmpty()
                .allMatch(path -> path.startsWith("/api/v1/"));
        assertThat(openApi.getPaths().keySet())
                .containsAll(evaluatorPaths);
        assertThat(openApi.getPaths().values().stream()
                .flatMap(path -> path.readOperations().stream())
                .map(operation -> operation.getOperationId())
                .toList())
                .containsAll(evaluatorOperationIds());
    }

    @Test
    void profileFormPinsExactEvaluatorsAndHasNoProfileOwnedPrompt() {
        OpenAPI openApi = parsedV1();
        Schema<?> form = openApi.getComponents().getSchemas()
                .get("PushProfileFormV1");
        Schema<?> bindings = (Schema<?>) form.getProperties()
                .get("evaluatorBindings");
        Schema<?> binding = bindings.getItems();
        Schema<?> draft = openApi.getComponents().getSchemas()
                .get("PushProfileDraft");
        Schema<?> detail = openApi.getComponents().getSchemas()
                .get("PushProfileVersionDetail");

        assertThat(form.getAdditionalProperties()).isEqualTo(false);
        assertThat(form.getRequired()).contains(
                "schemaVersion",
                "name",
                "evaluatorBindings"
        );
        assertThat(form.getProperties()).doesNotContainKeys(
                "scope",
                "evaluations",
                "toneOfVoice",
                "rawPrompt",
                "promptText"
        );
        assertThat(binding.getAdditionalProperties()).isEqualTo(false);
        assertThat(binding.getRequired()).containsExactlyInAnyOrder(
                "evaluatorCode",
                "evaluatorVersionId"
        );
        assertThat(draft.getRequired()).contains(
                "projectId",
                "revision",
                "validationIssues",
                "configFingerprint"
        );
        assertThat(detail.getRequired()).containsExactlyInAnyOrder(
                "version",
                "form",
                "formFingerprint"
        );
        assertThat(openApi.getComponents().getSchemas()).doesNotContainKeys(
                "PushProfileEvaluationCode",
                "PushProfileToneOfVoicePrompt",
                "PushProfileUpdateToneOfVoicePromptRequest",
                "PushProfilePromptBinding",
                "PushProfilePromptContent"
        );
    }

    @Test
    void semanticExchangeIncludesTheGenericEvaluatorTask() {
        Schema<?> taskType = parsedV1().getComponents().getSchemas()
                .get("PushSemanticTaskTypeV1");

        assertThat(taskType.getEnum().stream().map(String::valueOf).toList())
                .containsExactly(
                        "CLAIM_EXTRACT",
                        "LANGUAGE_RELATION_EVALUATE",
                        "TONE_SAFETY_CLASSIFY",
                        "CONFIGURABLE_EVALUATOR_EXECUTE",
                        "FINDING_VERIFY"
                );
    }

    @Test
    void evaluatorRunSummaryExposesUsageAndLatencyAggregates() {
        Schema<?> item = parsedV1().getComponents().getSchemas()
                .get("PushEvaluatorResultSummaryItemV1");

        assertThat(item.getProperties()).containsKeys(
                "evaluatorDescription",
                "averageScore",
                "inputTokens",
                "outputTokens",
                "processingDurationMillis"
        );
        assertThat(item.getRequired()).contains(
                "inputTokens",
                "outputTokens",
                "processingDurationMillis"
        );
    }

    @Test
    void evaluatorLibraryContractIsNotRestrictedToToneOfVoice() {
        OpenAPI openApi = parsedV1();
        Schema<?> summary = openApi.getComponents().getSchemas()
                .get("PushEvaluatorSummaryV1");
        Schema<?> globalVersion = openApi.getComponents().getSchemas()
                .get("PushGlobalEvaluatorVersionV1");
        Schema<?> facets = openApi.getComponents().getSchemas()
                .get("PushEvaluatorFacetsV1");
        Schema<?> capability = openApi.getComponents().getSchemas()
                .get("PushEvaluatorCapabilityV1");
        Schema<?> evaluatorCode = openApi.getComponents().getParameters()
                .get("EvaluatorCode").getSchema();

        assertThat(summary.getProperties().get("evaluatorCode")
                .getPattern()).isEqualTo("^[A-Z][A-Z0-9_]{0,119}$");
        assertThat(summary.getProperties().get("familyCode").getEnum())
                .isNull();
        assertThat(globalVersion.getProperties().get("familyCode").getEnum())
                .isNull();
        assertThat(globalVersion.getProperties())
                .containsKeys(
                        "versionId",
                        "baseVersionId",
                        "content",
                        "compiledPrompt",
                        "runtimeConfiguration"
                )
                .doesNotContainKeys(
                        "projectId",
                        "sourceTemplateVersionId",
                        "ownership"
                );
        assertThat(evaluatorCode.getPattern())
                .isEqualTo("^[A-Z][A-Z0-9_]{1,119}$");
        assertThat(summary.getProperties()).doesNotContainKeys(
                "implementationKey",
                "policyGroup",
                "profileGroup"
        );
        assertThat(facets.getProperties()).containsKey("families")
                .doesNotContainKeys("policyGroups", "profileGroups");
        assertThat(summary.getProperties())
                .doesNotContainKey("calibrationState");
        assertThat(facets.getProperties())
                .doesNotContainKey("calibrationStates");
        assertThat(((Schema<?>) capability.getProperties().get("code"))
                .getEnum().stream().map(String::valueOf).toList())
                .doesNotContain("RUN_EVALUATOR_DEVELOPMENT_CHECK");
        assertThat(openApi.getComponents().getSchemas()).doesNotContainKeys(
                "PushEvaluatorPromptVersionV1",
                "PushEvaluatorDefinitionV1",
                "PushEvaluatorDefinitionOwnershipV1"
        );
        assertThat(openApi.getPaths().keySet()).contains(
                "/api/v1/push-evaluators",
                "/api/v1/push-evaluators/{evaluatorCode}",
                "/api/v1/push-evaluators/{evaluatorCode}/versions/"
                        + "{versionId}"
        );
    }

    @Test
    void evaluatorTemplateImportAndProjectAuthoringAreAbsent() {
        OpenAPI openApi = parsedV1();
        Schema<?> versionRef = openApi.getComponents().getSchemas()
                .get("PushEvaluatorVersionRefV1");

        assertThat(versionRef.getRequired())
                .contains("evaluatorVersionId", "policyVersion")
                .doesNotContain("sourceTemplateVersionId");
        assertThat(openApi.getPaths().keySet()).noneMatch(path ->
                path.contains("/template-imports")
                        || path.contains("/projects/{projectId}/push-evaluators/")
                        && (path.endsWith("/{evaluatorCode}/prompt")
                        || path.endsWith("/{evaluatorCode}/activate"))
        );
        assertThat(openApi.getComponents().getSchemas()).doesNotContainKeys(
                "ImportPushGlobalEvaluatorVersionRequestV1",
                "CreatePushEvaluatorDefinitionRequestV1",
                "UpdatePushEvaluatorDefinitionRequestV1"
        );
    }

    @Test
    void projectDefinitionProjectionReusesExactGlobalReadContractsOnly() {
        OpenAPI openApi = parsedV1();
        String base = "/api/v1/projects/{projectId}/push-evaluators/"
                + "{evaluatorCode}/definition";
        var definition = openApi.getPaths().get(base);
        var version = openApi.getPaths().get(base + "/versions/{versionId}");

        assertThat(definition.readOperations()).hasSize(1);
        assertThat(version.readOperations()).hasSize(1);
        assertThat(definition.getGet().getOperationId())
                .isEqualTo("getPushEvaluatorDefinition");
        assertThat(version.getGet().getOperationId())
                .isEqualTo("getPushEvaluatorDefinitionVersion");
        assertThat(definition.getGet().getResponses().get("200")
                .getContent().get("application/json").getSchema().get$ref())
                .endsWith("/PushGlobalEvaluatorDetailV1");
        assertThat(version.getGet().getResponses().get("200")
                .getContent().get("application/json").getSchema().get$ref())
                .endsWith("/PushGlobalEvaluatorVersionV1");
        assertThat(version.getGet().getDescription())
                .contains("PUSH_QUALITY_PROFILE_READ", "no latest fallback");
        assertThat(version.getGet().getResponses().get("200").getHeaders())
                .containsKeys("Cache-Control", "ETag");
    }

    @Test
    void executionResultsContractHasNoTraceProviderOracleOrRawJsonEscapeHatch() {
        OpenAPI openApi = parsedV1();
        String path = "/api/v1/projects/{projectId}/push-evaluators/"
                + "{evaluatorCode}/executions/{runId}/results";
        var operation = openApi.getPaths().get(path).getGet();
        assertThat(operation.getOperationId()).isEqualTo("getPushEvaluatorExecutionResults");
        assertThat(operation.getDescription()).contains("PUSH_QUALITY_PROFILE_READ");
        var schemas = openApi.getComponents().getSchemas();
        assertThat(schemas.get("PushEvaluatorExecutionResultsV1").getProperties())
                .containsOnlyKeys("contractVersion", "execution", "rows", "attemptLineage");
        assertThat(schemas.get("PushEvaluatorExecutionResultsSummaryV1").getProperties())
                .doesNotContainKeys("usageAttribution", "provider", "model");
        assertThat(schemas.get("PushEvaluatorExecutionResultRowV1").getProperties())
                .doesNotContainKeys("inputValues", "llmExchanges", "protectedOracle");
        assertThat(schemas.get("PushEvaluatorExecutionResultEnvelopeV1").getAdditionalProperties())
                .isEqualTo(false);
        assertThat(schemas.get("PushEvaluatorExecutionResultEnvelopeV1").getProperties())
                .doesNotContainKeys("protectedOracle", "providerPayload", "chainOfThought", "llmRequestText");
        assertThat(schemas.get("PushEvaluatorExecutionResultFindingV1").getProperties())
                .containsOnlyKeys("findingId", "severity", "verificationStatus");
        assertThat(schemas.get("PushEvaluatorExecutionAttemptMemberV1").getProperties())
                .containsOnlyKeys("evaluatorVersionId");
    }

    @Test
    void canonicalEvaluatorRoutesDoNotReintroduceLegacyVariants()
            throws IOException {
        String v1 = Files.readString(V1_CONTRACT, StandardCharsets.UTF_8);
        String generated = Files.readString(
                V1_GENERATED_CLIENT,
                StandardCharsets.UTF_8
        );
        String audit = Files.readString(AUDIT_CONTRACT, StandardCharsets.UTF_8);

        assertThat(v1)
                .doesNotContain("/api/v3");
        assertThat(generated)
                .doesNotContain("/api/v3")
                .doesNotContain("/calibrations")
                .doesNotContain("preview-examples")
                .doesNotContain("/development-checks")
                .doesNotContain("/semantic-tasks/{taskType}/prompt");
        assertThat(v1)
                .contains("/api/v1/push-evaluations/{runId}/preview")
                .doesNotContain("/calibrations")
                .doesNotContain("preview-examples")
                .doesNotContain("/development-checks")
                .doesNotContain("/semantic-tasks/{taskType}/prompt");
        assertThat(audit)
                .doesNotContain("/api/v3")
                .contains(
                        "/api/v1/projects/{projectId}/push-evaluators"
                )
                .contains("CONFIGURABLE_EVALUATOR_EXECUTE")
                .doesNotContain("calibration-jobs")
                .doesNotContain("sample-previews")
                .doesNotContain("/development-check");
    }

    @Test
    void v1LifecycleAndProjectDictionarySchemasAreStrictAndTyped() {
        OpenAPI openApi = parsedV1();
        Schema<?> version = openApi.getComponents().getSchemas()
                .get("PushProfileVersion");
        Schema<?> detail = openApi.getComponents().getSchemas()
                .get("PushProfileVersionDetail");
        Schema<?> score = openApi.getComponents().getSchemas()
                .get("PushProfileScoreBinding");
        Schema<?> referenceEntry = openApi.getComponents().getSchemas()
                .get("ProjectDictionaryEntry");
        Schema<?> referenceDraft = openApi.getComponents().getSchemas()
                .get("ProjectDictionaryDraft");
        Schema<?> referenceVersion = openApi.getComponents().getSchemas()
                .get("PublishedProjectDictionaryVersion");
        Schema<?> createReference = openApi.getComponents().getSchemas()
                .get("CreateProjectDictionaryDraftRequest");
        Schema<?> updateReference = openApi.getComponents().getSchemas()
                .get("UpdateProjectDictionaryDraftRequest");
        Schema<?> referenceType = openApi.getComponents().getSchemas()
                .get("ProjectDictionaryType");
        Schema<?> referenceTypeState = openApi.getComponents().getSchemas()
                .get("ProjectDictionaryTypeState");
        Schema<?> evaluatorInput = openApi.getComponents().getSchemas()
                .get("PushEvaluatorInputVariableV1");

        assertThat(List.of(
                version,
                detail,
                score,
                referenceEntry,
                referenceDraft,
                referenceVersion,
                createReference,
                updateReference
        )).allSatisfy(schema -> assertThat(
                schema.getAdditionalProperties()
        ).isEqualTo(false));
        assertThat(score.getRequired()).contains(
                "reducerVersion",
                "scorePolicyVersion",
                "scorePolicyDigest"
        ).doesNotContain(
                "toneOfVoiceScorePolicyDigest",
                "requestedAiMode",
                "calibrationState"
        );
        assertThat(detail.getRequired()).containsExactlyInAnyOrder(
                "version",
                "form",
                "formFingerprint"
        );
        assertThat(version.getProperties()).doesNotContainKey("prompts");
        assertThat(referenceEntry.getRequired()).containsExactlyInAnyOrder(
                "entryId",
                "term",
                "value",
                "note"
        );
        assertThat(referenceDraft.getRequired()).contains(
                "revision",
                "entries",
                "contentDigest"
        );
        assertThat(referenceVersion.getRequired()).contains(
                "version",
                "status",
                "contentDigest"
        );
        assertThat(createReference.getRequired()).containsExactlyInAnyOrder(
                "type",
                "baseVersionId",
                "entries"
        );
        assertThat(updateReference.getRequired()).containsExactly("entries");
        List<String> dictionaryTypes = List.of(
                "COUNTRY_POLICY",
                "HOLIDAY_POLICY",
                "LEGAL_REFERENCE",
                "EMOJI_COMPATIBILITY_POLICY",
                "PRODUCT_CATALOG",
                "EDITORIAL_LEXICON",
                "PAIN_WORD_LIST",
                "BRAND_DICTIONARY",
                "WORD_REPLACEMENTS",
                "EXCEPTIONS",
                "EMOJI_ALLOWLIST"
        );
        assertThat(enumValues(referenceType))
                .containsExactlyElementsOf(dictionaryTypes);
        assertThat(referenceTypeState.getRequired()).contains("editor");
        assertThat(enumValues((Schema<?>) referenceTypeState.getProperties()
                .get("editor")))
                .containsExactly("CHIPS", "TWO_COLUMN_TABLE");
        assertThat(enumValues((Schema<?>) evaluatorInput.getProperties()
                .get("referenceType")))
                .containsExactlyElementsOf(dictionaryTypes);
    }

    @Test
    void projectDictionaryRoutesUseOnlyTheGenericV1Contract()
            throws IOException {
        OpenAPI openApi = parsedV1();
        Set<String> routes = controllerPaths(List.of(
                PushProjectDictionaryController.class
        ));
        String contract = Files.readString(
                AUDIT_CONTRACT,
                StandardCharsets.UTF_8
        );

        assertThat(openApi.getPaths().keySet()).containsAll(routes);
        assertThat(openApi.getPaths().values().stream()
                .flatMap(path -> path.readOperations().stream())
                .map(operation -> operation.getOperationId())
                .toList())
                .containsAll(controllerOperationIds(List.of(
                        PushProjectDictionaryController.class
                )));
        assertThat(contract)
                .contains("/push-project-dictionaries")
                .contains("/push-project-dictionary-drafts")
                .contains("/push-project-dictionary-versions")
                .doesNotContain("/tone-of-voice/project-reference")
                .doesNotContain("push-tov-reference")
                .doesNotContain("EDIT_PROJECT_REFERENCES");
    }

    @Test
    void profileFamiliesExposeCreatedAndUpdatedTimestamps() {
        Schema<?> family = parsedCanonicalV1().getComponents().getSchemas()
                .get("PushProfileFamilySummary");

        assertThat(family.getProperties()).containsKeys(
                "createdAt",
                "updatedAt"
        );
        assertThat(family.getRequired()).contains(
                "createdAt",
                "updatedAt"
        );
        assertThat(((Schema<?>) family.getProperties().get("createdAt"))
                .getFormat()).isEqualTo("date-time");
        assertThat(((Schema<?>) family.getProperties().get("updatedAt"))
                .getFormat()).isEqualTo("date-time");
    }

    @Test
    void evaluatorExampleEvidenceCardinalityMatchesRuntimeContract() {
        Schema<?> example = parsedV1().getComponents().getSchemas()
                .get("PushGlobalEvaluatorExampleV1");
        Schema<?> expectedEvidence = (Schema<?>) example.getProperties()
                .get("expectedEvidence");
        Schema<?> content = parsedV1().getComponents().getSchemas()
                .get("PushGlobalEvaluatorContentV1");
        Schema<?> examples = (Schema<?>) content.getProperties()
                .get("examples");
        Schema<?> evidence = parsedV1().getComponents().getSchemas()
                .get("PushGlobalEvaluatorEvidenceV1");
        Schema<?> field = (Schema<?>) evidence.getProperties().get("field");

        assertThat(expectedEvidence.getMaxItems()).isEqualTo(4);
        assertThat(examples.getMaxItems()).isEqualTo(16);
        assertThat(field.getEnum()).extracting(Object::toString)
            .containsExactly(
            "title",
            "description",
            "insight_title",
            "insight_description"
        );
    }

    private static OpenAPI parsedV1() {
        OpenAPI openApi = new OpenAPIV3Parser().read(AUDIT_CONTRACT.toString());
        assertThat(openApi).isNotNull();
        return openApi;
    }

    private static OpenAPI parsedCanonicalV1() {
        OpenAPI openApi = new OpenAPIV3Parser().read(V1_CONTRACT.toString());
        assertThat(openApi).isNotNull();
        return openApi;
    }

    private static Set<String> controllerPaths() {
        return controllerPaths(profileBuilderV1Controllers());
    }

    private static Set<String> controllerPaths(List<Class<?>> controllers) {
        Set<String> paths = new LinkedHashSet<>();
        controllers.forEach(controller -> {
            RequestMapping root = controller.getAnnotation(
                    RequestMapping.class
            );
            assertThat(root).isNotNull();
            assertThat(root.value()).hasSize(1);
            String prefix = root.value()[0];
            Arrays.stream(controller.getDeclaredMethods())
                    .forEach(method -> addPath(prefix, paths, method));
        });
        return paths;
    }

    private static Set<String> controllerOperationIds() {
        return controllerOperationIds(profileBuilderV1Controllers());
    }

    private static Set<String> evaluatorOperationIds() {
        return controllerOperationIds(evaluatorV1Controllers());
    }

    private static Set<String> controllerOperationIds(
            List<Class<?>> controllers
    ) {
        Set<String> operationIds = new LinkedHashSet<>();
        controllers.stream()
                .flatMap(controller -> Arrays.stream(
                        controller.getDeclaredMethods()
                ))
                .filter(method -> method.isAnnotationPresent(
                        Operation.class
                ))
                .map(method -> method.getAnnotation(Operation.class)
                        .operationId())
                .filter(operationId -> !operationId.isBlank())
                .forEach(operationIds::add);
        return operationIds;
    }

    private static List<Class<?>> profileBuilderV1Controllers() {
        return List.of(
                PushProfileCatalogController.class,
                PushProfileDraftController.class,
                PushProfileLifecycleController.class,
                PushEvaluatorProfileV1PublicationController.class,
                PushProjectDictionaryController.class
        );
    }

    private static List<Class<?>> evaluatorV1Controllers() {
        return List.of(
                PushEvaluatorCatalogController.class,
                PushEvaluatorExecutionHistoryController.class,
                PushEvaluatorExecutionContractController.class,
                PushGlobalEvaluatorController.class
        );
    }

    private static void addPath(
            String prefix,
            Set<String> paths,
            Method method
    ) {
        if (method.isAnnotationPresent(GetMapping.class)) {
            paths.add(prefix + firstPath(
                    method.getAnnotation(GetMapping.class).value()));
        }
        if (method.isAnnotationPresent(PostMapping.class)) {
            paths.add(prefix + firstPath(
                    method.getAnnotation(PostMapping.class).value()));
        }
        if (method.isAnnotationPresent(PatchMapping.class)) {
            paths.add(prefix + firstPath(
                    method.getAnnotation(PatchMapping.class).value()));
        }
        if (method.isAnnotationPresent(PutMapping.class)) {
            paths.add(prefix + firstPath(
                    method.getAnnotation(PutMapping.class).value()));
        }
        if (method.isAnnotationPresent(DeleteMapping.class)) {
            paths.add(prefix + firstPath(
                    method.getAnnotation(DeleteMapping.class).value()));
        }
    }

    private static String firstPath(String[] values) {
        return values.length == 0 ? "" : values[0];
    }

    private static List<String> enumValues(Schema<?> schema) {
        List<String> values = new ArrayList<>();
        for (Object value : schema.getEnum()) {
            values.add(String.valueOf(value));
        }
        return List.copyOf(values);
    }
}
