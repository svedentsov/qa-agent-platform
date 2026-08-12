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
                                + "/push-evaluation-profile-drafts/"
                                + "{draftId}/publish"
                );
        assertThat(operationIds)
                .contains(
                        "getPushEvaluationProfileV1Catalog",
                        "getPushEvaluationProfileV1Capabilities",
                        "createRecommendedPushProfileV1Draft",
                        "createPushProfileV1VersionDraft",
                        "publishPushProfileV1Draft"
                )
                .noneMatch(value -> value.contains("ToneOfVoice")
                        || value.contains("Calibration")
                        || value.contains("Preview")
                        || value.contains("DevelopmentCheck"));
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
                "scope",
                "allowances",
                "evaluatorBindings"
        );
        assertThat(form.getProperties()).doesNotContainKeys(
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
    void evaluatorLibraryContractIsNotRestrictedToToneOfVoice() {
        OpenAPI openApi = parsedV1();
        Schema<?> summary = openApi.getComponents().getSchemas()
                .get("PushEvaluatorSummaryV1");
        Schema<?> prompt = openApi.getComponents().getSchemas()
                .get("PushEvaluatorPromptVersionV1");
        Schema<?> definition = openApi.getComponents().getSchemas()
                .get("PushEvaluatorDefinitionV1");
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
        assertThat(prompt.getProperties().get("familyCode").getEnum())
                .isNull();
        assertThat(prompt.getProperties().get("taskType").getEnum())
                .containsExactly(
                        "CLAIM_EXTRACT",
                        "LANGUAGE_RELATION_EVALUATE",
                        "TONE_SAFETY_CLASSIFY",
                        "FINDING_VERIFY",
                        "CONFIGURABLE_EVALUATOR_EXECUTE"
                );
        assertThat(definition.getProperties().get("familyCode"))
                .isNotNull();
        assertThat(evaluatorCode.getPattern())
                .isEqualTo("^[A-Z][A-Z0-9_]{1,119}$");
        assertThat(summary.getProperties()).doesNotContainKeys(
                "implementationKey",
                "policyGroup",
                "profileGroup"
        );
        assertThat(definition.getProperties())
                .doesNotContainKey("implementationKey");
        assertThat(facets.getProperties()).containsKey("families")
                .doesNotContainKeys("policyGroups", "profileGroups");
        assertThat(summary.getProperties())
                .doesNotContainKey("calibrationState");
        assertThat(facets.getProperties())
                .doesNotContainKey("calibrationStates");
        assertThat(((Schema<?>) capability.getProperties().get("code"))
                .getEnum().stream().map(String::valueOf).toList())
                .doesNotContain("RUN_EVALUATOR_DEVELOPMENT_CHECK");
        assertThat(((Schema<?>) definition.getProperties().get(
                "evaluatorCode"
        )).getPattern()).isEqualTo("^[A-Z][A-Z0-9_]{0,119}$");
        assertThat(openApi.getPaths().keySet()).contains(
                "/api/v1/projects/{projectId}/push-evaluators/"
                        + "{evaluatorCode}/prompt",
                "/api/v1/projects/{projectId}/push-evaluators/"
                        + "{evaluatorCode}/activate",
                "/api/v1/projects/{projectId}/push-evaluators/"
                        + "{evaluatorCode}/template-imports"
        );
    }

    @Test
    void evaluatorTemplateImportPinsExactImmutableVersionsAndProvenance() {
        OpenAPI openApi = parsedV1();
        Schema<?> request = openApi.getComponents().getSchemas()
                .get("ImportPushEvaluatorTemplateVersionRequestV1");
        Schema<?> promptVersion = openApi.getComponents().getSchemas()
                .get("PushEvaluatorPromptVersionV1");
        Schema<?> versionRef = openApi.getComponents().getSchemas()
                .get("PushEvaluatorVersionRefV1");
        String path = "/api/v1/projects/{projectId}/push-evaluators/"
                + "{evaluatorCode}/template-imports";

        assertThat(request.getAdditionalProperties()).isEqualTo(false);
        assertThat(request.getRequired()).containsExactly("templateVersionId");
        assertThat(request.getProperties())
                .containsKeys("templateVersionId", "baseEvaluatorVersionId");
        assertThat(promptVersion.getRequired())
                .contains("sourceTemplateVersionId");
        assertThat(versionRef.getRequired())
                .contains("sourceTemplateVersionId");
        assertThat(openApi.getPaths().get(path).getPost().getOperationId())
                .isEqualTo("importPushEvaluatorTemplateVersion");
        assertThat(openApi.getPaths().get(path).getPost().getParameters())
                .extracting(parameter -> parameter.getName())
                .contains("If-Match", "Idempotency-Key");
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

    private static OpenAPI parsedV1() {
        OpenAPI openApi = new OpenAPIV3Parser().read(AUDIT_CONTRACT.toString());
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
                PushEvaluatorDefinitionController.class,
                PushEvaluatorExecutionHistoryController.class,
                PushEvaluatorPromptVersionController.class
        );
    }

    private static void addPath(
            String prefix,
            Set<String> paths,
            Method method
    ) {
        if (method.isAnnotationPresent(GetMapping.class)) {
            paths.add(prefix + method.getAnnotation(GetMapping.class)
                    .value()[0]);
        }
        if (method.isAnnotationPresent(PostMapping.class)) {
            paths.add(prefix + method.getAnnotation(PostMapping.class)
                    .value()[0]);
        }
        if (method.isAnnotationPresent(PatchMapping.class)) {
            paths.add(prefix + method.getAnnotation(PatchMapping.class)
                    .value()[0]);
        }
        if (method.isAnnotationPresent(PutMapping.class)) {
            paths.add(prefix + method.getAnnotation(PutMapping.class)
                    .value()[0]);
        }
        if (method.isAnnotationPresent(DeleteMapping.class)) {
            paths.add(prefix + method.getAnnotation(DeleteMapping.class)
                    .value()[0]);
        }
    }

    private static List<String> enumValues(Schema<?> schema) {
        List<String> values = new ArrayList<>();
        for (Object value : schema.getEnum()) {
            values.add(String.valueOf(value));
        }
        return List.copyOf(values);
    }
}
