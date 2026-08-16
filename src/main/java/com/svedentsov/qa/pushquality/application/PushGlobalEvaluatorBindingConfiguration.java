package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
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
        Map<ReferenceType, UUID> referenceBindings
    ) {
        StoredGlobalEvaluatorVersion stored = Objects.requireNonNull(
            version,
            "version"
        );
        Map<ReferenceType, UUID> references = Map.copyOf(
            Objects.requireNonNull(referenceBindings, "referenceBindings")
        );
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
                String inputName = "reference_" + entry.getKey().name()
                    .toLowerCase(Locale.ROOT);
                inputs.add(new InputVariable(
                    inputName,
                    InputSource.PROJECT_REFERENCE,
                    true,
                    entry.getKey(),
                    entry.getValue()
                ));
            });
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
}
