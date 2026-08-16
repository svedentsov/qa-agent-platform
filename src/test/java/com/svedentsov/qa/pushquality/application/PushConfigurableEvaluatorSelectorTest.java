package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityPolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .EvaluatorReferenceSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushConfigurableEvaluatorSelectorTest {

    private static final Instant CAPTURED_AT = Instant.parse(
            "2026-08-04T10:00:00Z"
    );
    private final PushConfigurableEvaluatorSelector selector =
            new PushConfigurableEvaluatorSelector();

    @Test
    void usesOpenCodesAndStoredCategoryWithoutBackendMapping() {
        List<EvaluatorBinding> bindings = List.of(
                binding("CHECK_FACTS", "FACTS", 1),
                binding("CHECK_SOURCE", "FACTS", 2),
                binding("CHECK_BRAND", "BRAND_LANGUAGE", 3)
        );

        var selection = selector.select(
                publication(bindings),
                content("ru-RU")
        );

        assertThat(selection.enabledRuleCodes()).containsExactlyInAnyOrder(
                "CHECK_FACTS", "CHECK_SOURCE", "CHECK_BRAND"
        );
        assertThat(selection.expectations()).extracting(value ->
                value.family().name()).containsExactly(
                "BRAND_LANGUAGE", "FACTS"
        );
        assertThat(selection.calls()).hasSize(3)
                .allSatisfy(call -> assertThat(call.items()).hasSize(1));
        assertThat(selection.calls())
                .extracting(call -> call.items().getFirst().ruleCode().name())
                .containsExactly("CHECK_BRAND", "CHECK_FACTS", "CHECK_SOURCE");
    }

    @Test
    void storedCategoryOverridesCategoryOfKnownSeedCode() {
        var selection = selector.select(
                publication(List.of(binding(
                        EvaluatorRuleCode.valueOf("TOV_SIMPLE_LANGUAGE").name(),
                        "BRAND_LANGUAGE",
                        7
                ))),
                content("ru-RU")
        );

        assertThat(selection.calls()).singleElement().satisfies(call -> {
            assertThat(call.evaluatorGroup().name())
                    .isEqualTo("BRAND_LANGUAGE");
            assertThat(call.items().getFirst().ruleCode().family().name())
                    .isEqualTo("BRAND_LANGUAGE");
        });
    }

    @Test
    void localeComesFromTheVisibleContentInput() {
        var selection = selector.select(
                publication(List.of(binding("CHECK_FACTS", "FACTS", 1))),
                content("en-US")
        );

        assertThat(selection.applicability())
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(selection.calls()).singleElement().satisfies(call ->
                assertThat(call.items().getFirst().content().locale())
                        .isEqualTo("en-US"));
    }

    @Test
    void keepsAnExactDeterministicBindingWithoutChangingItsMechanism() {
        EvaluatorBinding deterministic = binding(
                "CHECK_FACTS",
                "FACTS",
                1,
                RuntimeConfiguration.DEFAULT_DETERMINISTIC
        );

        var selection = selector.select(
                publication(List.of(deterministic)),
                content("ru-RU")
        );

        assertThat(selection.calls()).singleElement().satisfies(call ->
                assertThat(call.runtimeConfiguration().mechanism())
                        .isEqualTo(ExecutionMechanism.DETERMINISTIC));
    }

    @Test
    void eachCallReceivesOnlyItsExplicitlyPinnedProjectDictionary() {
        UUID brandVersionId = UUID.fromString(
                "30000000-0000-0000-0000-000000000001"
        );
        UUID exceptionsVersionId = UUID.fromString(
                "30000000-0000-0000-0000-000000000002"
        );
        EvaluatorBinding brand = binding(
                "CHECK_BRAND",
                "BRAND_LANGUAGE",
                1,
                runtimeWithReference(
                        "brand_dictionary",
                        ReferenceType.BRAND_DICTIONARY,
                        brandVersionId
                )
        );
        EvaluatorBinding exceptions = binding(
                "CHECK_EXCEPTIONS",
                "BRAND_LANGUAGE",
                2,
                runtimeWithReference(
                        "exceptions",
                        ReferenceType.EXCEPTIONS,
                        exceptionsVersionId
                )
        );
        var resolved = new PushEvaluatorProjectReferenceResolver
                .ResolvedReferences(Map.of(
                new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                        ReferenceType.BRAND_DICTIONARY,
                        brandVersionId
                ), material(ReferenceType.BRAND_DICTIONARY, brandVersionId),
                new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                        ReferenceType.EXCEPTIONS,
                        exceptionsVersionId
                ), material(ReferenceType.EXCEPTIONS, exceptionsVersionId)
        ));

        var selection = selector.select(
                publication(List.of(brand, exceptions)),
                content("ru-RU"),
                resolved
        );

        assertThat(selection.calls()).hasSize(2);
        assertThat(selection.calls().get(0).items().getFirst()
                .referenceMaterials()).singleElement().satisfies(value -> {
                    assertThat(value.type())
                            .isEqualTo(ReferenceType.BRAND_DICTIONARY);
                    assertThat(value.versionRef())
                            .isEqualTo(brandVersionId.toString());
                });
        assertThat(selection.calls().get(1).items().getFirst()
                .referenceMaterials()).singleElement().satisfies(value -> {
                    assertThat(value.type())
                            .isEqualTo(ReferenceType.EXCEPTIONS);
                    assertThat(value.versionRef())
                            .isEqualTo(exceptionsVersionId.toString());
        });
    }

    @Test
    void exactReferenceWithoutContentMatchStillRunsTheEvaluator() {
        UUID versionId = UUID.fromString(
                "30000000-0000-0000-0000-000000000003"
        );
        EvaluatorBinding binding = binding(
                "CHECK_REFERENCE_MATCH",
                "GENERAL",
                4,
                runtimeWithMatchedReference(versionId)
        );
        var key = new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                ReferenceType.BRAND_DICTIONARY,
                versionId
        );

        var noMatch = selector.select(
                publication(List.of(binding)),
                content("ru-RU"),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(key, material(
                                ReferenceType.BRAND_DICTIONARY,
                                versionId
                        ))
                )
        );

        assertThat(noMatch.applicabilityFor("CHECK_REFERENCE_MATCH"))
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(noMatch.calls()).singleElement().satisfies(call ->
                assertThat(call.items().getFirst().referenceMaterials())
                        .singleElement()
                        .satisfies(reference ->
                                assertThat(reference.matchPresent()).isFalse()));

        var matched = selector.select(
                publication(List.of(binding)),
                content("ru-RU"),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(key, matchedMaterial(versionId))
                )
        );

        assertThat(matched.applicabilityFor("CHECK_REFERENCE_MATCH"))
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(matched.calls()).hasSize(1);
    }

    @Test
    void requiredExactReferenceWithoutAnExplicitMatchPolicyStillRuns() {
        UUID versionId = UUID.fromString(
                "30000000-0000-0000-0000-000000000004"
        );
        EvaluatorBinding binding = binding(
                "CHECK_REFERENCE_CONTEXT",
                "GENERAL",
                5,
                runtimeWithReference(
                        "brand_dictionary",
                        ReferenceType.BRAND_DICTIONARY,
                        versionId
                )
        );
        var key = new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                ReferenceType.BRAND_DICTIONARY,
                versionId
        );

        var selection = selector.select(
                publication(List.of(binding)),
                content("ru-RU"),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(key, material(
                                ReferenceType.BRAND_DICTIONARY,
                                versionId
                        ))
                )
        );

        assertThat(selection.applicabilityFor("CHECK_REFERENCE_CONTEXT"))
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(selection.calls()).singleElement().satisfies(call ->
                assertThat(call.items().getFirst().referenceMaterials())
                        .singleElement()
                        .satisfies(reference -> {
                            assertThat(reference.contentState())
                                    .isEqualTo(EvaluatorReferenceContentState.AVAILABLE);
                            assertThat(reference.matchPresent()).isFalse();
                        }));
    }

    @Test
    void unavailableRequiredReferenceStillFailsClosedBeforeModelCall() {
        UUID versionId = UUID.fromString(
                "30000000-0000-0000-0000-000000000005"
        );
        EvaluatorBinding binding = binding(
                "CHECK_REFERENCE_UNAVAILABLE",
                "GENERAL",
                6,
                runtimeWithMatchedReference(versionId)
        );
        var key = new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                ReferenceType.BRAND_DICTIONARY,
                versionId
        );
        var unavailable = new EvaluatorReferenceMaterial(
                ReferenceType.BRAND_DICTIONARY,
                EvaluatorReferenceSource.PROJECT,
                versionId.toString(),
                "0".repeat(64),
                EvaluatorReferenceContentState.UNAVAILABLE,
                0,
                0,
                false,
                List.of()
        );

        var selection = selector.select(
                publication(List.of(binding)),
                content("ru-RU"),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(key, unavailable)
                )
        );

        assertThat(selection.applicabilityFor(
                "CHECK_REFERENCE_UNAVAILABLE"
        )).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.calls()).isEmpty();
    }

    @Test
    void excludesOneNonApplicableEvaluatorBeforeCreatingModelCalls() {
        EvaluatorBinding promo = binding(
                "CHECK_PROMO",
                "GENERAL",
                1,
                runtimeForCampaignType("PROMO")
        );
        EvaluatorBinding service = binding(
                "CHECK_SERVICE",
                "GENERAL",
                2,
                runtimeForCampaignType("SERVICE")
        );

        var selection = selector.select(
                publication(List.of(promo, service)),
                content("ru-RU")
        );

        assertThat(selection.applicability())
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(selection.enabledRuleCodes())
                .containsExactlyInAnyOrder("CHECK_PROMO", "CHECK_SERVICE");
        assertThat(selection.applicabilityFor("CHECK_PROMO"))
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(selection.applicabilityFor("CHECK_SERVICE"))
                .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.expectations()).singleElement()
                .satisfies(expectation -> assertThat(
                        expectation.ruleCodes()
                ).extracting(EvaluatorRuleCode::name)
                        .containsExactly("CHECK_PROMO"));
        assertThat(selection.calls()).singleElement().satisfies(call ->
                assertThat(call.items().getFirst().ruleCode().name())
                        .isEqualTo("CHECK_PROMO"));
    }

    @Test
    void doesNotCreateAnyExpectationOrCallWhenAllChecksAreNotApplicable() {
        var selection = selector.select(
                publication(List.of(binding(
                        "CHECK_SERVICE",
                        "GENERAL",
                        1,
                        runtimeForCampaignType("SERVICE")
                ))),
                content("ru-RU")
        );

        assertThat(selection.applicability())
                .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.applicabilityFor("CHECK_SERVICE"))
                .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.expectations()).isEmpty();
        assertThat(selection.calls()).isEmpty();
    }

    private static Publication publication(List<EvaluatorBinding> bindings) {
        return new Publication(
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.PUBLICATION_VERSION,
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                UUID.fromString("10000000-0000-0000-0000-000000000002"),
                1,
                bindings,
                PushEvaluatorExecutionPlan.compileBindings(bindings).digest(),
                CAPTURED_AT,
                new com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.RuntimeConfiguration(
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts
                                .RUNTIME_CONFIGURATION_VERSION,
                        UUID.fromString(
                                "10000000-0000-0000-0000-000000000003"
                        ),
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluationProfileSchemaCatalog.CURRENT,
                        "f".repeat(64),
                        "ADVISORY",
                        null,
                        null
                )
        );
    }

    private static EvaluatorBinding binding(
            String code,
            String family,
            int suffix
    ) {
        return binding(code, family, suffix, RuntimeConfiguration.DEFAULT_LLM);
    }

    private static EvaluatorBinding binding(
            String code,
            String family,
            int suffix,
            RuntimeConfiguration runtime
    ) {
        UUID versionId = UUID.nameUUIDFromBytes((code + suffix).getBytes(
                java.nio.charset.StandardCharsets.UTF_8
        ));
        return new EvaluatorBinding(
                code,
                family,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                versionId,
                1,
                Integer.toString(suffix).repeat(64),
                Map.of(),
                "evaluator-version:" + versionId + ":1",
                Integer.toHexString((suffix + 3) % 16).repeat(64),
                runtime
        );
    }

    private static RuntimeConfiguration runtimeWithReference(
            String name,
            ReferenceType type,
            UUID versionId
    ) {
        return new RuntimeConfiguration(
                RuntimeConfiguration.VERSION,
                ExecutionMechanism.LLM,
                List.of(
                        new InputVariable("title", InputSource.TITLE, true),
                        new InputVariable(
                                name,
                                InputSource.PROJECT_REFERENCE,
                                true,
                                type,
                                versionId
                        )
                ),
                new OutputConfiguration(
                        "configurable-evaluator-v1",
                        Set.of("COMPLIANT", "VIOLATION"),
                        true
                ),
                FailureAction.MARK_FAILED
        );
    }

    private static RuntimeConfiguration runtimeForCampaignType(String value) {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        return new RuntimeConfiguration(
                defaults.configurationVersion(),
                defaults.mechanism(),
                defaults.inputs(),
                defaults.output(),
                defaults.failureAction(),
                new ApplicabilityPolicy(
                        ApplicabilityPolicy.VERSION,
                        List.of(new ApplicabilityCondition(
                                "campaign_type",
                                ApplicabilityOperator.EQUALS,
                                List.of(value)
                        ))
                )
        );
    }

    private static RuntimeConfiguration runtimeWithMatchedReference(
            UUID versionId
    ) {
        RuntimeConfiguration defaults = runtimeWithReference(
                "brand_dictionary",
                ReferenceType.BRAND_DICTIONARY,
                versionId
        );
        return new RuntimeConfiguration(
                defaults.configurationVersion(),
                defaults.mechanism(),
                defaults.inputs(),
                defaults.output(),
                defaults.failureAction(),
                new ApplicabilityPolicy(
                        ApplicabilityPolicy.VERSION,
                        List.of(new ApplicabilityCondition(
                                "brand_dictionary",
                                ApplicabilityOperator.MATCHED,
                                List.of()
                        ))
                )
        );
    }

    private static EvaluatorReferenceMaterial material(
            ReferenceType type,
            UUID versionId
    ) {
        return new EvaluatorReferenceMaterial(
                type,
                EvaluatorReferenceSource.PROJECT,
                versionId.toString(),
                "e".repeat(64),
                EvaluatorReferenceContentState.AVAILABLE,
                0,
                0,
                false,
                List.of()
        );
    }

    private static EvaluatorReferenceMaterial matchedMaterial(UUID versionId) {
        return new EvaluatorReferenceMaterial(
                ReferenceType.BRAND_DICTIONARY,
                EvaluatorReferenceSource.PROJECT,
                versionId.toString(),
                "e".repeat(64),
                EvaluatorReferenceContentState.AVAILABLE,
                1,
                1,
                false,
                List.of(new com.svedentsov.qa.pushquality.domain
                        .PushProjectDictionaryContracts.DictionaryEntry(
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000001"
                        ),
                        "Скидка",
                        null,
                        null
                ))
        );
    }

    private static SemanticContentItem content(String locale) {
        return new SemanticContentItem(
                "row-1",
                "d".repeat(64),
                locale,
                "PROMO",
                "platform-v1",
                "Скидка 20%",
                "Закажите продукты сегодня",
                List.of(),
                List.of()
        );
    }

}
