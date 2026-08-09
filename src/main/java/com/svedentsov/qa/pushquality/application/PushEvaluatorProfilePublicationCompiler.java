package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RuntimeConfiguration;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Compiles schema-evaluator exact packaged evaluator pins; no latest-version fallback. */
@Component
public final class PushEvaluatorProfilePublicationCompiler {

    /** Compiles an exact plan together with its independent runtime authority. */
    public Publication compileBindings(
            UUID projectId,
            UUID profileId,
            long profileVersion,
            List<EvaluatorBinding> bindings,
            RuntimeConfiguration runtimeConfiguration,
            Instant publishedAt
    ) {
        PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan
                .compileBindings(bindings);
        List<EvaluatorBinding> orderedBindings = plan.evaluatorCodes().stream()
                .map(code -> bindings.stream()
                        .filter(binding -> binding.evaluatorCode().equals(code))
                        .findFirst().orElseThrow())
                .toList();
        return new Publication(
                PushEvaluatorProfileContracts.PUBLICATION_VERSION,
                Objects.requireNonNull(projectId, "projectId"),
                Objects.requireNonNull(profileId, "profileId"),
                profileVersion,
                orderedBindings,
                plan.digest(),
                Objects.requireNonNull(publishedAt, "publishedAt"),
                runtimeConfiguration
        );
    }
}
