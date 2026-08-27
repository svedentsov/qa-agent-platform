package com.svedentsov.qa.pushquality.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestMapping;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorProfileV1ApiContractTest {

    private static final String HASH = "a".repeat(64);

    private static final String PATH = "/api/v1/projects/{projectId}"
            + "/push-evaluation-profiles/{profileId}/versions/{profileVersion}"
            + "/evaluator-publication";
    private static final String DEFAULT_PATH = "/api/v1/projects/{projectId}"
            + "/push-evaluation-profiles/evaluator-default";
    @Test
    void v1SpecMatchesImmutablePublicationControllerAndIsStrict() {
        OpenAPI openApi = new OpenAPIV3Parser().read(Path.of(
                "src/main/resources/openapi/push-evaluator-profile-v1.json"
        ).toString());

        assertThat(openApi).isNotNull();
        assertThat(openApi.getInfo().getVersion()).isEqualTo("1.1.0");
        assertThat(openApi.getPaths().keySet()).contains(PATH, DEFAULT_PATH);
        assertThat(openApi.getPaths().get(PATH).readOperationsMap().keySet())
                .containsExactlyInAnyOrder(
                        PathItem.HttpMethod.GET,
                        PathItem.HttpMethod.POST
                );
        assertThat(openApi.getPaths().get(DEFAULT_PATH).readOperationsMap().keySet())
                .containsExactlyInAnyOrder(
                        PathItem.HttpMethod.GET,
                        PathItem.HttpMethod.POST
                );
        assertThat(openApi.getComponents().getSchemas()
                .get("PublishPushEvaluatorProfileV1Request")
                .getAdditionalProperties()).isEqualTo(false);
        Schema<?> publishRequest = openApi.getComponents().getSchemas()
                .get("PublishPushEvaluatorProfileV1Request");
        assertThat(publishRequest.getRequired()).containsExactly("bindings");
        assertThat(publishRequest.getProperties()).containsOnlyKeys("bindings");
        Schema<?> requestedBinding = openApi.getComponents().getSchemas()
                .get("PushEvaluatorProfileV1RequestedBinding");
        assertThat(requestedBinding.getRequired())
                .containsExactly("evaluatorCode", "evaluatorVersionId");
        assertThat(requestedBinding.getProperties())
                .containsOnlyKeys(
                        "evaluatorCode",
                        "evaluatorVersionId",
                        "referenceBindings",
                        "referenceEntryBindings"
                );
        Schema<?> referenceEntryBindings = (Schema<?>) requestedBinding
                .getProperties().get("referenceEntryBindings");
        Schema<?> referenceEntryIds = (Schema<?>) referenceEntryBindings
                .getAdditionalProperties();
        assertThat(referenceEntryIds.getMinItems()).isEqualTo(1);
        assertThat(referenceEntryIds.getMaxItems()).isEqualTo(16);
        assertThat(openApi.getComponents().getSchemas()
                .get("PushEvaluatorProfileV1Publication")
                .getAdditionalProperties()).isEqualTo(false);
        assertThat(openApi.getComponents().getSchemas()
                .get("SelectPushEvaluatorProfileV1DefaultRequest")
                .getAdditionalProperties()).isEqualTo(false);
        assertThat(openApi.getComponents().getSchemas()
                .get("PushEvaluatorProfileV1DefaultSelection")
                .getAdditionalProperties()).isEqualTo(false);
        Schema<?> binding = openApi.getComponents().getSchemas()
                .get("PushEvaluatorProfileV1EvaluatorBinding");
        assertThat(binding.getRequired()).contains("executionConfiguration");
        assertThat(binding.getProperties())
                .containsKey("executionConfiguration")
                .doesNotContainKey("variableMapping");
        assertThat(((Schema<?>) binding.getProperties()
                .get("evaluatorCode")).getPattern())
                .isEqualTo("^[A-Z][A-Z0-9_]{0,119}$");
        Schema<?> runtimeInput = openApi.getComponents().getSchemas()
                .get("PushEvaluatorRuntimeInputV1");
        Schema<?> runtimeReferenceEntryIds = (Schema<?>) runtimeInput
                .getProperties().get("referenceEntryIds");
        assertThat(runtimeReferenceEntryIds.getMaxItems()).isEqualTo(16);
        assertThat(enumValues((Schema<?>) runtimeInput.getProperties()
                .get("referenceType")))
                .containsExactly(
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
        Schema<?> runtime = openApi.getComponents().getSchemas()
                .get("PushEvaluatorRuntimeConfigurationV1");
        assertThat(enumValues((Schema<?>) runtime.getProperties()
                .get("configurationVersion")))
                .containsExactly(
                        "push-configurable-evaluator-runtime-v1",
                        "push-configurable-evaluator-runtime-v2"
                );
        Schema<?> applicability = openApi.getComponents().getSchemas()
                .get("PushEvaluatorApplicabilityPolicyV1");
        assertThat(enumValues((Schema<?>) applicability.getProperties()
                .get("policyVersion")))
                .containsExactly(
                        "push-evaluator-applicability-v1",
                        "push-evaluator-applicability-v2"
                );
        Schema<?> matchProjection = openApi.getComponents().getSchemas()
                .get("PushEvaluatorReferenceMatchProjectionV1");
        assertThat(matchProjection.getRequired()).containsExactlyInAnyOrder(
                "projectionVersion",
                "entryScope",
                "eligibleEntryTerms",
                "fields"
        );
        assertThat(enumValues((Schema<?>) matchProjection.getProperties()
                .get("entryScope"))).containsExactly("ALL", "TERMS");
        Schema<?> matchFields = (Schema<?>) matchProjection.getProperties()
                .get("fields");
        assertThat(enumValues(matchFields.getItems()))
                .containsExactly("TERM", "VALUE", "NOTE");
        Schema<?> output = openApi.getComponents().getSchemas()
                .get("PushEvaluatorRuntimeOutputV1");
        assertThat(enumValues((Schema<?>) output.getProperties()
                .get("schemaVersion")))
                .containsExactly(
                        "configurable-evaluator-v1",
                        "configurable-evaluator-score-v2"
                );
        Schema<?> scoreScale = openApi.getComponents().getSchemas()
                .get("PushEvaluatorScoreScaleV1");
        assertThat(scoreScale.getRequired()).containsExactlyInAnyOrder(
                "scaleVersion", "direction", "allowedValues", "anchors"
        );

        RequestMapping mapping = PushEvaluatorProfileV1PublicationController
                .class.getAnnotation(RequestMapping.class);
        assertThat(mapping).isNotNull();
        assertThat(mapping.value()).containsExactly("/api/v1/projects/{projectId}");
    }

    @Test
    void publicProjectionUsesOnlyTheV1PublicationMarker() {
        var compiler = new PushEvaluatorProfilePublicationCompiler();
        UUID projectId = UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
        UUID profileId = UUID.fromString(
                "10000000-0000-0000-0000-000000000002"
        );
        UUID evaluatorVersionId = UUID.fromString(
                "10000000-0000-0000-0000-000000000003"
        );
        var binding = new PushEvaluatorProfileContracts.EvaluatorBinding(
                "CUSTOM_FINDING_VERIFY",
                "QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                evaluatorVersionId,
                1,
                HASH,
                "evaluator-version:" + evaluatorVersionId + ":1",
                HASH,
                PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
        var lineage = PushEvaluatorProfileContracts.EvaluatorPromptLineage
                .materialized(List.of(binding), HASH);
        var runtime = new PushEvaluatorProfileContracts.RuntimeConfiguration(
                PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION,
                profileId,
                PushEvaluationProfileSchemaCatalog.CURRENT,
                HASH,
                "DECISION",
                null,
                lineage
        );
        var current = compiler.compileBindings(
                projectId,
                profileId,
                1,
                List.of(binding),
                runtime,
                Instant.parse("2026-08-07T00:00:00Z")
        );
        assertThat(current.publicationVersion()).isEqualTo(
                "push-evaluator-profile-v1-publication-v1"
        );
        assertThat(PushEvaluatorProfileV1PublicationController
                .PublicationResponse.from(current).publicationVersion())
                .isEqualTo("push-evaluator-profile-v1-publication-v1");
    }

    private static List<String> enumValues(Schema<?> schema) {
        List<String> values = new ArrayList<>();
        for (Object value : schema.getEnum()) {
            values.add(String.valueOf(value));
        }
        return List.copyOf(values);
    }

}
