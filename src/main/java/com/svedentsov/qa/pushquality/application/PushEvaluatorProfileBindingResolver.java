package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ReferenceMatchEntryScope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.VersionStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.MAX_REFERENCE_ENTRY_SELECTION;

/** Resolves only exact immutable versions from the global evaluator catalog. */
@Component
public final class PushEvaluatorProfileBindingResolver {

    public record RequestedBinding(
        String evaluatorCode,
        UUID evaluatorVersionId,
        Map<String, String> variableMapping,
        Map<ReferenceType, UUID> referenceBindings,
        Map<ReferenceType, List<UUID>> referenceEntryBindings
    ) {
        public RequestedBinding {
            if (evaluatorCode == null || evaluatorCode.isBlank()) {
                throw new IllegalArgumentException("evaluatorCode is required");
            }
            evaluatorCode = evaluatorCode.trim().toUpperCase(
                java.util.Locale.ROOT
            );
            Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            variableMapping = variableMapping == null
                ? Map.of()
                : Map.copyOf(new TreeMap<>(variableMapping));
            if (!variableMapping.isEmpty()) {
                throw new IllegalArgumentException(
                    "Evaluator variables belong to the evaluator version"
                );
            }
            referenceBindings = referenceBindings == null
                ? Map.of()
                : Map.copyOf(referenceBindings);
            if (referenceBindings.entrySet().stream().anyMatch(entry ->
                entry.getKey() == null || entry.getValue() == null)) {
                throw new IllegalArgumentException(
                    "Evaluator reference bindings are invalid"
                );
            }
            referenceEntryBindings = referenceEntryBindings == null
                ? Map.of()
                : referenceEntryBindings.entrySet().stream().collect(
                    java.util.stream.Collectors.toUnmodifiableMap(
                        Map.Entry::getKey,
                        entry -> List.copyOf(entry.getValue()).stream()
                            .sorted().toList()
                    )
                );
            if (!referenceBindings.keySet().containsAll(
                    referenceEntryBindings.keySet())
                || referenceEntryBindings.values().stream().anyMatch(values ->
                    values.isEmpty() || values.size() > MAX_REFERENCE_ENTRY_SELECTION
                        || values.size() != java.util.Set.copyOf(values).size())) {
                throw new IllegalArgumentException(
                    "Evaluator reference entry bindings are invalid"
                );
            }
        }

        public RequestedBinding(
            String evaluatorCode,
            UUID evaluatorVersionId
        ) {
            this(evaluatorCode, evaluatorVersionId, Map.of(), Map.of(), Map.of());
        }

        public RequestedBinding(
            String evaluatorCode,
            UUID evaluatorVersionId,
            Map<String, String> variableMapping
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                variableMapping,
                Map.of(),
                Map.of()
            );
        }

        public RequestedBinding(
            String evaluatorCode,
            UUID evaluatorVersionId,
            Map<String, String> variableMapping,
            Map<ReferenceType, UUID> referenceBindings
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                variableMapping,
                referenceBindings,
                Map.of()
            );
        }
    }

    private final PushGlobalEvaluatorPort evaluators;
    private final PushProjectDictionaryPort dictionaries;

    public PushEvaluatorProfileBindingResolver(
        PushGlobalEvaluatorPort evaluators,
        PushProjectDictionaryPort dictionaries
    ) {
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.dictionaries = Objects.requireNonNull(
            dictionaries,
            "dictionaries"
        );
    }

    public Mono<List<EvaluatorBinding>> resolveRequested(
        UUID projectId,
        List<RequestedBinding> requestedBindings
    ) {
        Objects.requireNonNull(projectId, "projectId");
        List<RequestedBinding> requested = List.copyOf(Objects.requireNonNull(
            requestedBindings,
            "requestedBindings"
        ));
        LinkedHashSet<String> selected = new LinkedHashSet<>(requested.stream()
            .map(RequestedBinding::evaluatorCode)
            .toList());
        if (selected.isEmpty() || selected.size() != requested.size()) {
            return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "PROFILE_EVALUATOR_EVALUATORS_REQUIRED"
            ));
        }
        return Flux.fromIterable(requested)
            .concatMap(binding -> resolveExact(projectId, binding))
            .collectList()
            .map(List::copyOf);
    }

    private Mono<EvaluatorBinding> resolveExact(
        UUID projectId,
        RequestedBinding requested
    ) {
        return evaluators.findVersion(
                requested.evaluatorCode(),
                requested.evaluatorVersionId()
            )
            .filter(version -> requested.evaluatorCode().equals(
                version.definition().evaluatorCode()
            ))
            .switchIfEmpty(missingVersion())
            .flatMap(version -> {
                if (version.definition().lifecycleState()
                    != LifecycleState.ACTIVE) {
                    return missingDefinition();
                }
                RuntimeConfiguration runtime =
                    PushGlobalEvaluatorBindingConfiguration.bindPublishable(
                        version,
                        requested.referenceBindings(),
                        requested.referenceEntryBindings()
                    );
                return validateReferences(
                    projectId,
                    requested.referenceBindings(),
                    runtime
                ).thenReturn(binding(version, runtime));
            });
    }

    private Mono<Void> validateReferences(
        UUID projectId,
        Map<ReferenceType, UUID> references,
        RuntimeConfiguration runtime
    ) {
        return Flux.fromIterable(references.entrySet())
            .concatMap(entry -> dictionaries.findPublished(
                    projectId,
                    entry.getKey(),
                    entry.getValue()
                )
                .filter(version -> projectId.equals(version.projectId())
                    && entry.getKey() == version.type()
                    && entry.getValue().equals(version.id())
                    && version.status() == VersionStatus.PUBLISHED)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                    "PROFILE_EVALUATOR_REFERENCE_VERSION_UNAVAILABLE"
                )))
                .flatMap(version -> validReferenceMatchProjection(
                    runtime,
                    version
                ) ? Mono.just(version) : Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                    "PROFILE_EVALUATOR_REFERENCE_MATCH_PROJECTION_INVALID"
                ))))
            .then();
    }

    private static boolean validReferenceMatchProjection(
        RuntimeConfiguration runtime,
        com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
            .PublishedProjectDictionaryVersion version
    ) {
        return runtime.inputs().stream()
            .filter(candidate -> candidate.source()
                == InputSource.PROJECT_REFERENCE
                && candidate.referenceType() == version.type()
                && candidate.referenceVersionId().equals(version.id()))
            .allMatch(input -> validReferenceMatchProjection(
                runtime,
                input.name(),
                version
            ));
    }

    private static boolean validReferenceMatchProjection(
        RuntimeConfiguration runtime,
        String inputName,
        com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
            .PublishedProjectDictionaryVersion version
    ) {
        if (runtime.applicabilityPolicy() == null) {
            return true;
        }
        return runtime.applicabilityPolicy().conditions().stream()
            .filter(condition -> condition.inputName().equals(inputName)
                && condition.operator() == ApplicabilityOperator.MATCHED)
            .map(condition -> condition.referenceMatchProjection())
            .filter(Objects::nonNull)
            .allMatch(projection ->
                projection.entryScope() == ReferenceMatchEntryScope.ALL
                    || projection.eligibleEntryTerms().stream().allMatch(
                    term -> version.entries().stream().anyMatch(entry ->
                        normalizedReferenceTerm(entry.term()).equals(
                            normalizedReferenceTerm(term)
                        ))
                ));
    }

    private static String normalizedReferenceTerm(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
            .toLowerCase(java.util.Locale.ROOT);
    }

    private static EvaluatorBinding binding(
        StoredGlobalEvaluatorVersion version,
        RuntimeConfiguration runtime
    ) {
        if (runtime.mechanism() == ExecutionMechanism.LLM
            && (!runtime.output().numeric()
                || runtime.output().scoreScale() == null
                || !ScoreScale.CURRENT_VERSION.equals(
                    runtime.output().scoreScale().scaleVersion()
                )
                || runtime.output().scoreScale().mode() == null)) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_EVALUATOR_NUMERIC_V2_REQUIRED"
            );
        }
        Map<String, String> mapping = Map.of();
        return new EvaluatorBinding(
            version.definition().evaluatorCode(),
            version.definition().familyCode(),
            CONFIGURABLE_EVALUATOR_EXECUTE,
            version.versionId(),
            version.version(),
            PushEvaluatorBindingDigest.calculate(version, runtime),
            mapping,
            "global-evaluator-version:" + version.versionId()
                + ":" + version.version(),
            version.promptDigest(),
            runtime
        );
    }

    private static <T> Mono<T> missingDefinition() {
        return Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.NOT_FOUND,
            "PROFILE_EVALUATOR_EVALUATOR_DEFINITION_NOT_FOUND"
        ));
    }

    private static <T> Mono<T> missingVersion() {
        return Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
            "PROFILE_EVALUATOR_EVALUATOR_VERSION_REQUIRED"
        ));
    }
}
