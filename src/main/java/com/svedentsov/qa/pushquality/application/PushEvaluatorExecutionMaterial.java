package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable, raw-text-free execution material, independent of a profile
 * publication. This is not an authorization or approval receipt. A caller must
 * freeze it from exact saved versions after checking project permissions.
 * Profile provenance, when applicable, stays in the enclosing run snapshot.
 */
public record PushEvaluatorExecutionMaterial(
    String materialVersion,
    UUID projectId,
    List<EvaluatorBinding> bindings,
    EvaluatorPromptLineage promptLineage
) {
    public static final String VERSION = "push-evaluator-execution-material-v1";

    public PushEvaluatorExecutionMaterial {
        if (!VERSION.equals(materialVersion)) {
            throw new IllegalArgumentException("Unsupported evaluator execution material");
        }
        Objects.requireNonNull(projectId, "projectId");
        bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        if (bindings.isEmpty() || bindings.size() > 128) {
            throw new IllegalArgumentException("One to 128 exact evaluator bindings are required");
        }
        PushEvaluatorExecutionPlan.compileBindings(bindings);
        Objects.requireNonNull(promptLineage, "promptLineage");
        if (!promptLineage.matchesBindings(bindings)) {
            throw new IllegalArgumentException("Evaluator material binding lineage changed");
        }
    }

    public static PushEvaluatorExecutionMaterial fromPublication(Publication publication) {
        Publication required = Objects.requireNonNull(publication, "publication");
        if (required.runtimeConfiguration() == null
            || required.runtimeConfiguration().evaluatorPromptLineage() == null) {
            throw new IllegalStateException("Evaluator prompt lineage is unavailable");
        }
        var material = new PushEvaluatorExecutionMaterial(VERSION, required.projectId(),
            required.bindings(), required.runtimeConfiguration().evaluatorPromptLineage());
        if (!material.executionPlan().digest().equals(required.executionPlanDigest())) {
            throw new IllegalArgumentException("Evaluator material execution plan changed");
        }
        return material;
    }

    public PushEvaluatorExecutionPlan executionPlan() {
        return PushEvaluatorExecutionPlan.compileBindings(bindings);
    }

    @Override
    public String toString() {
        return "PushEvaluatorExecutionMaterial[materialVersion=" + materialVersion
            + ", projectId=" + projectId + ", bindingCount=" + bindings.size()
            + ", configuration=[REDACTED]]";
    }
}
