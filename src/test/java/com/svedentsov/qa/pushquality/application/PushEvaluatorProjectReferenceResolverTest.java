package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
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
    void loadsOnlyTheExactPublishedVersionAndBoundsVisibleMatches() {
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
                content("Brand0 Brand1 Brand2 Brand3 Brand4")
        ).block();

        assertThat(resolved).isNotNull();
        var material = resolved.materials().get(
                new PushEvaluatorProjectReferenceResolver.ReferenceKey(
                        ReferenceType.BRAND_DICTIONARY,
                        VERSION_ID
                )
        );
        assertThat(material.sourceEntryCount()).isEqualTo(5);
        assertThat(material.matchedEntryCount()).isEqualTo(5);
        assertThat(material.entries()).hasSize(4);
        assertThat(material.truncated()).isTrue();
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
        RuntimeConfiguration runtime = new RuntimeConfiguration(
                RuntimeConfiguration.VERSION,
                ExecutionMechanism.LLM,
                inputs,
                new OutputConfiguration(
                        "configurable-evaluator-v1",
                        Set.of("COMPLIANT", "VIOLATION"),
                        true
                ),
                FailureAction.MARK_FAILED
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
                "ru-RU",
                "PROMO",
                "platform-v1",
                title,
                "Description",
                List.of(),
                List.of()
        );
    }
}
