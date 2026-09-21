package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityPolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.VersionStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushEvaluatorProfileBindingResolverTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000002"
    );
    private static final UUID REFERENCE_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000003"
    );
    private static final String CODE = "TOV_FRIENDLY_TONE";

    @Test
    void resolvesOnlyTheExactGlobalVersionPinnedByTheProfile() {
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            numericRuntime(),
            Set.of()
        );

        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(request(Map.of()))
            ))
            .assertNext(bindings -> {
                assertThat(bindings).hasSize(1);
                var binding = bindings.getFirst();
                assertThat(binding.evaluatorCode()).isEqualTo(CODE);
                assertThat(binding.evaluatorVersionId())
                    .isEqualTo(VERSION_ID);
                assertThat(binding.evaluatorVersion()).isEqualTo(22);
                assertThat(binding.promptVersion()).isEqualTo(
                    "global-evaluator-version:" + VERSION_ID + ":22"
                );
                assertThat(binding.executionConfiguration())
                    .isEqualTo(numericRuntime());
                assertThat(binding.definitionDigest())
                    .matches("[0-9a-f]{64}");
            })
            .verifyComplete();

        verify(fixture.evaluators).findVersion(CODE, VERSION_ID);
        verifyNoInteractions(fixture.dictionaries);
    }

    @Test
    void rejectsInactiveGlobalDefinition() {
        Fixture fixture = fixture(
            LifecycleState.DRAFT,
            numericRuntime(),
            Set.of()
        );

        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(request(Map.of()))
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PROFILE_EVALUATOR_EVALUATOR_DEFINITION_NOT_FOUND"
            ))
            .verify();
        verifyNoInteractions(fixture.dictionaries);
    }

    @Test
    void doesNotFallBackWhenExactGlobalVersionIsMissing() {
        PushGlobalEvaluatorPort evaluators = mock(
            PushGlobalEvaluatorPort.class
        );
        PushProjectDictionaryPort dictionaries = mock(
            PushProjectDictionaryPort.class
        );
        when(evaluators.findVersion(CODE, VERSION_ID))
            .thenReturn(Mono.empty());
        var resolver = new PushEvaluatorProfileBindingResolver(
            evaluators,
            dictionaries
        );

        StepVerifier.create(resolver.resolveRequested(
                PROJECT_ID,
                List.of(request(Map.of()))
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_EVALUATOR_EVALUATOR_VERSION_REQUIRED"
            ))
            .verify();
        verifyNoInteractions(dictionaries);
    }

    @Test
    void validatesAndEmbedsExactProjectReferenceFromProfileBinding() {
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            numericRuntime(),
            Set.of(ReferenceType.PRODUCT_CATALOG)
        );
        PublishedProjectDictionaryVersion reference = mock(
            PublishedProjectDictionaryVersion.class
        );
        when(reference.projectId()).thenReturn(PROJECT_ID);
        when(reference.id()).thenReturn(REFERENCE_ID);
        when(reference.type()).thenReturn(ReferenceType.PRODUCT_CATALOG);
        when(reference.status()).thenReturn(VersionStatus.PUBLISHED);
        when(fixture.dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.PRODUCT_CATALOG,
            REFERENCE_ID
        )).thenReturn(Mono.just(reference));

        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(request(Map.of(
                    ReferenceType.PRODUCT_CATALOG,
                    REFERENCE_ID
                )))
            ))
            .assertNext(bindings -> {
                RuntimeConfiguration bound = bindings.getFirst()
                    .executionConfiguration();
                assertThat(bound.inputs()).anySatisfy(input -> {
                    assertThat(input.name())
                        .isEqualTo("reference_product_catalog");
                    assertThat(input.referenceVersionId())
                        .isEqualTo(REFERENCE_ID);
                });
                assertThat(bound.applicabilityPolicy()).isNull();
            })
            .verifyComplete();
    }

    @Test
    void resolvesDeferredReferenceMatchPolicyAfterProfileBinding() {
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            numericRuntimeWithDeferredReferenceMatch(),
            Set.of(ReferenceType.PRODUCT_CATALOG)
        );
        PublishedProjectDictionaryVersion reference = mock(
            PublishedProjectDictionaryVersion.class
        );
        when(reference.projectId()).thenReturn(PROJECT_ID);
        when(reference.id()).thenReturn(REFERENCE_ID);
        when(reference.type()).thenReturn(ReferenceType.PRODUCT_CATALOG);
        when(reference.status()).thenReturn(VersionStatus.PUBLISHED);
        when(fixture.dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.PRODUCT_CATALOG,
            REFERENCE_ID
        )).thenReturn(Mono.just(reference));

        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(request(Map.of(
                    ReferenceType.PRODUCT_CATALOG,
                    REFERENCE_ID
                )))
            ))
            .assertNext(bindings -> {
                RuntimeConfiguration bound = bindings.getFirst()
                    .executionConfiguration();
                assertThat(bound.applicabilityPolicy().conditions())
                    .singleElement()
                    .satisfies(condition -> {
                        assertThat(condition.inputName()).isEqualTo(
                            "reference_product_catalog"
                        );
                        assertThat(condition.operator()).isEqualTo(
                            ApplicabilityOperator.MATCHED
                        );
                    });
                assertThat(bound.inputs()).anySatisfy(input ->
                    assertThat(input.name()).isEqualTo(
                        "reference_product_catalog"
                    )
                );
            })
            .verifyComplete();
    }

    @Test
    void rejectsProjectedEntryTermMissingFromExactDictionaryVersion() {
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            numericRuntimeWithProjectedReferenceMatch(
                "HEALTH_CLAIM_WORDING"
            ),
            Set.of(ReferenceType.PRODUCT_CATALOG)
        );
        when(fixture.dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.PRODUCT_CATALOG,
            REFERENCE_ID
        )).thenReturn(Mono.just(publishedReference(List.of(
            dictionaryEntry(
                "e1300000-0000-4000-8000-000000000411",
                "DELIVERY_MINIMUM_WORDING"
            )
        ))));

        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(request(Map.of(
                    ReferenceType.PRODUCT_CATALOG,
                    REFERENCE_ID
                )))
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_EVALUATOR_REFERENCE_MATCH_PROJECTION_INVALID"
            ))
            .verify();
    }

    @Test
    void allowsProjectedEntryOutsideFixedPromptSelection() {
        UUID healthEntryId = UUID.fromString(
            "e1300000-0000-4000-8000-000000000412"
        );
        UUID deliveryEntryId = UUID.fromString(
            "e1300000-0000-4000-8000-000000000413"
        );
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            numericRuntimeWithProjectedReferenceMatch(
                "HEALTH_CLAIM_WORDING"
            ),
            Set.of(ReferenceType.PRODUCT_CATALOG)
        );
        when(fixture.dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.PRODUCT_CATALOG,
            REFERENCE_ID
        )).thenReturn(Mono.just(publishedReference(List.of(
            new DictionaryEntry(
                healthEntryId,
                "HEALTH_CLAIM_WORDING",
                "укрепляет иммунитет",
                null
            ),
            new DictionaryEntry(
                deliveryEntryId,
                "DELIVERY_MINIMUM_WORDING",
                "доставка от 15 минут",
                null
            )
        ))));
        var requested = new PushEvaluatorProfileBindingResolver
            .RequestedBinding(
            CODE,
            VERSION_ID,
            Map.of(),
            Map.of(ReferenceType.PRODUCT_CATALOG, REFERENCE_ID),
            Map.of(
                ReferenceType.PRODUCT_CATALOG,
                List.of(deliveryEntryId)
            )
        );

        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(requested)
            ))
            .assertNext(bindings -> assertThat(bindings.getFirst()
                .executionConfiguration().inputs()).anySatisfy(input -> {
                    assertThat(input.referenceEntryIds())
                        .containsExactly(deliveryEntryId);
                }))
            .verifyComplete();
    }

    @Test
    void embedsExactReferenceEntrySelectionIntoPublishedRuntime() {
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            numericRuntime(),
            Set.of(ReferenceType.PRODUCT_CATALOG)
        );
        UUID entryId = UUID.fromString(
            "e1300000-0000-4000-8000-000000000401"
        );
        PublishedProjectDictionaryVersion reference = mock(
            PublishedProjectDictionaryVersion.class
        );
        when(reference.projectId()).thenReturn(PROJECT_ID);
        when(reference.id()).thenReturn(REFERENCE_ID);
        when(reference.type()).thenReturn(ReferenceType.PRODUCT_CATALOG);
        when(reference.status()).thenReturn(VersionStatus.PUBLISHED);
        when(fixture.dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.PRODUCT_CATALOG,
            REFERENCE_ID
        )).thenReturn(Mono.just(reference));

        var requested = new PushEvaluatorProfileBindingResolver
            .RequestedBinding(
            CODE,
            VERSION_ID,
            Map.of(),
            Map.of(ReferenceType.PRODUCT_CATALOG, REFERENCE_ID),
            Map.of(ReferenceType.PRODUCT_CATALOG, List.of(entryId))
        );
        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(requested)
            ))
            .assertNext(bindings -> assertThat(bindings.getFirst()
                .executionConfiguration().inputs()).anySatisfy(input -> {
                    assertThat(input.referenceVersionId())
                        .isEqualTo(REFERENCE_ID);
                    assertThat(input.referenceEntryIds())
                        .containsExactly(entryId);
                }))
            .verifyComplete();
    }

    @Test
    void rejectsCategoricalLlmVersionForNewProfile() {
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            RuntimeConfiguration.DEFAULT_LLM,
            Set.of()
        );

        StepVerifier.create(fixture.resolver.resolveRequested(
                PROJECT_ID,
                List.of(request(Map.of()))
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_EVALUATOR_NUMERIC_V2_REQUIRED"
            ))
            .verify();
    }

    @Test
    void rejectsProfileOwnedVariableOverrides() {
        assertThatThrownBy(() -> new PushEvaluatorProfileBindingResolver
            .RequestedBinding(CODE, VERSION_ID, Map.of("locale", "ru")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Evaluator variables belong to the evaluator version");
    }

    private static Fixture fixture(
        LifecycleState lifecycle,
        RuntimeConfiguration runtime,
        Set<ReferenceType> requiredReferences
    ) {
        PushGlobalEvaluatorPort evaluators = mock(
            PushGlobalEvaluatorPort.class
        );
        PushProjectDictionaryPort dictionaries = mock(
            PushProjectDictionaryPort.class
        );
        StoredGlobalEvaluatorDefinition definition = mock(
            StoredGlobalEvaluatorDefinition.class
        );
        when(definition.evaluatorCode()).thenReturn(CODE);
        when(definition.familyCode()).thenReturn("TONE_OF_VOICE");
        when(definition.lifecycleState()).thenReturn(lifecycle);
        when(definition.definitionRevision()).thenReturn(7L);
        GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
        when(content.requiredReferenceTypes()).thenReturn(requiredReferences);
        StoredGlobalEvaluatorVersion version = mock(StoredGlobalEvaluatorVersion.class);
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(VERSION_ID);
        when(version.version()).thenReturn(22);
        when(version.promptDigest()).thenReturn("a".repeat(64));
        when(version.runtimeConfiguration()).thenReturn(runtime);
        when(version.content()).thenReturn(content);
        when(evaluators.findVersion(CODE, VERSION_ID))
            .thenReturn(Mono.just(version));
        return new Fixture(
            evaluators,
            dictionaries,
            new PushEvaluatorProfileBindingResolver(evaluators, dictionaries)
        );
    }

    static RuntimeConfiguration numericRuntime() {
        ScoreScale scale = new ScoreScale(
            ScoreScale.CURRENT_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            ScoreScaleMode.CONTINUOUS,
            List.of(),
            List.of(
                new ScoreAnchor(BigDecimal.ZERO, "Low", "Not met"),
                new ScoreAnchor(new BigDecimal("0.5"), "Partial", "Partial"),
                new ScoreAnchor(BigDecimal.ONE, "High", "Met")
            )
        );
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                false,
                scale
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
    }

    private static RuntimeConfiguration
    numericRuntimeWithDeferredReferenceMatch() {
        RuntimeConfiguration runtime = numericRuntime();
        return new RuntimeConfiguration(
            runtime.configurationVersion(),
            runtime.mechanism(),
            runtime.inputs(),
            runtime.output(),
            runtime.failureAction(),
            new ApplicabilityPolicy(
                ApplicabilityPolicy.VERSION,
                List.of(new ApplicabilityCondition(
                    InputVariable.projectReferenceBindingName(
                        ReferenceType.PRODUCT_CATALOG
                    ),
                    ApplicabilityOperator.MATCHED,
                    List.of()
                ))
            )
        );
    }

    private static RuntimeConfiguration
    numericRuntimeWithProjectedReferenceMatch(String entryTerm) {
        RuntimeConfiguration runtime = numericRuntime();
        return new RuntimeConfiguration(
            runtime.configurationVersion(),
            runtime.mechanism(),
            runtime.inputs(),
            runtime.output(),
            runtime.failureAction(),
            new ApplicabilityPolicy(
                ApplicabilityPolicy.PROJECTED_MATCH_VERSION,
                List.of(new ApplicabilityCondition(
                    InputVariable.projectReferenceBindingName(
                        ReferenceType.PRODUCT_CATALOG
                    ),
                    ApplicabilityOperator.MATCHED,
                    List.of(),
                    new ReferenceMatchProjection(
                        ReferenceMatchProjection.VERSION,
                        List.of(entryTerm),
                        List.of(ReferenceMatchField.VALUE)
                    )
                ))
            )
        );
    }

    private static PublishedProjectDictionaryVersion publishedReference(
        List<DictionaryEntry> entries
    ) {
        return new PublishedProjectDictionaryVersion(
            REFERENCE_ID,
            PROJECT_ID,
            ReferenceType.PRODUCT_CATALOG,
            "Каталог продуктов",
            "Канонические названия и сведения о продуктах.",
            1,
            VersionStatus.PUBLISHED,
            entries,
            "b".repeat(64),
            "contract-test",
            Instant.parse("2026-08-29T00:00:00Z")
        );
    }

    private static DictionaryEntry dictionaryEntry(
        String entryId,
        String term
    ) {
        return new DictionaryEntry(
            UUID.fromString(entryId),
            term,
            term.toLowerCase(java.util.Locale.ROOT),
            null
        );
    }

    private static PushEvaluatorProfileBindingResolver.RequestedBinding request(
        Map<ReferenceType, UUID> references
    ) {
        return new PushEvaluatorProfileBindingResolver.RequestedBinding(
            CODE,
            VERSION_ID,
            Map.of(),
            references
        );
    }

    private static void assertFailure(
        Throwable error,
        PushQualityFailure.FailureKind kind,
        String message
    ) {
        assertThat(error).isInstanceOf(PushQualityFailure.class);
        PushQualityFailure failure = (PushQualityFailure) error;
        assertThat(failure.kind()).isEqualTo(kind);
        assertThat(failure).hasMessage(message);
    }

    private record Fixture(
        PushGlobalEvaluatorPort evaluators,
        PushProjectDictionaryPort dictionaries,
        PushEvaluatorProfileBindingResolver resolver
    ) {
    }
}
