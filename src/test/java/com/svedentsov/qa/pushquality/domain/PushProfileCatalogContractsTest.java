package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .OperationCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.HISTORICAL_FORMULA_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .PROFILE_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog
        .HISTORICAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileCatalogContractsTest {

    @Test
    void exposesTheGeneralTypedProfileCatalog() {
        var catalog = PushProfileCatalogContracts.catalog();

        assertThat(catalog.contractVersion())
                .isEqualTo("push-quality-profile-api-v1");
        assertThat(catalog.profileSchemaVersion())
                .isEqualTo(PROFILE_SCHEMA_VERSION);
        assertThat(catalog.readOnly()).isTrue();
        assertThat(catalog.arbitraryJsonAccepted()).isFalse();
    }

    @Test
    void profileWireModelContainsEvaluatorBindingsAndNoHiddenPromptSettings()
            throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        var form = withBindings(List.of(new EvaluatorSelection(
                "LANGUAGE_RELATION_EVALUATE",
                id("language-version"),
                Map.of(),
                Map.of(),
                true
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
                .isEqualTo(PROFILE_SCHEMA_VERSION);
        assertThat(form.evaluatorBindings()).isEmpty();
    }

    @Test
    void rejectsDuplicateEvaluatorCodes() {
        EvaluatorSelection duplicate = new EvaluatorSelection(
                "CHECK_A",
                id("version-a"),
                Map.of(),
                Map.of(),
                true
        );

        assertThatThrownBy(() -> withBindings(List.of(
                duplicate,
                new EvaluatorSelection(
                        "CHECK_A", id("version-b"), Map.of(), Map.of(), true
                )
        ))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evaluator codes");
    }

    @Test
    void acceptsSelectedAdvisoryEvaluatorOutsideScoreFormula() {
        UUID scoringVersion = id("scoring-version");
        UUID advisoryVersion = id("advisory-version");
        var source = PushProfileCatalogContracts.recommendedPreset();

        var form = new PushProfileCatalogContracts.ConfigurableProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.preset(),
                List.of(
                        new EvaluatorSelection(
                                "CHECK_SCORING", scoringVersion,
                                Map.of(), Map.of(), true
                        ),
                        new EvaluatorSelection(
                                "CHECK_ADVISORY", advisoryVersion,
                                Map.of(), Map.of(), true
                        )
                ),
                new PushScoreFormulaContracts.ScoreFormulaDefinition(
                        FORMULA_SCHEMA_VERSION,
                        PushScoreFormulaContracts.Reducer.WEIGHTED_MEAN,
                        List.of(new PushScoreFormulaContracts.ScoreGroup(
                                "QUALITY", "Качество", 100, 0,
                                PushScoreFormulaContracts.GroupAggregation.AVERAGE,
                                true,
                                true
                        )),
                        List.of(new PushScoreFormulaContracts.EvaluatorWeight(
                                "CHECK_SCORING", scoringVersion, "QUALITY", 100,
                                PushScoreFormulaContracts.EvaluatorAggregation.AVERAGE,
                                true,
                                true
                        )),
                        PushScoreFormulaContracts.MissingResultPolicy
                                .EXCLUDE_WITH_COVERAGE,
                        BigDecimal.ONE,
                        List.of(new PushScoreFormulaContracts.DisplayBand(
                                "ALL", "Все оценки", BigDecimal.ZERO,
                                BigDecimal.ONE, "quality-all"
                        )),
                        new PushScoreFormulaContracts.RoundingPolicy(
                                PushScoreFormulaContracts.DisplayRoundingMode
                                        .HALF_UP,
                                1
                        ),
                        List.of()
                )
        );

        assertThat(form.evaluatorBindings()).hasSize(2);
        assertThat(form.scoreFormula().evaluatorWeights())
                .extracting(PushScoreFormulaContracts.EvaluatorWeight
                        ::evaluatorCode)
                .containsExactly("CHECK_SCORING");
    }

    @Test
    void rejectsMissingAndMismatchedCurrentActivationFlags() {
        var source = PushProfileCatalogContracts.recommendedPreset();

        assertThatThrownBy(() -> new PushProfileCatalogContracts.ConfigurableProfileForm(
                PROFILE_SCHEMA_VERSION,
                source.name(),
                source.description(),
                source.preset(),
                List.of(new EvaluatorSelection(
                        "CHECK_A", id("version-a"), Map.of(), Map.of(), null
                ))
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("evaluator enabled status does not match profile schema");

        assertThatThrownBy(() -> formula(
                FORMULA_SCHEMA_VERSION, null, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("formula enabled status does not match schema");
        assertThatThrownBy(() -> formula(
                FORMULA_SCHEMA_VERSION, true, null
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("formula enabled status does not match schema");

        var mismatchedFormula = formula(FORMULA_SCHEMA_VERSION, true, false);
        assertThatThrownBy(() -> new PushProfileCatalogContracts.ConfigurableProfileForm(
                PROFILE_SCHEMA_VERSION,
                source.name(),
                source.description(),
                source.preset(),
                List.of(new EvaluatorSelection(
                        "CHECK_A", id("version-a"), Map.of(), Map.of(), true
                )),
                mismatchedFormula
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("score formula evaluators must be exact selected versions");
    }

    @Test
    void historicalNullFlagsRemainEnabledAndAreCopiedIntoNewMutableDrafts() {
        var historicalSelection = new EvaluatorSelection(
                "CHECK_A", id("version-a"), Map.of(), Map.of(), null
        );
        var historicalFormula = formula(
                HISTORICAL_FORMULA_SCHEMA_VERSION, null, null
        );
        var historical = new PushProfileCatalogContracts.ConfigurableProfileForm(
                HISTORICAL,
                "Historical profile",
                "Frozen v1 semantics",
                PushProfileCatalogContracts.ConfigurablePresetCode.RECOMMENDED,
                List.of(historicalSelection),
                historicalFormula
        );

        assertThat(historical.enabledEvaluatorBindings())
                .containsExactly(historicalSelection);
        assertThat(historicalFormula.isEnabled(
                historicalFormula.groups().get(0)
        )).isTrue();
        assertThat(historicalFormula.isEnabled(
                historicalFormula.evaluatorWeights().get(0)
        )).isTrue();

        var current = historical.forNewDraft();

        assertThat(current.schemaVersion()).isEqualTo(PROFILE_SCHEMA_VERSION);
        assertThat(current.evaluatorBindings().get(0).enabled()).isTrue();
        assertThat(current.scoreFormula().schemaVersion())
                .isEqualTo(FORMULA_SCHEMA_VERSION);
        assertThat(current.scoreFormula().groups().get(0).enabled()).isTrue();
        assertThat(current.scoreFormula().evaluatorWeights().get(0).enabled())
                .isTrue();
        assertThat(historical.schemaVersion()).isEqualTo(HISTORICAL);
        assertThat(historical.evaluatorBindings().get(0).enabled()).isNull();
        assertThat(historical.scoreFormula().schemaVersion())
                .isEqualTo(HISTORICAL_FORMULA_SCHEMA_VERSION);
        assertThat(historical.scoreFormula().groups().get(0).enabled())
                .isNull();
        assertThat(historical.scoreFormula().evaluatorWeights().get(0).enabled())
                .isNull();
    }

    private static PushScoreFormulaContracts.ScoreFormulaDefinition formula(
            String schemaVersion,
            Boolean groupEnabled,
            Boolean evaluatorEnabled
    ) {
        UUID evaluatorVersion = id("version-a");
        return new PushScoreFormulaContracts.ScoreFormulaDefinition(
                schemaVersion,
                PushScoreFormulaContracts.Reducer.WEIGHTED_MEAN,
                List.of(new PushScoreFormulaContracts.ScoreGroup(
                        "QUALITY", "Качество", 100, 0,
                        PushScoreFormulaContracts.GroupAggregation.AVERAGE,
                        true,
                        groupEnabled
                )),
                List.of(new PushScoreFormulaContracts.EvaluatorWeight(
                        "CHECK_A", evaluatorVersion, "QUALITY", 100,
                        PushScoreFormulaContracts.EvaluatorAggregation.AVERAGE,
                        true,
                        evaluatorEnabled
                )),
                PushScoreFormulaContracts.MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                BigDecimal.ONE,
                List.of(new PushScoreFormulaContracts.DisplayBand(
                        "ALL", "Все оценки", BigDecimal.ZERO,
                        BigDecimal.ONE, "quality-all"
                )),
                new PushScoreFormulaContracts.RoundingPolicy(
                        PushScoreFormulaContracts.DisplayRoundingMode.HALF_UP,
                        1
                ),
                List.of()
        );
    }

    private static PushProfileCatalogContracts.ConfigurableProfileForm
    withBindings(List<EvaluatorSelection> bindings) {
        var source = PushProfileCatalogContracts.recommendedPreset();
        return new PushProfileCatalogContracts.ConfigurableProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.preset(),
                bindings
        );
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(
                value.getBytes(StandardCharsets.UTF_8)
        );
    }
}
