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
        .ReferenceMatchField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ReferenceMatchProjection;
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
    void savedMaterialAndPublicationUseOneExactSelector() {
        var exact = publication(List.of(binding("CHECK_FACTS", "FACTS", 1)));
        var material = new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION, exact.projectId(), exact.bindings(),
            com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage.materialized(exact.bindings(), "a".repeat(64)));
        var references = PushEvaluatorProjectReferenceResolver.ResolvedReferences.empty();
        assertThat(selector.selectMaterial(material, content(), references)).isEqualTo(selector.select(exact, content(), references));
    }

    @Test
    void usesOpenCodesAndStoredCategoryWithoutBackendMapping() {
        List<EvaluatorBinding> bindings = List.of(
                binding("CHECK_FACTS", "FACTS", 1),
                binding("CHECK_SOURCE", "FACTS", 2),
                binding("CHECK_BRAND", "BRAND_LANGUAGE", 3)
        );

        var selection = selector.select(
                publication(bindings),
                content()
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
                content()
        );

        assertThat(selection.calls()).singleElement().satisfies(call -> {
            assertThat(call.evaluatorGroup().name())
                    .isEqualTo("BRAND_LANGUAGE");
            assertThat(call.items().getFirst().ruleCode().family().name())
                    .isEqualTo("BRAND_LANGUAGE");
        });
    }

    @Test
    void visibleContentIsApplicableWithoutLaunchLocale() {
        var selection = selector.select(
                publication(List.of(binding("CHECK_FACTS", "FACTS", 1))),
                content()
        );

        assertThat(selection.applicability())
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(selection.calls()).singleElement().satisfies(call ->
                assertThat(call.items().getFirst().content().title())
                        .isEqualTo("Скидка 20%"));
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
                content()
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
                content(),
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
    void matchedReferencePolicySkipsRowsWithoutAContentMatch() {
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
                content(),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(key, material(
                                ReferenceType.BRAND_DICTIONARY,
                                versionId
                        ))
                )
        );

        assertThat(noMatch.applicabilityFor("CHECK_REFERENCE_MATCH"))
                .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(noMatch.calls()).isEmpty();

        var matched = selector.select(
                publication(List.of(binding)),
                content(),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(key, matchedMaterial(versionId))
                )
        );

        assertThat(matched.applicabilityFor("CHECK_REFERENCE_MATCH"))
                .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(matched.calls()).hasSize(1);
    }

    @Test
    void usesProjectedMatchForMatchedButAvailabilityForPresent() {
        UUID versionId = UUID.fromString(
            "30000000-0000-0000-0000-000000000009"
        );
        ReferenceMatchProjection projection = new ReferenceMatchProjection(
            ReferenceMatchProjection.VERSION,
            List.of("HEALTH_IMMUNITY_WORDING"),
            List.of(ReferenceMatchField.VALUE)
        );
        EvaluatorBinding matchedBinding = binding(
            "CHECK_PROJECTED_MATCH",
            "GENERAL",
            9,
            runtimeWithProjectedMatchedReference(versionId, projection)
        );
        var projectedKey =
            new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                ReferenceType.BRAND_DICTIONARY,
                versionId
            );
        var applicabilityKey = new PushEvaluatorProjectReferenceResolver
            .ApplicabilityMatchKey(
                projectedKey,
                projection
            );
        EvaluatorReferenceMaterial visible = matchedMaterial(versionId);

        var projectedMiss = selector.select(
            publication(List.of(matchedBinding)),
            content(),
            new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                Map.of(projectedKey, visible),
                Map.of(applicabilityKey, false)
            )
        );
        var projectedHit = selector.select(
            publication(List.of(matchedBinding)),
            content(),
            new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                Map.of(projectedKey, visible),
                Map.of(applicabilityKey, true)
            )
        );

        assertThat(projectedMiss.applicabilityFor("CHECK_PROJECTED_MATCH"))
            .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(projectedMiss.calls()).isEmpty();
        assertThat(projectedHit.applicabilityFor("CHECK_PROJECTED_MATCH"))
            .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(projectedHit.calls()).hasSize(1);

        EvaluatorBinding presentBinding = binding(
            "CHECK_REFERENCE_PRESENT",
            "GENERAL",
            8,
            runtimeWithPresentReference(versionId)
        );
        var legacyKey = new PushEvaluatorProjectReferenceResolver.ReferenceKey(
            ReferenceType.BRAND_DICTIONARY,
            versionId
        );
        var present = selector.select(
            publication(List.of(presentBinding)),
            content(),
            new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                Map.of(legacyKey, visible)
            )
        );

        assertThat(present.applicabilityFor("CHECK_REFERENCE_PRESENT"))
            .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(present.calls()).hasSize(1);
    }

    @Test
    void independentlyGatesProductPropertiesAndHealthClaimsByOwnMatch() {
        UUID productVersionId = UUID.fromString(
                "30000000-0000-0000-0000-000000000006"
        );
        UUID legalVersionId = UUID.fromString(
                "30000000-0000-0000-0000-000000000007"
        );
        EvaluatorBinding product = binding(
                "TOV_PRODUCT_PROPERTY_GROUNDING",
                "HEALTH",
                7,
                runtimeWithMatchedReference(
                        "reference_product_catalog",
                        ReferenceType.PRODUCT_CATALOG,
                        productVersionId
                )
        );
        EvaluatorBinding health = binding(
                "TOV_HEALTH_CLAIM_GROUNDING",
                "HEALTH",
                8,
                runtimeWithMatchedReference(
                        "reference_legal_reference",
                        ReferenceType.LEGAL_REFERENCE,
                        legalVersionId
                )
        );
        var productKey = new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                ReferenceType.PRODUCT_CATALOG,
                productVersionId
        );
        var legalKey = new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                ReferenceType.LEGAL_REFERENCE,
                legalVersionId
        );

        var productOnly = selector.select(
                publication(List.of(product, health)),
                content(),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(
                                productKey,
                                matchedMaterial(
                                        ReferenceType.PRODUCT_CATALOG,
                                        productVersionId,
                                        "Скидка"
                                ),
                                legalKey,
                                material(
                                        ReferenceType.LEGAL_REFERENCE,
                                        legalVersionId
                                )
                        )
                )
        );

        assertThat(productOnly.applicabilityFor(
                "TOV_PRODUCT_PROPERTY_GROUNDING"
        )).isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(productOnly.applicabilityFor(
                "TOV_HEALTH_CLAIM_GROUNDING"
        )).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(productOnly.calls())
                .extracting(call -> call.items().getFirst().ruleCode().name())
                .containsExactly("TOV_PRODUCT_PROPERTY_GROUNDING");

        var healthOnly = selector.select(
                publication(List.of(product, health)),
                content(),
                new PushEvaluatorProjectReferenceResolver.ResolvedReferences(
                        Map.of(
                                productKey,
                                material(
                                        ReferenceType.PRODUCT_CATALOG,
                                        productVersionId
                                ),
                                legalKey,
                                matchedMaterial(
                                        ReferenceType.LEGAL_REFERENCE,
                                        legalVersionId,
                                        "Скидка"
                                )
                        )
                )
        );

        assertThat(healthOnly.applicabilityFor(
                "TOV_PRODUCT_PROPERTY_GROUNDING"
        )).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(healthOnly.applicabilityFor(
                "TOV_HEALTH_CLAIM_GROUNDING"
        )).isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(healthOnly.calls())
                .extracting(call -> call.items().getFirst().ruleCode().name())
                .containsExactly("TOV_HEALTH_CLAIM_GROUNDING");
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
                content(),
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
                null,
                null,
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
                content(),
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
                runtimeForTitle("Скидка 20%")
        );
        EvaluatorBinding service = binding(
                "CHECK_SERVICE",
                "GENERAL",
                2,
                runtimeForTitle("Другой заголовок")
        );

        var selection = selector.select(
                publication(List.of(promo, service)),
                content()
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
                        runtimeForTitle("Другой заголовок")
                ))),
                content()
        );

        assertThat(selection.applicability())
                .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.applicabilityFor("CHECK_SERVICE"))
                .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.expectations()).isEmpty();
        assertThat(selection.calls()).isEmpty();
    }

    @Test
    void typedRequiredCampaignContextFailsClosedAsNotApplicable() {
        EvaluatorBinding binding = binding(
            "CHECK_SITUATIONAL_FACT",
            "GENERAL",
            7,
            runtimeWithTypedCampaignContext()
        );

        var missing = selector.select(
            publication(List.of(binding)),
            content()
        );
        var incomplete = selector.select(
            publication(List.of(binding)),
            contentWithContext("""
                {
                  "schemaVersion": "push-campaign-context-v2",
                  "audience": {
                    "segments": ["ALL_USERS"],
                    "sourceRef": "audience:v1"
                  }
                }
                """)
        );
        var complete = selector.select(
            publication(List.of(binding)),
            contentWithContext("""
                {
                  "schemaVersion": "push-campaign-context-v2",
                  "facts": [{
                    "factId": "event-date",
                    "statement": "Событие состоится 20 августа",
                    "status": "CONFIRMED",
                    "sourceRef": "campaign-facts:v3"
                  }]
                }
                """)
        );

        assertThat(missing.applicabilityFor("CHECK_SITUATIONAL_FACT"))
            .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(incomplete.applicabilityFor("CHECK_SITUATIONAL_FACT"))
            .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(complete.applicabilityFor("CHECK_SITUATIONAL_FACT"))
            .isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(complete.calls()).hasSize(1);
    }

    @Test
    void untypedRequiredCampaignContextFailsClosedBeforeProviderCall() {
        EvaluatorBinding binding = binding(
            "TOV_CULTURAL_REFERENCE_FREQUENCY",
            "GENERAL",
            9,
            runtimeWithUntypedCampaignContext()
        );

        var selection = selector.select(
            publication(List.of(binding)),
            contentWithContext("""
                {
                  "schemaVersion": "push-campaign-context-v2",
                  "facts": [{
                    "factId": "cultural-push-count",
                    "statement": "Данные кампании не содержат счётчик.",
                    "status": "UNKNOWN",
                    "sourceRef": "campaign-facts:v3"
                  }]
                }
                """)
        );

        assertThat(selection.applicability())
            .isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.applicabilityFor(
            "TOV_CULTURAL_REFERENCE_FREQUENCY"
        )).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.expectations()).isEmpty();
        assertThat(selection.calls()).isEmpty();
    }

    @Test
    void requiredInsightInputsAreNotApplicableForTextOnlyContent() {
        EvaluatorBinding binding = binding(
                "TOV_PERSONALIZATION_GROUNDING",
                "GENERAL",
                8,
                runtimeWithInsight()
        );

        var missing = selector.select(
                publication(List.of(binding)),
                content()
        );
        var available = selector.select(
                publication(List.of(binding)),
                contentWithInsight()
        );
        var datasetWithoutInsight = selector.select(
                publication(List.of(binding)),
                datasetContentWithoutInsight()
        );

        assertThat(missing.applicabilityFor(
                "TOV_PERSONALIZATION_GROUNDING"
        )).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(missing.calls()).isEmpty();
        assertThat(datasetWithoutInsight.applicabilityFor(
                "TOV_PERSONALIZATION_GROUNDING"
        )).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(datasetWithoutInsight.calls()).isEmpty();
        assertThat(available.applicabilityFor(
                "TOV_PERSONALIZATION_GROUNDING"
        )).isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(available.calls()).hasSize(1);
    }

    @Test
    void missingRequiredTitleCannotCreateACallEvenWhenDescriptionHasEvidence() {
        var selection = selector.select(publication(List.of(binding("CHECK_TITLE", "GENERAL", 1))),
            new SemanticContentItem("row-1", "d".repeat(64), " \t", "Описание", List.of(), List.of()));

        assertThat(selection.applicabilityFor("CHECK_TITLE")).isEqualTo(EvaluationApplicability.NOT_APPLICABLE);
        assertThat(selection.expectations()).isEmpty();
        assertThat(selection.calls()).isEmpty();
    }

    @Test
    void applicableOptionalInputsWithoutEvidenceCannotCreateACall() {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        RuntimeConfiguration optionalContext = new RuntimeConfiguration(
            defaults.configurationVersion(), defaults.mechanism(),
            List.of(new InputVariable("context", InputSource.CAMPAIGN_CONTEXT, false)),
            defaults.output(), defaults.failureAction(),
            null,
            null
        );
        var selection = selector.select(publication(List.of(binding("CHECK_CONTEXT", "GENERAL", 1, optionalContext))),
            new SemanticContentItem("row-1", "d".repeat(64), "", "", List.of(), List.of(), "Факты"));

        assertThat(selection.applicabilityFor("CHECK_CONTEXT")).isEqualTo(EvaluationApplicability.APPLICABLE);
        assertThat(selection.expectations()).singleElement().satisfies(expectation ->
            assertThat(expectation.callable()).isFalse());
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
                FailureAction.MARK_FAILED,
                null,
                null
        );
    }

    private static RuntimeConfiguration runtimeForTitle(String value) {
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
                                "title",
                                ApplicabilityOperator.EQUALS,
                                List.of(value)
                        ))
                )
        );
    }

    private static RuntimeConfiguration runtimeWithMatchedReference(
            UUID versionId
    ) {
        return runtimeWithMatchedReference(
                "brand_dictionary",
                ReferenceType.BRAND_DICTIONARY,
                versionId
        );
    }

    private static RuntimeConfiguration runtimeWithMatchedReference(
            String referenceName,
            ReferenceType referenceType,
            UUID versionId
    ) {
        RuntimeConfiguration defaults = runtimeWithReference(
                referenceName,
                referenceType,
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
                                referenceName,
                                ApplicabilityOperator.MATCHED,
                                List.of()
                        ))
                )
        );
    }

    private static RuntimeConfiguration runtimeWithProjectedMatchedReference(
        UUID versionId,
        ReferenceMatchProjection projection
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
                ApplicabilityPolicy.PROJECTED_MATCH_VERSION,
                List.of(
                    new ApplicabilityCondition(
                        "brand_dictionary",
                        ApplicabilityOperator.PRESENT,
                        List.of()
                    ),
                    new ApplicabilityCondition(
                        "brand_dictionary",
                        ApplicabilityOperator.MATCHED,
                        List.of(),
                        projection
                    )
                )
            )
        );
    }

    private static RuntimeConfiguration runtimeWithPresentReference(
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
                    ApplicabilityOperator.PRESENT,
                    List.of()
                ))
            )
        );
    }

    private static RuntimeConfiguration runtimeWithTypedCampaignContext() {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        return new RuntimeConfiguration(
            defaults.configurationVersion(),
            defaults.mechanism(),
            List.of(
                new InputVariable("title", InputSource.TITLE, true),
                InputVariable.typedCampaignContext(
                    "campaign_context",
                    true,
                    List.of("/facts")
                )
            ),
            defaults.output(),
            defaults.failureAction(),
            null,
            null
        );
    }

    private static RuntimeConfiguration runtimeWithUntypedCampaignContext() {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        return new RuntimeConfiguration(
            defaults.configurationVersion(),
            defaults.mechanism(),
            List.of(
                new InputVariable("title", InputSource.TITLE, true),
                new InputVariable(
                    "campaign_context",
                    InputSource.CAMPAIGN_CONTEXT,
                    true
                )
            ),
            defaults.output(),
            defaults.failureAction(),
            null,
            null
        );
    }

    private static RuntimeConfiguration runtimeWithInsight() {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        return new RuntimeConfiguration(
                defaults.configurationVersion(),
                defaults.mechanism(),
                List.of(
                        new InputVariable("title", InputSource.TITLE, true),
                        new InputVariable(
                                "description",
                                InputSource.DESCRIPTION,
                                true
                        ),
                        new InputVariable(
                                "insight_title",
                                InputSource.INSIGHT_TITLE,
                                true
                        ),
                        new InputVariable(
                                "insight_description",
                                InputSource.INSIGHT_DESCRIPTION,
                                true
                        )
                ),
                defaults.output(),
                defaults.failureAction(),
                null,
                null
        );
    }

    private static EvaluatorReferenceMaterial material(
            ReferenceType type,
            UUID versionId
    ) {
        return new EvaluatorReferenceMaterial(
                type,
                null,
                null,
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
        return matchedMaterial(
                ReferenceType.BRAND_DICTIONARY,
                versionId,
                "Скидка"
        );
    }

    private static EvaluatorReferenceMaterial matchedMaterial(
            ReferenceType type,
            UUID versionId,
            String term
    ) {
        return new EvaluatorReferenceMaterial(
                type,
                null,
                null,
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
                        term,
                        null,
                        null
                ))
        );
    }

    private static SemanticContentItem content() {
        return new SemanticContentItem(
                "row-1",
                "d".repeat(64),
                "Скидка 20%",
                "Закажите продукты сегодня",
                List.of(),
                List.of()
        );
    }

    private static SemanticContentItem contentWithContext(String context) {
        return new SemanticContentItem(
            "row-1",
            "d".repeat(64),
            "Скидка 20%",
            "Закажите продукты сегодня",
            List.of(),
            List.of(),
            context
        );
    }

    private static SemanticContentItem contentWithInsight() {
        return new SemanticContentItem(
                "row-1",
                "d".repeat(64),
                "Скидка 20%",
                "Закажите продукты сегодня",
                List.of(),
                List.of(),
                null,
                "Кофейный интерес",
                "Покупал кофе один раз"
        );
    }

    private static SemanticContentItem datasetContentWithoutInsight() {
        return new SemanticContentItem(
                "row-1",
                "d".repeat(64),
                "Скидка 20%",
                "Закажите продукты сегодня",
                List.of(),
                List.of(),
                null,
                null,
                null
        );
    }

}
