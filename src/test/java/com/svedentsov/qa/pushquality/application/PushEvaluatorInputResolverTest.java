package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.InvocationState;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.Reason;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.ResolutionState;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.SourceState;
import com.svedentsov.qa.pushquality.domain.PushCampaignContextContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityPolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorInputResolverTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PushEvaluatorProjectReferenceResolver.ResolvedReferences NO_REFERENCES =
        PushEvaluatorProjectReferenceResolver.ResolvedReferences.empty();
    private static final String CONTEXT = """
        {"schemaVersion":"push-campaign-context-v2","facts":[{
        "sourceRef":"campaign:v1","statement":"Матч состоится", "status":"CONFIRMED","factId":"match"}]}
        """;

    @Test
    void preservesInputOrderAndExactUnicodeMappingInRuntimeEnvelope() throws Exception {
        RuntimeConfiguration runtime = runtime(List.of(
            new InputVariable("body", InputSource.DESCRIPTION, true),
            new InputVariable("headline", InputSource.TITLE, true),
            InputVariable.typedCampaignContext("facts", true, List.of("/facts")),
            new InputVariable("context_title", InputSource.INSIGHT_TITLE, false)
        ));
        SemanticContentItem content = content("  Скидка 🥦  ", "Привет\nмир", CONTEXT);
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content, NO_REFERENCES);

        assertThat(resolved.inputs()).extracting(PushEvaluatorInputResolver.InputDiagnostic::name)
            .containsExactly("body", "headline", "facts", "context_title");
        assertThat(resolved.canonicalUserData().keySet()).containsExactly("body", "headline", "facts");
        assertThat(resolved.canonicalUserData()).containsEntry("headline", "  Скидка 🥦  ")
            .containsEntry("facts", PushCampaignContextContracts.canonicalize(
                PushCampaignContextContracts.CURRENT_VERSION, List.of("/facts"), CONTEXT));
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.CALLABLE);
        var factory = new PushSemanticPromptEnvelopeFactory(new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry()
        ));
        var task = new ConfigurableEvaluatorTaskInput(
            EvaluatorRuleGroup.GENERAL, "evaluator-version:test:1",
            List.of(new ConfigurableEvaluatorItem("check-1", content.contentHash(),
                EvaluatorRuleCode.of("CHECK_MAPPING", EvaluatorRuleGroup.GENERAL),
                content, resolved.evidenceWindows())), null, runtime
        );
        assertThat(MAPPER.readTree(factory.planningProjection(task).userMessage()))
            .isEqualTo(MAPPER.valueToTree(resolved.canonicalUserData()));
        assertThat(resolved.toString()).doesNotContain("Скидка", "Матч", "Привет");
        assertThat(MAPPER.writeValueAsString(resolved.inputs())).doesNotContain("Скидка", "Матч", "Привет");
    }

    @ParameterizedTest
    @EnumSource(value = SourceState.class, names = {"MISSING", "NULL", "EMPTY"})
    void retainsTrustedPreNormalizationSourceStateSeparatelyFromRequiredGate(SourceState state) {
        var runtime = runtime(List.of(new InputVariable("insight", InputSource.INSIGHT_TITLE, true)));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", null),
            NO_REFERENCES, Map.of(InputSource.INSIGHT_TITLE, state));

        assertThat(resolved.inputs()).singleElement().satisfies(input -> {
            assertThat(input.sourceState()).isEqualTo(state);
            assertThat(input.resolutionState()).isEqualTo(ResolutionState.BLOCKED_REQUIRED);
            assertThat(input.reason()).isEqualTo(Reason.REQUIRED_INPUT_UNAVAILABLE);
        });
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.BLOCKED_REQUIRED);
        assertThatThrownBy(resolved::canonicalUserData).hasMessage("Required evaluator input is missing: insight");
    }

    @Test
    void normalizedNullAndWhitespaceDoNotInventRawMissingVersusNullProvenance() {
        var runtime = runtime(List.of(
            new InputVariable("title", InputSource.TITLE, false),
            new InputVariable("insight", InputSource.INSIGHT_TITLE, false),
            new InputVariable("context", InputSource.CAMPAIGN_CONTEXT, false)
        ));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content(" \t", "Описание", "   "), NO_REFERENCES);
        assertThat(resolved.inputs()).allSatisfy(input -> {
            assertThat(input.sourceState()).isEqualTo(SourceState.UNKNOWN);
            assertThat(input.sourceStateReason()).isEqualTo(Reason.NORMALIZED_SOURCE_PROVENANCE_UNAVAILABLE);
            assertThat(input.resolutionState()).isEqualTo(ResolutionState.OMITTED_OPTIONAL);
        });
        assertThat(resolved.canonicalUserData()).isEmpty();
    }

    @Test
    void sourceValueNormalizedAwayDoesNotBecomeResolved() {
        var runtime = runtime(List.of(new InputVariable("insight", InputSource.INSIGHT_TITLE, false)));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", null),
            NO_REFERENCES, Map.of(InputSource.INSIGHT_TITLE, SourceState.VALUE));
        assertThat(resolved.inputs()).singleElement().satisfies(input -> {
            assertThat(input.sourceState()).isEqualTo(SourceState.VALUE);
            assertThat(input.resolutionState()).isEqualTo(ResolutionState.OMITTED_OPTIONAL);
        });
        assertThat(resolved.canonicalUserData()).isEmpty();
        assertThatThrownBy(() -> new SemanticContentItem("row-1", "a".repeat(64), "Текст", "Описание",
            List.of(), List.of(), null, "одна часть", null))
            .hasMessage("Insight title and description must be present together");
    }

    @Test
    void unavailableSourceIsNotProjectedOrUsedForApplicability() {
        SourceState state = SourceState.UNAVAILABLE;
        var runtime = runtime(List.of(new InputVariable("title", InputSource.TITLE, false)),
            new ApplicabilityPolicy(ApplicabilityPolicy.VERSION, List.of(new ApplicabilityCondition(
                "title", ApplicabilityOperator.EQUALS, List.of("not-used")
            ))));
        SemanticContentItem content = content("Исходный заголовок", "Описание", null);
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content, NO_REFERENCES,
            Map.of(InputSource.TITLE, state));
        assertThat(resolved.inputs()).singleElement().satisfies(input ->
            assertThat(input.resolutionState()).isEqualTo(ResolutionState.UNAVAILABLE_SOURCE));
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.UNAVAILABLE_SOURCE);
        assertThat(resolved.conditions()).singleElement().satisfies(condition -> assertThat(condition.matched()).isNull());
        assertThatThrownBy(resolved::canonicalUserData).hasMessage("Evaluator source is unavailable for execution: title");
        assertThatThrownBy(() -> PushEvaluatorInputResolver.canonicalUserData(runtime, content,
            Map.of(InputSource.TITLE, state))).hasMessage("Evaluator source is unavailable for execution: title");
    }

    @Test
    void requiredUntypedCampaignRendersHistoricallyButNeverClaimsDispatchable() {
        var runtime = runtime(List.of(new InputVariable("context", InputSource.CAMPAIGN_CONTEXT, true)));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", "Факты"), NO_REFERENCES);
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.BLOCKED_REQUIRED);
        assertThat(resolved.inputs().getFirst().reason()).isEqualTo(Reason.REQUIRED_CAMPAIGN_SCHEMA_UNDECLARED);
        assertThat(resolved.canonicalUserData()).containsOnlyKeys("context").containsEntry("context", "Факты");
    }

    @Test
    void doesNotInferAvailabilityFromTheTextOfAnActualValue() {
        var runtime = runtime(List.of(new InputVariable("title", InputSource.TITLE, true)));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("[VISIBLE_ORIGINAL]", "Описание", null),
            NO_REFERENCES, Map.of(InputSource.TITLE, SourceState.VALUE));
        assertThat(resolved.inputs().getFirst().sourceState()).isEqualTo(SourceState.VALUE);
        assertThat(resolved.canonicalUserData()).containsEntry("title", "[VISIBLE_ORIGINAL]");
    }

    @Test
    void invalidRequiredTypedCampaignFailsRequiredGateBeforeSelection() {
        var runtime = runtime(List.of(InputVariable.typedCampaignContext("context", true, List.of("/facts"))));
        var resolved = PushEvaluatorInputResolver.resolve(runtime,
            content("Текст", "Описание", "{\"schemaVersion\":\"push-campaign-context-v2\"}"), NO_REFERENCES);
        assertThat(resolved.applicability()).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.BLOCKED_REQUIRED);
        assertThat(resolved.inputs().getFirst().reason()).isEqualTo(Reason.CAMPAIGN_CONTEXT_INVALID);
        assertThatThrownBy(resolved::canonicalUserData).hasMessage("Evaluator campaign context is invalid: context");
    }

    @Test
    void invalidOptionalTypedCampaignKeepsApplicabilitySeparateFromProjectionFailure() {
        var runtime = runtime(List.of(InputVariable.typedCampaignContext("context", false, List.of("/facts"))));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", "not JSON"), NO_REFERENCES);
        assertThat(resolved.applicability()).isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.INVALID_INPUT);
        assertThat(resolved.inputs().getFirst().resolutionState()).isEqualTo(ResolutionState.INVALID_INPUT);
        assertThatThrownBy(resolved::canonicalUserData).hasMessage("Evaluator campaign context is invalid: context");
    }

    @Test
    void reportsNoEvidenceWindowsWithoutFakingInapplicabilityOrMappingFailure() {
        var runtime = runtime(List.of(new InputVariable("context", InputSource.CAMPAIGN_CONTEXT, false)));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("", "", "Факты"), NO_REFERENCES);
        assertThat(resolved.applicability()).isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.NO_EVIDENCE_WINDOWS);
        assertThat(resolved.evidenceWindows()).isEmpty();
        assertThat(resolved.canonicalUserData()).containsEntry("context", "Факты");
    }

    @Test
    void conditionsUseRawMaterializedValuesAndPreserveAllShortCircuitSemantics() {
        var runtime = runtime(List.of(
            new InputVariable("title", InputSource.TITLE, true),
            new InputVariable("description", InputSource.DESCRIPTION, false)
        ), new ApplicabilityPolicy(ApplicabilityPolicy.VERSION, List.of(
            new ApplicabilityCondition("title", ApplicabilityOperator.ONE_OF, List.of("Текст", "Текст!")),
            new ApplicabilityCondition("description", ApplicabilityOperator.PRESENT, List.of()),
            new ApplicabilityCondition("title", ApplicabilityOperator.EQUALS, List.of("Текст"))
        )));
        var matched = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", null), NO_REFERENCES);
        assertThat(matched.conditions()).allSatisfy(condition -> assertThat(condition.matched()).isTrue());
        var missed = PushEvaluatorInputResolver.resolve(runtime, content(" Текст", "Описание", null), NO_REFERENCES);
        assertThat(missed.invocationState()).isEqualTo(InvocationState.NOT_APPLICABLE);
        assertThat(missed.conditions()).extracting(PushEvaluatorInputResolver.ConditionDiagnostic::matched)
            .containsExactly(false, null, null);
        assertThat(missed.inputs()).allSatisfy(input -> assertThat(input.resolutionState()).isEqualTo(ResolutionState.RESOLVED));
    }

    @Test
    void exactReferenceAvailabilityIsNotItsEntrySliceSizeAndNeverBecomesUserJson() {
        UUID first = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID second = UUID.fromString("10000000-0000-4000-8000-000000000002");
        var runtime = runtime(List.of(
            new InputVariable("brand", InputSource.PROJECT_REFERENCE, true, ReferenceType.BRAND_DICTIONARY, first),
            new InputVariable("legal", InputSource.PROJECT_REFERENCE, true, ReferenceType.LEGAL_REFERENCE, second),
            new InputVariable("title", InputSource.TITLE, true)
        ));
        var references = new PushEvaluatorProjectReferenceResolver.ResolvedReferences(Map.of(
            new PushEvaluatorProjectReferenceResolver.ReferenceKey(ReferenceType.BRAND_DICTIONARY, first),
            material(ReferenceType.BRAND_DICTIONARY, first, EvaluatorReferenceContentState.AVAILABLE),
            new PushEvaluatorProjectReferenceResolver.ReferenceKey(ReferenceType.LEGAL_REFERENCE, second),
            material(ReferenceType.LEGAL_REFERENCE, second, EvaluatorReferenceContentState.UNAVAILABLE)
        ));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", null), references);
        assertThat(resolved.inputs().getFirst().resolutionState()).isEqualTo(ResolutionState.RESOLVED);
        assertThat(resolved.inputs().get(1).sourceState()).isEqualTo(SourceState.UNAVAILABLE);
        assertThat(resolved.inputs().get(1).reason()).isEqualTo(Reason.EXACT_REFERENCE_UNAVAILABLE);
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.BLOCKED_REQUIRED);
        assertThat(resolved.canonicalUserData()).containsOnlyKeys("title");
    }

    @Test
    void rejectsContradictoryProvenanceWithoutReflectingSourceValue() {
        var runtime = runtime(List.of(new InputVariable("title", InputSource.TITLE, true)));
        assertThatThrownBy(() -> PushEvaluatorInputResolver.resolve(runtime, content("private-title", "Описание", null),
            NO_REFERENCES, Map.of(InputSource.TITLE, SourceState.NULL)))
            .hasMessage("Input provenance contradicts materialized source");
        assertThatThrownBy(() -> PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", null),
            NO_REFERENCES, Map.of(InputSource.PROJECT_REFERENCE, SourceState.VALUE)))
            .hasMessage("Project reference provenance is resolved from exact material");
    }

    @Test
    void usesIndependentExactReferenceMatchProjectionsForAllConditions() {
        UUID first = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID second = UUID.fromString("10000000-0000-4000-8000-000000000002");
        var brand = new InputVariable("brand", InputSource.PROJECT_REFERENCE, true, ReferenceType.BRAND_DICTIONARY, first);
        var legal = new InputVariable("legal", InputSource.PROJECT_REFERENCE, true, ReferenceType.LEGAL_REFERENCE, second);
        var projection = new ReferenceMatchProjection(ReferenceMatchProjection.VERSION,
            List.of("HEALTH_IMMUNITY_WORDING"), List.of(ReferenceMatchField.VALUE));
        var runtime = runtime(List.of(brand, legal), new ApplicabilityPolicy(
            ApplicabilityPolicy.PROJECTED_MATCH_VERSION, List.of(
                new ApplicabilityCondition("brand", ApplicabilityOperator.PRESENT, List.of()),
                new ApplicabilityCondition("brand", ApplicabilityOperator.MATCHED, List.of(), projection),
                new ApplicabilityCondition("legal", ApplicabilityOperator.MATCHED, List.of(), projection)
            )));
        var firstKey = PushEvaluatorProjectReferenceResolver.ReferenceKey.from(brand);
        var secondKey = PushEvaluatorProjectReferenceResolver.ReferenceKey.from(legal);
        var references = new PushEvaluatorProjectReferenceResolver.ResolvedReferences(Map.of(
            firstKey, material(ReferenceType.BRAND_DICTIONARY, first, EvaluatorReferenceContentState.AVAILABLE),
            secondKey, material(ReferenceType.LEGAL_REFERENCE, second, EvaluatorReferenceContentState.AVAILABLE)
        ), Map.of(
            new PushEvaluatorProjectReferenceResolver.ApplicabilityMatchKey(firstKey, projection), true,
            new PushEvaluatorProjectReferenceResolver.ApplicabilityMatchKey(secondKey, projection), false
        ));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", null), references);
        assertThat(resolved.inputs()).allSatisfy(input -> assertThat(input.resolutionState()).isEqualTo(ResolutionState.RESOLVED));
        assertThat(resolved.conditions()).extracting(PushEvaluatorInputResolver.ConditionDiagnostic::matched)
            .containsExactly(true, true, false);
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.NOT_APPLICABLE);
        assertThat(resolved.canonicalUserData()).isEmpty();
    }

    @Test
    void missingOptionalExactReferenceDoesNotClaimCallableOrUseAnotherVersion() {
        UUID exact = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID other = UUID.fromString("10000000-0000-4000-8000-000000000002");
        var runtime = runtime(List.of(new InputVariable("brand", InputSource.PROJECT_REFERENCE, false,
            ReferenceType.BRAND_DICTIONARY, exact)));
        var references = new PushEvaluatorProjectReferenceResolver.ResolvedReferences(Map.of(
            new PushEvaluatorProjectReferenceResolver.ReferenceKey(ReferenceType.BRAND_DICTIONARY, other),
            material(ReferenceType.BRAND_DICTIONARY, other, EvaluatorReferenceContentState.AVAILABLE)
        ));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Текст", "Описание", null), references);
        assertThat(resolved.applicability()).isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.UNAVAILABLE_SOURCE);
        assertThat(resolved.inputs().getFirst().sourceState()).isEqualTo(SourceState.UNAVAILABLE);
        assertThat(resolved.inputs().getFirst().reason()).isEqualTo(Reason.EXACT_REFERENCE_UNAVAILABLE);
    }

    @Test
    void partialDisplayUsesTheSameMappingWithoutMakingInvalidDataDispatchable() throws Exception {
        var runtime = runtime(List.of(new InputVariable("title", InputSource.TITLE, true),
            new InputVariable("insight", InputSource.INSIGHT_TITLE, true)));
        var resolved = PushEvaluatorInputResolver.resolve(runtime, content("Allowed title", "Body", null),
            NO_REFERENCES, Map.of(InputSource.INSIGHT_TITLE, SourceState.MISSING));
        assertThat(resolved.resolvedDisplayValues()).containsExactlyEntriesOf(Map.of("title", "Allowed title"));
        assertThatThrownBy(resolved::canonicalUserData).hasMessage("Required evaluator input is missing: insight");
        assertThat(resolved.invocationState()).isEqualTo(InvocationState.BLOCKED_REQUIRED);
        // Resolution is deliberately not a wire bean. Keep that boundary;
        // do not make it serializable merely to test the new private accessor.
        assertThatThrownBy(() -> MAPPER.writeValueAsString(resolved))
            .isInstanceOf(com.fasterxml.jackson.databind.exc.InvalidDefinitionException.class);
        assertThat(resolved.getClass().getMethod("resolvedDisplayValues")
            .isAnnotationPresent(com.fasterxml.jackson.annotation.JsonIgnore.class)).isTrue();
    }

    private static RuntimeConfiguration runtime(List<InputVariable> inputs) {
        return runtime(inputs, null);
    }

    private static RuntimeConfiguration runtime(List<InputVariable> inputs, ApplicabilityPolicy policy) {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        return new RuntimeConfiguration(defaults.configurationVersion(), defaults.mechanism(), inputs,
            defaults.output(), defaults.failureAction(), policy);
    }

    private static SemanticContentItem content(String title, String description, String campaignContext) {
        return new SemanticContentItem("row-1", "a".repeat(64), title, description, List.of(), List.of(), campaignContext);
    }

    private static EvaluatorReferenceMaterial material(ReferenceType type, UUID versionId, EvaluatorReferenceContentState state) {
        return new EvaluatorReferenceMaterial(type, null, null, EvaluatorReferenceSource.PROJECT, versionId.toString(),
            "b".repeat(64), state, 0, 0, false, List.of());
    }
}
