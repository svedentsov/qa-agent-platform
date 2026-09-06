package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushCampaignContextContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure input mapping shared by runtime selection, prompt projection and preview.
 * Accepts only materialized input; it is not a source reader or authorization gate.
 * Diagnostics deliberately contain no source values or reference contents.
 */
public final class PushEvaluatorInputResolver {

    public static final String VERSION = "push-evaluator-input-resolution-v1";

    private PushEvaluatorInputResolver() {
    }

    public enum SourceState {
        MISSING, NULL, EMPTY, VALUE, UNAVAILABLE, UNKNOWN
    }

    public enum ResolutionState {
        RESOLVED, OMITTED_OPTIONAL, BLOCKED_REQUIRED, INVALID_INPUT,
        UNAVAILABLE_SOURCE
    }

    public enum InvocationState {
        CALLABLE, BLOCKED_REQUIRED, NOT_APPLICABLE, NO_EVIDENCE_WINDOWS,
        INVALID_INPUT, UNAVAILABLE_SOURCE
    }

    public enum Reason {
        NONE, NORMALIZED_SOURCE_PROVENANCE_UNAVAILABLE,
        REQUIRED_INPUT_UNAVAILABLE, REQUIRED_CAMPAIGN_SCHEMA_UNDECLARED,
        CAMPAIGN_CONTEXT_INVALID, EXACT_REFERENCE_UNAVAILABLE,
        SOURCE_NOT_EXECUTABLE
    }

    public record InputDiagnostic(
        String name,
        InputSource source,
        boolean required,
        SourceState sourceState,
        Reason sourceStateReason,
        ResolutionState resolutionState,
        Reason reason
    ) {
    }

    /** Null matched means required-input gating or an earlier ALL condition skipped it. */
    public record ConditionDiagnostic(
        String inputName,
        ApplicabilityOperator operator,
        Boolean matched
    ) {
    }

    public static Resolution resolve(
        RuntimeConfiguration configuration,
        SemanticContentItem content,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references
    ) {
        return resolve(configuration, content, references, Map.of());
    }

    /**
     * Provenance must be captured by a trusted source materializer before
     * normalization, never inferred from a display projection. Missing entries
     * explicitly mean unavailable provenance, not a missing source field.
     */
    public static Resolution resolve(
        RuntimeConfiguration configuration,
        SemanticContentItem content,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references,
        Map<InputSource, SourceState> provenance
    ) {
        return resolve(configuration, content, references, provenance,
            PushSemanticEvidenceIndex.configurableEvaluatorWindows(content));
    }

    // Selector resolves several configurations for the same immutable item.
    // Its evidence index is deliberately computed once, as before extraction.
    static Resolution resolve(
        RuntimeConfiguration configuration,
        SemanticContentItem content,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references,
        List<EvidenceSpan> evidenceWindows
    ) {
        return resolve(configuration, content, references, Map.of(), evidenceWindows);
    }

    private static Resolution resolve(
        RuntimeConfiguration configuration,
        SemanticContentItem content,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references,
        Map<InputSource, SourceState> provenance,
        List<EvidenceSpan> evidenceWindows
    ) {
        Objects.requireNonNull(configuration, "configuration");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(references, "references");
        Map<InputSource, SourceState> sourceStates = validated(provenance);
        List<MappedInput> inputs = mapInputs(configuration, content, sourceStates);
        List<InputDiagnostic> diagnostics = new ArrayList<>();
        boolean requiredUnavailable = false;
        boolean unresolvedReference = false;
        for (MappedInput mapped : inputs) {
            InputVariable input = mapped.input();
            if (input.source() == InputSource.PROJECT_REFERENCE) {
                EvaluatorReferenceMaterial reference = references.materials().get(
                    PushEvaluatorProjectReferenceResolver.ReferenceKey.from(input)
                );
                boolean available = reference != null && reference.contentState()
                    == EvaluatorReferenceContentState.AVAILABLE;
                unresolvedReference |= reference == null;
                requiredUnavailable |= input.required() && !available;
                diagnostics.add(new InputDiagnostic(
                    input.name(), input.source(), input.required(),
                    available ? SourceState.VALUE : SourceState.UNAVAILABLE,
                    Reason.NONE,
                    available ? ResolutionState.RESOLVED : input.required()
                        ? ResolutionState.BLOCKED_REQUIRED
                        : ResolutionState.OMITTED_OPTIONAL,
                    available ? Reason.NONE : Reason.EXACT_REFERENCE_UNAVAILABLE
                ));
            } else {
                requiredUnavailable |= input.required() && !mapped.requiredAvailable();
                diagnostics.add(mapped.diagnostic());
            }
        }
        boolean unavailableSource = inputs.stream().anyMatch(input ->
            input.diagnostic().resolutionState() == ResolutionState.UNAVAILABLE_SOURCE
        );
        Map<String, MappedInput> byName = new LinkedHashMap<>();
        inputs.forEach(input -> byName.put(input.input().name(), input));
        List<ConditionDiagnostic> conditions = new ArrayList<>();
        if (configuration.applicabilityPolicy() != null) {
            boolean skipped = requiredUnavailable || unavailableSource;
            for (ApplicabilityCondition condition : configuration.applicabilityPolicy().conditions()) {
                Boolean matched = skipped ? null
                    : matches(byName.get(condition.inputName()), condition, references);
                conditions.add(new ConditionDiagnostic(
                    condition.inputName(), condition.operator(), matched
                ));
                skipped |= Boolean.FALSE.equals(matched);
            }
        }
        boolean applicable = !requiredUnavailable && !unavailableSource
            && conditions.stream().allMatch(condition -> Boolean.TRUE.equals(condition.matched()));
        List<EvidenceSpan> windows = List.copyOf(Objects.requireNonNull(evidenceWindows, "evidenceWindows"));
        boolean projectionValid = inputs.stream().allMatch(MappedInput::projectionValid);
        InvocationState invocationState = unavailableSource ? InvocationState.UNAVAILABLE_SOURCE
            : requiredUnavailable ? InvocationState.BLOCKED_REQUIRED
            : !applicable ? InvocationState.NOT_APPLICABLE
            : windows.isEmpty() ? InvocationState.NO_EVIDENCE_WINDOWS
            : unresolvedReference ? InvocationState.UNAVAILABLE_SOURCE
            : !projectionValid ? InvocationState.INVALID_INPUT : InvocationState.CALLABLE;
        return new Resolution(
            diagnostics, conditions, applicable ? EvaluationApplicability.APPLICABLE
                : EvaluationApplicability.NOT_APPLICABLE,
            invocationState, windows, inputs
        );
    }

    /** Canonical user-data mapping only; not a claim of applicability/readiness. */
    public static Map<String, Object> canonicalUserData(
        RuntimeConfiguration configuration,
        SemanticContentItem content
    ) {
        return canonicalUserData(configuration, content, Map.of());
    }

    public static Map<String, Object> canonicalUserData(
        RuntimeConfiguration configuration,
        SemanticContentItem content,
        Map<InputSource, SourceState> provenance
    ) {
        return project(mapInputs(configuration, content, validated(provenance)));
    }

    private static List<MappedInput> mapInputs(
        RuntimeConfiguration configuration,
        SemanticContentItem content,
        Map<InputSource, SourceState> provenance
    ) {
        Objects.requireNonNull(configuration, "configuration");
        Objects.requireNonNull(content, "content");
        return configuration.inputs().stream()
            .map(input -> mapInput(input, content, provenance)).toList();
    }

    private static MappedInput mapInput(
        InputVariable input,
        SemanticContentItem content,
        Map<InputSource, SourceState> provenance
    ) {
        String value = source(input.source(), content);
        boolean present = value != null && !value.isBlank();
        SourceState sourceState = provenance.getOrDefault(input.source(),
            present ? SourceState.VALUE : SourceState.UNKNOWN);
        Reason sourceStateReason = sourceState == SourceState.UNKNOWN
            ? Reason.NORMALIZED_SOURCE_PROVENANCE_UNAVAILABLE : Reason.NONE;
        if (present && (sourceState == SourceState.MISSING || sourceState == SourceState.NULL
            || sourceState == SourceState.EMPTY)) {
            throw new IllegalArgumentException("Input provenance contradicts materialized source");
        }
        boolean unavailable = sourceState == SourceState.UNAVAILABLE;
        boolean requiredAvailable = present;
        String projected = present ? value : null;
        String projectionError = null;
        ResolutionState state = present ? ResolutionState.RESOLVED
            : input.required() ? ResolutionState.BLOCKED_REQUIRED : ResolutionState.OMITTED_OPTIONAL;
        Reason reason = present || !input.required() ? Reason.NONE : Reason.REQUIRED_INPUT_UNAVAILABLE;
        if (input.source() == InputSource.PROJECT_REFERENCE) {
            // Reference data is never a user JSON field. Exact content and
            // availability are handled by resolve() and the system renderer.
            requiredAvailable = true;
            state = ResolutionState.RESOLVED;
            reason = Reason.NONE;
        } else if (unavailable) {
            value = null;
            projected = null;
            requiredAvailable = false;
            state = ResolutionState.UNAVAILABLE_SOURCE;
            reason = Reason.SOURCE_NOT_EXECUTABLE;
            projectionError = "Evaluator source is unavailable for execution: " + input.name();
        } else if (!present && input.required()) {
            projectionError = "Required evaluator input is missing: " + input.name();
        } else if (present && input.source() == InputSource.CAMPAIGN_CONTEXT) {
            if (input.inputSchemaVersion() != null) {
                try {
                    projected = PushCampaignContextContracts.canonicalize(
                        input.inputSchemaVersion(), input.requiredJsonPointers(), value
                    );
                } catch (IllegalArgumentException error) {
                    requiredAvailable = false;
                    projected = null;
                    state = input.required() ? ResolutionState.BLOCKED_REQUIRED : ResolutionState.INVALID_INPUT;
                    reason = Reason.CAMPAIGN_CONTEXT_INVALID;
                    projectionError = "Evaluator campaign context is invalid: " + input.name();
                }
            } else if (input.required()) {
                // Historical projection supports raw campaign context, but
                // selection has always required a typed contract for dispatch.
                requiredAvailable = false;
                state = ResolutionState.BLOCKED_REQUIRED;
                reason = Reason.REQUIRED_CAMPAIGN_SCHEMA_UNDECLARED;
            }
        }
        return new MappedInput(input, value, projected, requiredAvailable,
            projectionError, new InputDiagnostic(input.name(), input.source(), input.required(),
                sourceState, sourceStateReason, state, reason));
    }

    private static boolean matches(
        MappedInput mapped,
        ApplicabilityCondition condition,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references
    ) {
        InputVariable input = mapped.input();
        if (input.source() == InputSource.PROJECT_REFERENCE) {
            EvaluatorReferenceMaterial material = references.materials().get(
                PushEvaluatorProjectReferenceResolver.ReferenceKey.from(input)
            );
            return material != null && material.contentState() == EvaluatorReferenceContentState.AVAILABLE
                && switch (condition.operator()) {
                    case PRESENT -> true;
                    case MATCHED -> condition.referenceMatchProjection() == null
                        ? material.matchPresent() : references.applicabilityMatchPresent(
                            PushEvaluatorProjectReferenceResolver.ApplicabilityMatchKey.from(input, condition)
                        );
                    case EQUALS, ONE_OF -> false;
                };
        }
        String value = mapped.sourceValue();
        return switch (condition.operator()) {
            case PRESENT -> value != null && !value.isBlank();
            case MATCHED -> false;
            case EQUALS -> Objects.equals(value, condition.values().getFirst());
            case ONE_OF -> value != null && condition.values().contains(value);
        };
    }

    private static String source(InputSource source, SemanticContentItem content) {
        return switch (source) {
            case TITLE -> content.title();
            case DESCRIPTION -> content.description();
            case INSIGHT_TITLE -> content.insightTitle();
            case INSIGHT_DESCRIPTION -> content.insightDescription();
            case CAMPAIGN_CONTEXT -> content.campaignContext();
            case PROJECT_REFERENCE -> null;
        };
    }

    private static Map<InputSource, SourceState> validated(Map<InputSource, SourceState> provenance) {
        Map<InputSource, SourceState> result = Map.copyOf(Objects.requireNonNull(provenance, "provenance"));
        if (result.containsKey(InputSource.PROJECT_REFERENCE)) {
            throw new IllegalArgumentException("Project reference provenance is resolved from exact material");
        }
        return result;
    }

    private static Map<String, Object> project(List<MappedInput> inputs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (MappedInput input : inputs) {
            if (input.projectionError() != null) {
                throw new IllegalArgumentException(input.projectionError());
            }
            if (input.projectedValue() != null) {
                result.put(input.input().name(), input.projectedValue());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private record MappedInput(
        InputVariable input,
        String sourceValue,
        String projectedValue,
        boolean requiredAvailable,
        String projectionError,
        InputDiagnostic diagnostic
    ) {
        private boolean projectionValid() {
            return projectionError == null;
        }

        @Override
        public String toString() {
            return "MappedInput[name=" + input.name() + ", privateContent=[REDACTED]]";
        }
    }

    /** Internal result, not a wire DTO. Raw projection needs source-read policy. */
    public static final class Resolution {
        private final List<InputDiagnostic> inputs;
        private final List<ConditionDiagnostic> conditions;
        private final EvaluationApplicability applicability;
        private final InvocationState invocationState;
        private final List<EvidenceSpan> evidenceWindows;
        private final List<MappedInput> mappedInputs;

        private Resolution(List<InputDiagnostic> inputs, List<ConditionDiagnostic> conditions,
            EvaluationApplicability applicability, InvocationState invocationState,
            List<EvidenceSpan> evidenceWindows, List<MappedInput> mappedInputs) {
            this.inputs = List.copyOf(inputs);
            this.conditions = List.copyOf(conditions);
            this.applicability = applicability;
            this.invocationState = invocationState;
            this.evidenceWindows = List.copyOf(evidenceWindows);
            this.mappedInputs = List.copyOf(mappedInputs);
        }

        public List<InputDiagnostic> inputs() { return inputs; }
        public List<ConditionDiagnostic> conditions() { return conditions; }
        public EvaluationApplicability applicability() { return applicability; }
        public InvocationState invocationState() { return invocationState; }
        @JsonIgnore
        public List<EvidenceSpan> evidenceWindows() { return evidenceWindows; }
        @JsonIgnore
        public Map<String, Object> canonicalUserData() { return project(mappedInputs); }

        /**
         * Private, partial display projection from the very same mapped inputs.
         * Unlike canonicalUserData this is NOT a dispatch payload: another input
         * may still block invocation. Callers need explicit source-read policy.
         */
        @JsonIgnore
        public Map<String, String> resolvedDisplayValues() {
            Map<String, String> values = new LinkedHashMap<>();
            mappedInputs.stream().filter(input -> input.projectionValid()
                && input.diagnostic().resolutionState() == ResolutionState.RESOLVED
                && input.projectedValue() != null)
                .forEach(input -> values.put(input.input().name(), input.projectedValue()));
            return Collections.unmodifiableMap(values);
        }

        @Override
        public String toString() {
            return "Resolution[inputCount=" + inputs.size() + ", applicability=" + applicability
                + ", invocationState=" + invocationState + ", privateContent=[REDACTED]]";
        }
    }
}
