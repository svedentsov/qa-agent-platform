package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Binds project-owned reference versions to one immutable global evaluator
 * version. Prompt text, rubric and required reference types stay global; only
 * exact project dictionary UUIDs belong to the profile publication.
 */
public final class PushGlobalEvaluatorBindingConfiguration {

    private PushGlobalEvaluatorBindingConfiguration() {
    }

    public static RuntimeConfiguration bind(
        StoredGlobalEvaluatorVersion version,
        Map<ReferenceType, UUID> referenceBindings,
        Map<ReferenceType, java.util.List<UUID>> referenceEntryBindings
    ) {
        StoredGlobalEvaluatorVersion stored = Objects.requireNonNull(
            version,
            "version"
        );
        Map<ReferenceType, UUID> references = Map.copyOf(
            Objects.requireNonNull(referenceBindings, "referenceBindings")
        );
        Map<ReferenceType, java.util.List<UUID>> entries = Map.copyOf(
            Objects.requireNonNull(
                referenceEntryBindings,
                "referenceEntryBindings"
            )
        );
        if (!references.keySet().containsAll(entries.keySet())) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_EVALUATOR_REFERENCE_ENTRY_BINDINGS_INCOMPLETE"
            );
        }
        Set<ReferenceType> required = stored.content()
            .requiredReferenceTypes();
        if (!references.keySet().equals(required)) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_EVALUATOR_REFERENCE_BINDINGS_INCOMPLETE"
            );
        }
        RuntimeConfiguration runtime = stored.runtimeConfiguration();
        if (runtime.inputs().stream().anyMatch(input ->
            input.source() == InputSource.PROJECT_REFERENCE)) {
            throw new IllegalStateException(
                "Global evaluator runtime cannot pin project references"
            );
        }
        if (references.isEmpty()) {
            return runtime;
        }
        var inputs = new ArrayList<>(runtime.inputs());
        references.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(
                Comparator.comparing(ReferenceType::name)
            ))
            .forEach(entry -> {
                String inputName = InputVariable
                    .projectReferenceBindingName(entry.getKey());
                inputs.add(InputVariable.selectedProjectReference(
                    inputName,
                    true,
                    entry.getKey(),
                    entry.getValue(),
                    entries.getOrDefault(entry.getKey(), java.util.List.of())
                ));
            });
        if (runtime.applicabilityPolicy() != null) {
            Set<String> boundInputNames = inputs.stream()
                .map(InputVariable::name)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            if (runtime.applicabilityPolicy().conditions().stream()
                .anyMatch(condition -> !boundInputNames.contains(
                    condition.inputName()
                ))) {
                throw new IllegalStateException(
                    "Global evaluator applicability requires an unbound project reference"
                );
            }
        }
        return new RuntimeConfiguration(
            runtime.configurationVersion(),
            runtime.mechanism(),
            inputs,
            runtime.output(),
            runtime.failureAction(),
            runtime.applicabilityPolicy(),
            runtime.deterministicConfiguration()
        );
    }

    public static RuntimeConfiguration bind(
        StoredGlobalEvaluatorVersion version,
        Map<ReferenceType, UUID> referenceBindings
    ) {
        return bind(version, referenceBindings, Map.of());
    }

    /**
     * Verifies that a publication runtime is the exact global runtime with
     * only project-owned reference coordinates appended by {@link #bind}.
     * The immutable evaluator version cannot own project dictionary UUIDs,
     * while the publication must pin them before execution.
     */
    static boolean matchesPublishedBinding(
        RuntimeConfiguration globalRuntime,
        RuntimeConfiguration publicationRuntime
    ) {
        RuntimeConfiguration global = Objects.requireNonNull(
            globalRuntime,
            "globalRuntime"
        );
        RuntimeConfiguration publication = Objects.requireNonNull(
            publicationRuntime,
            "publicationRuntime"
        );
        if (global.inputs().stream().anyMatch(input ->
            input.source() == InputSource.PROJECT_REFERENCE
        ) || publication.inputs().size() < global.inputs().size()) {
            return false;
        }
        int globalInputCount = global.inputs().size();
        if (!publication.inputs().subList(0, globalInputCount).equals(
            global.inputs()
        ) || publication.inputs().subList(
            globalInputCount,
            publication.inputs().size()
        ).stream().anyMatch(input ->
            input.source() != InputSource.PROJECT_REFERENCE
        )) {
            return false;
        }
        return global.configurationVersion().equals(
            publication.configurationVersion()
        )
            && global.mechanism() == publication.mechanism()
            && global.output().equals(publication.output())
            && global.failureAction() == publication.failureAction()
            && Objects.equals(
                global.applicabilityPolicy(),
                publication.applicabilityPolicy()
            )
            && Objects.equals(
                global.deterministicConfiguration(),
                publication.deterministicConfiguration()
            );
    }

    /**
     * Binds a version for a new execution/publication and applies current
     * write-time runtime policy. The plain {@link #bind} methods intentionally
     * remain able to materialize immutable historical publications.
     */
    public static RuntimeConfiguration bindPublishable(
        StoredGlobalEvaluatorVersion version,
        Map<ReferenceType, UUID> referenceBindings,
        Map<ReferenceType, java.util.List<UUID>> referenceEntryBindings
    ) {
        StoredGlobalEvaluatorVersion stored = Objects.requireNonNull(
            version,
            "version"
        );
        PushEvaluatorRuntimePolicy.requirePublishable(
            stored.definition().evaluatorCode(),
            stored.runtimeConfiguration()
        );
        return bind(
            stored,
            referenceBindings,
            referenceEntryBindings
        );
    }

    public static RuntimeConfiguration bindPublishable(
        StoredGlobalEvaluatorVersion version,
        Map<ReferenceType, UUID> referenceBindings
    ) {
        return bindPublishable(version, referenceBindings, Map.of());
    }
}
