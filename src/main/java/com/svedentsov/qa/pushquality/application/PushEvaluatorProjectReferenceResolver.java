package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchEntryScope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.VersionStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.util.*;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.MAX_REFERENCE_ENTRY_SELECTION;

/**
 * Resolves only the exact published project dictionaries explicitly pinned by
 * evaluator input variables. There is deliberately no central, current or
 * latest-version fallback.
 */
@Component
public final class PushEvaluatorProjectReferenceResolver {

    private final PushProjectDictionaryPort dictionaries;

    public PushEvaluatorProjectReferenceResolver(PushProjectDictionaryPort dictionaries) {
        this.dictionaries = Objects.requireNonNull(dictionaries, "dictionaries");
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
        Map<ReferenceKey, Set<ReferenceMatchProjection>> requested =
            new LinkedHashMap<>();
        exactPublication.bindings().stream()
            .filter(binding -> binding.taskType()
                == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE)
            .forEach(binding -> collectRequests(
                binding.executionConfiguration(),
                requested
            ));
        return resolveRequests(project, exactContent, requested);
    }

    /** Authorized callers may resolve one exact binding without reading peers' dictionaries. */
    public Mono<ResolvedReferences> resolve(
        UUID projectId, Publication publication, String evaluatorCode, SemanticContentItem content
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        Publication exact = Objects.requireNonNull(publication, "publication");
        if (!project.equals(exact.projectId())) {
            return Mono.error(new IllegalArgumentException("Evaluator publication belongs to another project"));
        }
        var binding = exact.bindings().stream()
            .filter(value -> value.evaluatorCode().equals(evaluatorCode)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Evaluator is not part of publication"));
        Map<ReferenceKey, Set<ReferenceMatchProjection>> requested = new LinkedHashMap<>();
        collectRequests(binding.executionConfiguration(), requested);
        return resolveRequests(project, Objects.requireNonNull(content, "content"), requested);
    }

    private Mono<ResolvedReferences> resolveRequests(
        UUID project, SemanticContentItem exactContent,
        Map<ReferenceKey, Set<ReferenceMatchProjection>> requested
    ) {
        String searchable = normalized(
            exactContent.title() + '\n' + exactContent.description()
        );
        return Flux.fromIterable(requested.entrySet())
            .concatMap(request -> dictionaries.findPublished(
                    project,
                    request.getKey().type(),
                    request.getKey().versionId()
                )
                .map(version -> Map.entry(request.getKey(), material(
                    project,
                    request.getKey(),
                    version,
                    searchable,
                    request.getValue()
                )))
                .switchIfEmpty(Mono.just(Map.entry(
                    request.getKey(),
                    unavailableResolution(
                        request.getKey(),
                        request.getValue()
                    )
                ))))
            .collectList()
            .map(entries -> {
                Map<ReferenceKey, EvaluatorReferenceMaterial> materials =
                    new LinkedHashMap<>();
                Map<ApplicabilityMatchKey, Boolean> applicabilityMatches =
                    new LinkedHashMap<>();
                entries.forEach(entry -> {
                    materials.put(
                        entry.getKey(),
                        entry.getValue().material()
                    );
                    entry.getValue().applicabilityMatches().forEach(
                        (projection, present) -> applicabilityMatches.put(
                            new ApplicabilityMatchKey(
                                entry.getKey(),
                                projection
                            ),
                            present
                        )
                    );
                });
                return new ResolvedReferences(
                    materials,
                    applicabilityMatches
                );
            });
    }

    /** Exact diagnostic/runtime material; no profile identity is manufactured. */
    public Mono<ResolvedReferences> resolveMaterial(
        UUID projectId, PushEvaluatorExecutionMaterial material, SemanticContentItem content
    ) {
        return Mono.defer(() -> resolveRequests(Objects.requireNonNull(projectId),
            Objects.requireNonNull(content), materialRequests(projectId, material)));
    }

    public Mono<List<ReferenceDependency>> resolveMaterialManifest(
        UUID projectId, PushEvaluatorExecutionMaterial material
    ) {
        return Mono.defer(() -> resolveManifestRequests(Objects.requireNonNull(projectId),
            materialRequests(projectId, material)));
    }

    private static Map<ReferenceKey, Set<ReferenceMatchProjection>> materialRequests(
        UUID projectId, PushEvaluatorExecutionMaterial material
    ) {
        var required = Objects.requireNonNull(material, "material");
        if (!Objects.requireNonNull(projectId, "projectId").equals(required.projectId())) {
            throw new IllegalArgumentException("Evaluator material belongs to another project");
        }
        Map<ReferenceKey, Set<ReferenceMatchProjection>> requested = new LinkedHashMap<>();
        required.bindings().forEach(binding -> collectRequests(binding.executionConfiguration(), requested));
        return requested;
    }

    /**
     * Source-free dependency projection. Uses the same exact-version, selected-entry
     * and applicability-projection validation as dispatch, but never computes a
     * match for an invented source row and never exposes dictionary contents.
     */
    public Mono<List<ReferenceDependency>> resolveManifest(
        UUID projectId,
        Publication publication,
        String evaluatorCode
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        Publication exact = Objects.requireNonNull(publication, "publication");
        if (!project.equals(exact.projectId())) {
            return Mono.error(new IllegalArgumentException("Evaluator publication belongs to another project"));
        }
        var binding = exact.bindings().stream()
            .filter(value -> value.evaluatorCode().equals(evaluatorCode)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Evaluator is not part of publication"));
        Map<ReferenceKey, Set<ReferenceMatchProjection>> requested = new LinkedHashMap<>();
        collectRequests(binding.executionConfiguration(), requested);
        return resolveManifestRequests(project, requested);
    }

    private Mono<List<ReferenceDependency>> resolveManifestRequests(
        UUID project, Map<ReferenceKey, Set<ReferenceMatchProjection>> requested
    ) {
        return Flux.fromIterable(requested.entrySet())
            .concatMap(request -> dictionaries.findPublished(project, request.getKey().type(), request.getKey().versionId())
                .map(version -> {
                    var resolved = material(project, request.getKey(), version, null, request.getValue()).material();
                    return resolved.contentState() == EvaluatorReferenceContentState.AVAILABLE
                        ? new ReferenceDependency(request.getKey(), resolved.contentState(), resolved.referenceDigest(),
                            resolved.sourceEntryCount(), resolved.entries().size(), "AVAILABLE")
                        : ReferenceDependency.unavailable(request.getKey(), "REFERENCE_SELECTION_UNAVAILABLE");
                })
                .switchIfEmpty(Mono.just(ReferenceDependency.unavailable(request.getKey(), "REFERENCE_VERSION_UNAVAILABLE")))
                .onErrorReturn(ReferenceDependency.unavailable(request.getKey(), "REFERENCE_READ_UNAVAILABLE")))
            .collectList();
    }

    public record ReferenceDependency(
        ReferenceKey reference,
        EvaluatorReferenceContentState state,
        String contentDigest,
        Integer sourceEntryCount,
        Integer selectedEntryCount,
        String reasonCode
    ) {
        public ReferenceDependency {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(reasonCode, "reasonCode");
            if (state == EvaluatorReferenceContentState.AVAILABLE) {
                if (contentDigest == null || !contentDigest.matches("[a-f0-9]{64}")
                    || sourceEntryCount == null || selectedEntryCount == null
                    || selectedEntryCount < 0 || sourceEntryCount < selectedEntryCount) {
                    throw new IllegalArgumentException("Available reference dependency must be complete");
                }
            } else if (contentDigest != null || sourceEntryCount != null || selectedEntryCount != null) {
                throw new IllegalArgumentException("Unavailable reference dependency cannot invent content identity");
            }
        }

        static ReferenceDependency unavailable(ReferenceKey key, String reason) {
            return new ReferenceDependency(key, EvaluatorReferenceContentState.UNAVAILABLE, null, null, null, reason);
        }
    }

    private static void collectRequests(
        RuntimeConfiguration configuration,
        Map<ReferenceKey, Set<ReferenceMatchProjection>> requested
    ) {
        configuration.inputs().stream()
            .filter(input -> input.source()
                == InputSource.PROJECT_REFERENCE)
            .forEach(input -> {
                ReferenceKey key = ReferenceKey.from(input);
                Set<ReferenceMatchProjection> projections = requested
                    .computeIfAbsent(key, ignored -> new LinkedHashSet<>());
                if (configuration.applicabilityPolicy() == null) {
                    return;
                }
                configuration.applicabilityPolicy().conditions().stream()
                    .filter(condition -> condition.inputName().equals(
                        input.name()
                    ) && condition.operator()
                        == ApplicabilityOperator.MATCHED)
                    .map(ApplicabilityCondition::referenceMatchProjection)
                    .filter(Objects::nonNull)
                    .forEach(projections::add);
            });
    }

    private static ResolvedMaterial unavailableResolution(
        ReferenceKey key,
        Collection<ReferenceMatchProjection> projections
    ) {
        return new ResolvedMaterial(
            unavailable(key),
            projections.stream().collect(java.util.stream.Collectors
                .toUnmodifiableMap(
                    projection -> projection,
                    ignored -> false
                ))
        );
    }

    private static EvaluatorReferenceMaterial unavailable(ReferenceKey key) {
        return new EvaluatorReferenceMaterial(
            key.type(),
            key.type().name(),
            "Опубликованная версия справочника недоступна.",
            EvaluatorReferenceSource.PROJECT,
            key.versionId().toString(),
            "0".repeat(64),
            EvaluatorReferenceContentState.UNAVAILABLE,
            0,
            0,
            false,
            List.of()
        );
    }

    private static ResolvedMaterial material(
        UUID projectId,
        ReferenceKey key,
        PublishedProjectDictionaryVersion version,
        String searchable,
        Collection<ReferenceMatchProjection> projections
    ) {
        if (!version.projectId().equals(projectId)
            || !version.id().equals(key.versionId())
            || version.type() != key.type()
            || version.status() != VersionStatus.PUBLISHED) {
            throw new IllegalStateException(
                "Exact published project dictionary does not match input"
            );
        }
        Comparator<DictionaryEntry> entryOrder = Comparator.comparing(
                (DictionaryEntry entry) -> normalized(entry.term()))
            .thenComparing(entry -> entry.entryId().toString());
        Set<UUID> publishedEntryIds = version.entries().stream()
            .map(DictionaryEntry::entryId)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!publishedEntryIds.containsAll(key.entryIds())) {
            return unavailableResolution(key, projections);
        }
        // An empty entry selection denotes the complete immutable dictionary.
        // A non-empty selection is an explicit reviewed prompt slice: exposing
        // unrelated rows lets one evaluator apply another evaluator's rule.
        // Applicability projections remain evaluator-owned and are evaluated
        // independently below, as required by the prompt contract.
        Set<UUID> selectedEntryIds = Set.copyOf(key.entryIds());
        List<DictionaryEntry> promptSelection = version.entries().stream()
            .filter(entry -> selectedEntryIds.isEmpty()
                || selectedEntryIds.contains(entry.entryId()))
            .sorted(entryOrder)
            .toList();
        Map<ReferenceMatchProjection, Boolean> applicabilityMatches =
            new LinkedHashMap<>();
        for (ReferenceMatchProjection projection : projections) {
            Set<String> eligibleTerms = projection.eligibleEntryTerms()
                .stream()
                .map(PushEvaluatorProjectReferenceResolver::normalized)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            List<DictionaryEntry> eligibleEntries = version.entries().stream()
                .filter(entry -> projection.entryScope()
                    == ReferenceMatchEntryScope.ALL
                    || eligibleTerms.contains(normalized(entry.term())))
                .toList();
            if (projection.entryScope() == ReferenceMatchEntryScope.TERMS
                && eligibleEntries.size() != eligibleTerms.size()) {
                return unavailableResolution(key, projections);
            }
            if (searchable != null) {
                boolean present = eligibleEntries.stream().anyMatch(entry ->
                    matches(searchable, entry, projection.fields()));
                applicabilityMatches.put(projection, present);
            }
        }
        return new ResolvedMaterial(
            new EvaluatorReferenceMaterial(
                version.type(),
                version.displayName(),
                version.description(),
                EvaluatorReferenceSource.PROJECT,
                version.id().toString(),
                version.contentDigest(),
                EvaluatorReferenceContentState.AVAILABLE,
                version.entries().size(),
                promptSelection.size(),
                false,
                promptSelection
            ),
            applicabilityMatches
        );
    }

    private static boolean matches(
        String searchable,
        DictionaryEntry entry,
        List<ReferenceMatchField> fields
    ) {
        return fields.stream().anyMatch(field -> switch (field) {
            case TERM -> searchable.contains(normalized(entry.term()));
            case VALUE -> entry.value() != null
                && searchable.contains(normalized(entry.value()));
            case NOTE -> entry.note() != null
                && searchable.contains(normalized(entry.note()));
        });
    }

    private static String normalized(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT);
    }

    public record ReferenceKey(
        ReferenceType type,
        UUID versionId,
        List<UUID> entryIds
    ) {

        public ReferenceKey {
            type = Objects.requireNonNull(type, "type");
            versionId = Objects.requireNonNull(versionId, "versionId");
            entryIds = List.copyOf(entryIds == null
                ? List.of() : entryIds).stream().sorted().toList();
            if (entryIds.size() > MAX_REFERENCE_ENTRY_SELECTION
                || entryIds.stream().anyMatch(Objects::isNull)
                || entryIds.size() != Set.copyOf(entryIds).size()) {
                throw new IllegalArgumentException(
                    "Evaluator reference entry selection is invalid"
                );
            }
            if (!PushProjectDictionaryContracts.isDictionaryType(type)) {
                throw new IllegalArgumentException(
                    "Evaluator project reference type is invalid"
                );
            }
        }

        public ReferenceKey(ReferenceType type, UUID versionId) {
            this(type, versionId, List.of());
        }

        static ReferenceKey from(InputVariable input) {
            return new ReferenceKey(
                input.referenceType(),
                input.referenceVersionId(),
                input.referenceEntryIds()
            );
        }

        static ReferenceKey from(
            RuntimeConfiguration configuration,
            InputVariable input
        ) {
            Objects.requireNonNull(configuration, "configuration");
            return from(input);
        }

        static ReferenceKey from(
            InputVariable input,
            ApplicabilityCondition condition
        ) {
            Objects.requireNonNull(condition, "condition");
            return from(input);
        }
    }

    public record ApplicabilityMatchKey(
        ReferenceKey reference,
        ReferenceMatchProjection projection
    ) {

        public ApplicabilityMatchKey {
            reference = Objects.requireNonNull(reference, "reference");
            projection = Objects.requireNonNull(projection, "projection");
        }

        static ApplicabilityMatchKey from(
            InputVariable input,
            ApplicabilityCondition condition
        ) {
            if (condition.operator() != ApplicabilityOperator.MATCHED
                || condition.referenceMatchProjection() == null) {
                throw new IllegalArgumentException(
                    "Projected applicability match key requires projection"
                );
            }
            return new ApplicabilityMatchKey(
                ReferenceKey.from(input),
                condition.referenceMatchProjection()
            );
        }
    }

    public record ResolvedReferences(
        Map<ReferenceKey, EvaluatorReferenceMaterial> materials,
        Map<ApplicabilityMatchKey, Boolean> applicabilityMatches
    ) {

        public ResolvedReferences(
            Map<ReferenceKey, EvaluatorReferenceMaterial> materials
        ) {
            this(
                materials,
                Map.of()
            );
        }

        public ResolvedReferences {
            materials = Map.copyOf(Objects.requireNonNull(
                materials,
                "materials"
            ));
            applicabilityMatches = Map.copyOf(Objects.requireNonNull(
                applicabilityMatches,
                "applicabilityMatches"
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
            Set<ReferenceKey> matchedReferences = applicabilityMatches
                .keySet().stream()
                .map(ApplicabilityMatchKey::reference)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            if (!materials.keySet().containsAll(matchedReferences)
                || applicabilityMatches.values().stream()
                .anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                    "Resolved evaluator applicability matches are invalid"
                );
            }
        }

        public static ResolvedReferences empty() {
            return new ResolvedReferences(Map.of(), Map.of());
        }

        public boolean applicabilityMatchPresent(ReferenceKey key) {
            EvaluatorReferenceMaterial material = materials.get(
                Objects.requireNonNull(key, "key")
            );
            if (material == null) {
                throw new IllegalStateException(
                    "Exact evaluator applicability reference was not resolved"
                );
            }
            return material.matchPresent();
        }

        public boolean applicabilityMatchPresent(
            ApplicabilityMatchKey key
        ) {
            Boolean present = applicabilityMatches.get(
                Objects.requireNonNull(key, "key")
            );
            if (present == null) {
                throw new IllegalStateException(
                    "Exact projected applicability match was not resolved"
                );
            }
            return present;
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

    private record ResolvedMaterial(
        EvaluatorReferenceMaterial material,
        Map<ReferenceMatchProjection, Boolean> applicabilityMatches
    ) {

        private ResolvedMaterial {
            Objects.requireNonNull(material, "material");
            applicabilityMatches = Map.copyOf(Objects.requireNonNull(
                applicabilityMatches,
                "applicabilityMatches"
            ));
        }
    }
}
