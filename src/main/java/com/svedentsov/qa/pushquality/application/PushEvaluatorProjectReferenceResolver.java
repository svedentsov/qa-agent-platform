package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
        .DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
        .PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
        .VersionStatus;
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
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Resolves only the exact published project dictionaries explicitly pinned by
 * evaluator input variables. There is deliberately no central, current or
 * latest-version fallback.
 */
@Component
public final class PushEvaluatorProjectReferenceResolver {

    private final PushProjectDictionaryPort dictionaries;

    public PushEvaluatorProjectReferenceResolver(
            PushProjectDictionaryPort dictionaries
    ) {
        this.dictionaries = Objects.requireNonNull(
                dictionaries,
                "dictionaries"
        );
    }

    public Mono<ResolvedReferences> resolve(
            UUID projectId,
            Publication publication,
            SemanticContentItem content
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        Publication exactPublication = Objects.requireNonNull(
                publication,
                "publication"
        );
        SemanticContentItem exactContent = Objects.requireNonNull(
                content,
                "content"
        );
        if (!project.equals(exactPublication.projectId())) {
            return Mono.error(new IllegalArgumentException(
                    "Evaluator publication belongs to another project"
            ));
        }
        List<ReferenceKey> requested = exactPublication.bindings().stream()
                .filter(binding -> binding.taskType()
                        == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE)
                .flatMap(binding -> binding.executionConfiguration().inputs()
                        .stream())
                .filter(input -> input.source()
                        == InputSource.PROJECT_REFERENCE)
                .map(ReferenceKey::from)
                .distinct()
                .toList();
        String searchable = normalized(
                exactContent.title() + '\n' + exactContent.description()
        );
        return Flux.fromIterable(requested)
                .concatMap(key -> dictionaries.findPublished(
                                project,
                                key.type(),
                                key.versionId()
                        )
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                "Exact published project dictionary is missing"
                        )))
                        .map(version -> Map.entry(
                                key,
                                material(project, key, version, searchable)
                        )))
                .collect(
                        LinkedHashMap<ReferenceKey,
                                EvaluatorReferenceMaterial>::new,
                        (values, entry) -> values.put(
                                entry.getKey(),
                                entry.getValue()
                        )
                )
                .map(ResolvedReferences::new);
    }

    private static EvaluatorReferenceMaterial material(
            UUID projectId,
            ReferenceKey key,
            PublishedProjectDictionaryVersion version,
            String searchable
    ) {
        if (!version.projectId().equals(projectId)
                || !version.id().equals(key.versionId())
                || version.type() != key.type()
                || version.status() != VersionStatus.PUBLISHED) {
            throw new IllegalStateException(
                    "Exact published project dictionary does not match input"
            );
        }
        List<DictionaryEntry> matches = version.entries().stream()
                .sorted(Comparator.comparing(
                                (DictionaryEntry entry) -> normalized(
                                        entry.term()
                                ))
                        .thenComparing(entry -> entry.entryId().toString()))
                .filter(entry -> matches(searchable, entry))
                .toList();
        List<DictionaryEntry> visible = matches.stream()
                .limit(EvaluatorReferenceMaterial.MAX_VISIBLE_ENTRIES)
                .toList();
        return new EvaluatorReferenceMaterial(
                version.type(),
                EvaluatorReferenceSource.PROJECT,
                version.id().toString(),
                version.contentDigest(),
                EvaluatorReferenceContentState.AVAILABLE,
                version.entries().size(),
                matches.size(),
                matches.size() > visible.size(),
                visible
        );
    }

    private static boolean matches(
            String searchable,
            DictionaryEntry entry
    ) {
        return searchable.contains(normalized(entry.term()))
                || entry.value() != null
                && searchable.contains(normalized(entry.value()));
    }

    private static String normalized(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
    }

    public record ReferenceKey(
            ReferenceType type,
            UUID versionId
    ) {

        public ReferenceKey {
            type = Objects.requireNonNull(type, "type");
            versionId = Objects.requireNonNull(versionId, "versionId");
            if (!PushProjectDictionaryContracts.isDictionaryType(type)) {
                throw new IllegalArgumentException(
                        "Evaluator project reference type is invalid"
                );
            }
        }

        static ReferenceKey from(InputVariable input) {
            return new ReferenceKey(
                    input.referenceType(),
                    input.referenceVersionId()
            );
        }
    }

    public record ResolvedReferences(
            Map<ReferenceKey, EvaluatorReferenceMaterial> materials
    ) {

        public ResolvedReferences {
            materials = Map.copyOf(Objects.requireNonNull(
                    materials,
                    "materials"
            ));
            if (materials.entrySet().stream().anyMatch(entry ->
                    entry.getKey() == null
                            || entry.getValue() == null
                            || entry.getValue().source()
                            != EvaluatorReferenceSource.PROJECT
                            || entry.getValue().type()
                            != entry.getKey().type()
                            || !entry.getValue().versionRef().equals(
                            entry.getKey().versionId().toString()
                    ))) {
                throw new IllegalArgumentException(
                        "Resolved evaluator project references are invalid"
                );
            }
        }

        public static ResolvedReferences empty() {
            return new ResolvedReferences(Map.of());
        }

        public List<EvaluatorReferenceMaterial> forConfiguration(
                RuntimeConfiguration configuration
        ) {
            return Objects.requireNonNull(configuration, "configuration")
                    .inputs().stream()
                    .filter(input -> input.source()
                            == InputSource.PROJECT_REFERENCE)
                    .map(ReferenceKey::from)
                    .distinct()
                    .map(key -> {
                        EvaluatorReferenceMaterial material = materials.get(
                                key
                        );
                        if (material == null) {
                            throw new IllegalStateException(
                                    "Exact evaluator project reference was not resolved"
                            );
                        }
                        return material;
                    })
                    .toList();
        }
    }
}
