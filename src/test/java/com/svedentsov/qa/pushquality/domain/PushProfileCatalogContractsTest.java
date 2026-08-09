package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .OperationCode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileCatalogContractsTest {

    @Test
    void exposesTheGeneralTypedProfileCatalog() {
        var catalog = PushProfileCatalogContracts.catalog();

        assertThat(catalog.contractVersion())
                .isEqualTo("push-quality-profile-api-v1");
        assertThat(catalog.profileSchemaVersion())
                .isEqualTo("push-evaluation-profile-v1");
        assertThat(catalog.locale()).isEqualTo("ru-RU");
        assertThat(catalog.readOnly()).isTrue();
        assertThat(catalog.arbitraryJsonAccepted()).isFalse();
    }

    @Test
    void profileWireModelContainsEvaluatorBindingsAndNoHiddenPromptSettings()
            throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        var form = withBindings(List.of(new EvaluatorSelection(
                "LANGUAGE_RELATION_EVALUATE",
                id("language-version")
        )));
        var json = mapper.readTree(mapper.writeValueAsBytes(form));

        assertThat(json.path("evaluatorBindings").get(0)
                .path("evaluatorCode").asText())
                .isEqualTo("LANGUAGE_RELATION_EVALUATE");
        assertThat(json.has("toneOfVoice")).isFalse();
        assertThat(json.has("rawPrompt")).isFalse();
        assertThat(json.has("promptText")).isFalse();
    }

    @Test
    void profileEditingDoesNotImplicitlyAuthorizeProfilePublication() {
        var capabilities = PushProfileCatalogContracts.capabilities(
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                true,
                false,
                true
        );

        assertThat(capabilities.readOnly()).isFalse();
        assertThat(capabilities.operations())
                .extracting(operation -> operation.code())
                .containsExactly(
                        OperationCode.READ_CATALOG,
                        OperationCode.EDIT_PROFILE,
                        OperationCode.PUBLISH_PROFILE,
                        OperationCode.EDIT_PROJECT_DICTIONARIES
                );
        assertThat(capabilities.operations())
                .filteredOn(operation -> operation.code()
                        == OperationCode.EDIT_PROFILE)
                .singleElement()
                .satisfies(operation -> {
                    assertThat(operation.allowed()).isTrue();
                    assertThat(operation.requiredPermission())
                            .isEqualTo("PUSH_QUALITY_PROFILE_EDIT");
                });
        assertThat(capabilities.operations())
                .filteredOn(operation -> operation.code()
                        == OperationCode.PUBLISH_PROFILE)
                .singleElement()
                .satisfies(operation -> {
                    assertThat(operation.authorized()).isFalse();
                    assertThat(operation.allowed()).isFalse();
                    assertThat(operation.requiredPermission())
                            .isEqualTo("PUSH_QUALITY_PROFILE_PUBLISH");
                    assertThat(operation.reasonCode())
                            .isEqualTo("PERMISSION_REQUIRED");
                });
    }

    @Test
    void recommendedFormStartsWithoutImplicitEvaluatorBindings() {
        var form = PushProfileCatalogContracts.recommendedPreset();

        assertThat(form.schemaVersion())
                .isEqualTo("push-evaluation-profile-v1");
        assertThat(form.scope().locales())
                .containsExactly(
                        PushProfileCatalogContracts
                                .ConfigurableProfileLocale.RU_RU
                );
        assertThat(form.evaluatorBindings()).isEmpty();
    }

    @Test
    void rejectsDuplicateEvaluatorCodes() {
        EvaluatorSelection duplicate = new EvaluatorSelection(
                "CHECK_A",
                id("version-a")
        );

        assertThatThrownBy(() -> withBindings(List.of(
                duplicate,
                new EvaluatorSelection("CHECK_A", id("version-b"))
        ))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evaluator codes");
    }

    private static PushProfileCatalogContracts.ConfigurableProfileForm
    withBindings(List<EvaluatorSelection> bindings) {
        var source = PushProfileCatalogContracts.recommendedPreset();
        return new PushProfileCatalogContracts.ConfigurableProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.preset(),
                source.scope(),
                source.allowances(),
                bindings
        );
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(
                value.getBytes(StandardCharsets.UTF_8)
        );
    }
}
