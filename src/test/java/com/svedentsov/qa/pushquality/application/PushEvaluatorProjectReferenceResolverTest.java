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
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
        .DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
        .PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
        .VersionStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorProjectReferenceResolverTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000002"
    );
    private static final UUID LEGAL_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000003"
    );
    private static final UUID PRODUCT_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000004"
    );
    private final PushProjectDictionaryPort dictionaries = mock(
            PushProjectDictionaryPort.class
    );
    private final PushEvaluatorProjectReferenceResolver resolver =
            new PushEvaluatorProjectReferenceResolver(dictionaries);

    @Test
    void loadsTheCompleteExactPublishedVersionWithoutPromptTruncation() {
        List<DictionaryEntry> entries = IntStream.range(0, 5)
                .mapToObj(index -> new DictionaryEntry(
                        UUID.nameUUIDFromBytes(("entry-" + index).getBytes(
                                java.nio.charset.StandardCharsets.UTF_8
                        )),
                        "Brand" + index,
                        null,
                        null
                ))
                .toList();
        when(dictionaries.findPublished(
                PROJECT_ID,
                ReferenceType.BRAND_DICTIONARY,
                VERSION_ID
        )).thenReturn(Mono.just(version(entries)));

        var resolved = resolver.resolve(
                PROJECT_ID,
                publication(),
                content("Сообщение не обязано содержать термины справочника")
        ).block();

        assertThat(resolved).isNotNull();
        var material = resolved.materials().get(
                new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                        ReferenceType.BRAND_DICTIONARY,
                        VERSION_ID
                )
        );
        assertThat(material.sourceEntryCount()).isEqualTo(5);
        assertThat(material.displayName()).isEqualTo("Тестовый справочник");
        assertThat(material.description())
            .isEqualTo("Описание тестового справочника.");
        assertThat(material.matchedEntryCount()).isEqualTo(5);
        assertThat(material.entries()).hasSize(5);
        assertThat(material.entries())
            .extracting(DictionaryEntry::term)
            .containsExactly("Brand0", "Brand1", "Brand2", "Brand3", "Brand4");
        assertThat(material.truncated()).isFalse();
        assertThat(material.versionRef()).isEqualTo(VERSION_ID.toString());
        verify(dictionaries).findPublished(
                PROJECT_ID,
                ReferenceType.BRAND_DICTIONARY,
                VERSION_ID
        );
        verify(dictionaries, never()).findLatestPublished(
                PROJECT_ID,
                ReferenceType.BRAND_DICTIONARY
        );
        verify(dictionaries, never()).listPublished(
                PROJECT_ID,
                ReferenceType.BRAND_DICTIONARY
        );
    }

    @Test
    void missingExactPublishedVersionIsExplicitlyUnavailableWithoutFallback() {
        when(dictionaries.findPublished(
                PROJECT_ID,
                ReferenceType.BRAND_DICTIONARY,
                VERSION_ID
        )).thenReturn(Mono.empty());

        var resolved = resolver.resolve(
                PROJECT_ID,
                publication(),
                content("Brand0")
        ).block();

        assertThat(resolved).isNotNull();
        assertThat(resolved.materials().values()).singleElement()
                .satisfies(material -> {
                    assertThat(material.contentState()).isEqualTo(
                            com.svedentsov.qa.pushquality.domain
                                    .PushSemanticPromptContracts
                                    .EvaluatorReferenceContentState.UNAVAILABLE
                    );
                    assertThat(material.matchedEntryCount()).isZero();
                    assertThat(material.entries()).isEmpty();
                });

        verify(dictionaries, never()).findLatestPublished(
                PROJECT_ID,
                ReferenceType.BRAND_DICTIONARY
        );
    }

    @Test
    void resolvesExactLegalAndProductCatalogVersionsIndependently() {
        when(dictionaries.findPublished(
                PROJECT_ID,
                ReferenceType.LEGAL_REFERENCE,
                LEGAL_VERSION_ID
        )).thenReturn(Mono.just(version(
                LEGAL_VERSION_ID,
                ReferenceType.LEGAL_REFERENCE,
                List.of(new DictionaryEntry(
                        UUID.randomUUID(),
                        "law",
                        "allowed wording",
                        null
                ))
        )));
        when(dictionaries.findPublished(
                PROJECT_ID,
                ReferenceType.PRODUCT_CATALOG,
                PRODUCT_VERSION_ID
        )).thenReturn(Mono.just(version(
                PRODUCT_VERSION_ID,
                ReferenceType.PRODUCT_CATALOG,
                List.of(new DictionaryEntry(
                        UUID.randomUUID(),
                        "sku",
                        "Product name",
                        null
                ))
        )));

        var resolved = resolver.resolve(
                PROJECT_ID,
                publication(List.of(
                        new InputVariable(
                                "legal_reference",
                                InputSource.PROJECT_REFERENCE,
                                true,
                                ReferenceType.LEGAL_REFERENCE,
                                LEGAL_VERSION_ID
                        ),
                        new InputVariable(
                                "product_catalog",
                                InputSource.PROJECT_REFERENCE,
                                true,
                                ReferenceType.PRODUCT_CATALOG,
                                PRODUCT_VERSION_ID
                        )
                )),
                content("law sku")
        ).block();

        assertThat(resolved).isNotNull();
        assertThat(resolved.materials()).containsOnlyKeys(
                new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                        ReferenceType.LEGAL_REFERENCE,
                        LEGAL_VERSION_ID
                ),
                new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                        ReferenceType.PRODUCT_CATALOG,
                        PRODUCT_VERSION_ID
                )
        );
        verify(dictionaries, never()).findLatestPublished(
                PROJECT_ID,
                ReferenceType.LEGAL_REFERENCE
        );
        verify(dictionaries, never()).findLatestPublished(
                PROJECT_ID,
                ReferenceType.PRODUCT_CATALOG
        );
    }

    @Test
    void legacyEntryBindingDoesNotHideOtherRowsFromTheModelPrompt() {
        UUID selectedId = UUID.fromString(
            "60000000-0000-0000-0000-000000000001"
        );
        UUID otherId = UUID.fromString(
            "60000000-0000-0000-0000-000000000002"
        );
        when(dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.LEGAL_REFERENCE,
            LEGAL_VERSION_ID
        )).thenReturn(Mono.just(version(
            LEGAL_VERSION_ID,
            ReferenceType.LEGAL_REFERENCE,
            List.of(
                new DictionaryEntry(
                    selectedId,
                    "POLITICAL_NEUTRALITY_POLICY",
                    "Позиция бренда по политической теме запрещена",
                    null
                ),
                new DictionaryEntry(
                    otherId,
                    "UNRELATED_POLICY",
                    "Другая норма",
                    null
                )
            )
        )));

        InputVariable selected = InputVariable.selectedProjectReference(
            "legal_reference",
            true,
            ReferenceType.LEGAL_REFERENCE,
            LEGAL_VERSION_ID,
            List.of(selectedId)
        );
        var resolved = resolver.resolve(
            PROJECT_ID,
            publication(List.of(selected)),
            content("Нейтральный текст без служебного кода")
        ).block();

        assertThat(resolved).isNotNull();
        var material = resolved.materials().get(
            new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                ReferenceType.LEGAL_REFERENCE,
                LEGAL_VERSION_ID,
                List.of(selectedId)
            )
        );
        assertThat(material.contentState()).isEqualTo(
            com.svedentsov.qa.pushquality.domain
                .PushSemanticPromptContracts
                .EvaluatorReferenceContentState.AVAILABLE
        );
        assertThat(material.entries())
            .extracting(DictionaryEntry::entryId)
            .containsExactly(selectedId, otherId);
        assertThat(material.matchedEntryCount()).isEqualTo(2);
        assertThat(material.sourceEntryCount()).isEqualTo(2);
    }

    @Test
    void separatesCompletePromptContentsFromProjectedApplicabilityMatch() {
        UUID deliveryId = UUID.fromString(
            "60000000-0000-0000-0000-000000000003"
        );
        UUID healthId = UUID.fromString(
            "60000000-0000-0000-0000-000000000004"
        );
        List<DictionaryEntry> entries = List.of(
            new DictionaryEntry(
                deliveryId,
                "DELIVERY_MINIMUM_WORDING",
                "доставка от 15 минут",
                null
            ),
            new DictionaryEntry(
                healthId,
                "HEALTH_IMMUNITY_WORDING",
                "поддерживает нормальную работу иммунной системы",
                null
            )
        );
        when(dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.LEGAL_REFERENCE,
            LEGAL_VERSION_ID
        )).thenReturn(Mono.just(version(
            LEGAL_VERSION_ID,
            ReferenceType.LEGAL_REFERENCE,
            entries
        )));

        InputVariable selected = InputVariable.selectedProjectReference(
            "legal_reference",
            true,
            ReferenceType.LEGAL_REFERENCE,
            LEGAL_VERSION_ID,
            List.of(deliveryId)
        );
        ReferenceMatchProjection projection = new ReferenceMatchProjection(
            ReferenceMatchProjection.VERSION,
            List.of("HEALTH_IMMUNITY_WORDING"),
            List.of(ReferenceMatchField.VALUE)
        );
        ApplicabilityPolicy policy = new ApplicabilityPolicy(
            ApplicabilityPolicy.PROJECTED_MATCH_VERSION,
            List.of(
                new ApplicabilityCondition(
                    "legal_reference",
                    ApplicabilityOperator.PRESENT,
                    List.of()
                ),
                new ApplicabilityCondition(
                    "legal_reference",
                    ApplicabilityOperator.MATCHED,
                    List.of(),
                    projection
                )
            )
        );
        var key = new PushEvaluatorProjectReferenceResolver.ReferenceKey(
            ReferenceType.LEGAL_REFERENCE,
            LEGAL_VERSION_ID,
            List.of(deliveryId)
        );
        var applicabilityKey = new PushEvaluatorProjectReferenceResolver
            .ApplicabilityMatchKey(
                key,
                projection
            );

        var deliveryOnly = resolver.resolve(
            PROJECT_ID,
            publication(List.of(selected), policy),
            content("Доставка от 15 минут")
        ).block();
        var healthClaim = resolver.resolve(
            PROJECT_ID,
            publication(List.of(selected), policy),
            content("Витамин Д поддерживает нормальную работу иммунной системы")
        ).block();

        assertThat(deliveryOnly).isNotNull();
        assertThat(deliveryOnly.materials()).containsOnlyKeys(key);
        assertThat(deliveryOnly.applicabilityMatches())
            .containsOnlyKeys(applicabilityKey);
        assertThat(deliveryOnly.materials().get(key).entries())
            .extracting(DictionaryEntry::entryId)
            .containsExactly(deliveryId, healthId);
        assertThat(deliveryOnly.applicabilityMatchPresent(applicabilityKey))
            .isFalse();
        assertThat(healthClaim).isNotNull();
        assertThat(healthClaim.applicabilityMatchPresent(applicabilityKey))
            .isTrue();
        assertThat(healthClaim.materials().get(key).entries())
            .extracting(DictionaryEntry::entryId)
            .containsExactly(deliveryId, healthId);
    }

    @Test
    void missingSelectedEntryMakesExactReferenceUnavailable() {
        UUID missingId = UUID.fromString(
            "60000000-0000-0000-0000-000000000009"
        );
        when(dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.LEGAL_REFERENCE,
            LEGAL_VERSION_ID
        )).thenReturn(Mono.just(version(
            LEGAL_VERSION_ID,
            ReferenceType.LEGAL_REFERENCE,
            List.of(new DictionaryEntry(
                UUID.randomUUID(),
                "POLICY",
                "Норма",
                null
            ))
        )));

        InputVariable selected = InputVariable.selectedProjectReference(
            "legal_reference",
            true,
            ReferenceType.LEGAL_REFERENCE,
            LEGAL_VERSION_ID,
            List.of(missingId)
        );
        var resolved = resolver.resolve(
            PROJECT_ID,
            publication(List.of(selected)),
            content("Текст")
        ).block();

        assertThat(resolved).isNotNull();
        assertThat(resolved.materials().values()).singleElement()
            .satisfies(material -> assertThat(material.contentState())
                .isEqualTo(com.svedentsov.qa.pushquality.domain
                    .PushSemanticPromptContracts
                    .EvaluatorReferenceContentState.UNAVAILABLE));
    }

    private static Publication publication() {
        return publication(List.of(
                new InputVariable("title", InputSource.TITLE, true),
                new InputVariable(
                        "brand_dictionary",
                        InputSource.PROJECT_REFERENCE,
                        true,
                        ReferenceType.BRAND_DICTIONARY,
                        VERSION_ID
                )
        ));
    }

    private static Publication publication(List<InputVariable> inputs) {
        return publication(inputs, null);
    }

    private static Publication publication(
        List<InputVariable> inputs,
        ApplicabilityPolicy applicabilityPolicy
    ) {
        RuntimeConfiguration runtime = new RuntimeConfiguration(
                RuntimeConfiguration.VERSION,
                ExecutionMechanism.LLM,
                inputs,
                new OutputConfiguration(
                        "configurable-evaluator-v1",
                        Set.of("COMPLIANT", "VIOLATION"),
                        true
                ),
                FailureAction.MARK_FAILED,
                applicabilityPolicy
        );
        EvaluatorBinding binding = new EvaluatorBinding(
                "CHECK_BRAND",
                "BRAND_LANGUAGE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString("30000000-0000-0000-0000-000000000003"),
                1,
                "a".repeat(64),
                Map.of(),
                "evaluator-version:brand:1",
                "b".repeat(64),
                runtime
        );
        return new Publication(
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.PUBLICATION_VERSION,
                PROJECT_ID,
                UUID.fromString("40000000-0000-0000-0000-000000000004"),
                1,
                List.of(binding),
                PushEvaluatorExecutionPlan.compileBindings(List.of(binding))
                        .digest(),
                Instant.parse("2026-08-09T00:00:00Z"),
                new com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.RuntimeConfiguration(
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts
                                .RUNTIME_CONFIGURATION_VERSION,
                        UUID.fromString(
                                "50000000-0000-0000-0000-000000000005"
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

    private static PublishedProjectDictionaryVersion version(
            List<DictionaryEntry> entries
    ) {
        return version(
                VERSION_ID,
                ReferenceType.BRAND_DICTIONARY,
                entries
        );
    }

    private static PublishedProjectDictionaryVersion version(
            UUID versionId,
            ReferenceType type,
            List<DictionaryEntry> entries
    ) {
        return new PublishedProjectDictionaryVersion(
                versionId,
                PROJECT_ID,
                type,
                "Тестовый справочник",
                "Описание тестового справочника.",
                3,
                VersionStatus.PUBLISHED,
                entries,
                "c".repeat(64),
                "editor",
                Instant.parse("2026-08-09T00:00:00Z")
        );
    }

    private static SemanticContentItem content(String title) {
        return new SemanticContentItem(
                "row-1",
                "d".repeat(64),
                title,
                "Description",
                List.of(),
                List.of()
        );
    }
}
