package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContextReader.Context;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.PreparedItem;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.PreparedSelection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.State;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProjectReferenceResolver.ReferenceKey;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProjectReferenceResolver.ResolvedReferences;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.*;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.evaluatorCode;

/** Read-only, exact-authority mapping. No launch, ledger, model, oracle or artifact dependencies. */
@Service
public final class PushEvaluatorMappingPreviewService {
    private final PushEvaluatorExecutionContextReader contexts;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorPromptCompiler compiler;
    private final PushEvaluatorPromptLineageCompiler lineage;
    private final PushEvaluatorMappingSourceReader sources;
    private final PushEvaluatorProjectReferenceResolver references;

    public PushEvaluatorMappingPreviewService(PushEvaluatorExecutionContextReader contexts,
        PushGlobalEvaluatorPort evaluators, PushEvaluatorPromptCompiler compiler,
        PushEvaluatorPromptLineageCompiler lineage, PushEvaluatorMappingSourceReader sources,
        PushEvaluatorProjectReferenceResolver references) {
        this.contexts = Objects.requireNonNull(contexts);
        this.evaluators = Objects.requireNonNull(evaluators);
        this.compiler = Objects.requireNonNull(compiler);
        this.lineage = Objects.requireNonNull(lineage);
        this.sources = Objects.requireNonNull(sources);
        this.references = Objects.requireNonNull(references);
    }

    public Mono<Preview> preview(UUID projectId, String code, UUID versionId, PreviewRequest request) {
        return Mono.defer(() -> {
            String exactCode;
            try {
                exactCode = evaluatorCode(code);
                validateRequest(projectId, versionId, request);
            } catch (IllegalArgumentException | NullPointerException invalid) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST, "EVALUATOR_MAPPING_SELECTION_INVALID"));
            }
            return contexts.read(projectId, request.profileId(), request.profileVersion()).flatMap(context -> {
                context.requireExactEvaluator(exactCode, versionId);
                if (context.unavailableReason() != null || context.publication() == null) {
                    return Mono.error(unavailable("EVALUATOR_MAPPING_CONTEXT_UNAVAILABLE"));
                }
                EvaluatorBinding binding = context.publication().bindings().stream()
                    .filter(value -> exactCode.equals(value.evaluatorCode()) && versionId.equals(value.evaluatorVersionId()))
                    .findFirst().orElseThrow();
                return evaluators.findVersion(exactCode, versionId)
                    .filter(version -> exactCode.equals(version.definition().evaluatorCode()) && versionId.equals(version.versionId()))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND")))
                    .flatMap(version -> validateBinding(context, version, binding)
                        .then(Mono.defer(() -> sources.read(projectId, request.datasetId(), request.datasetRevisionId(), request.itemIds())))
                        .flatMap(selection -> rows(context, binding, selection)
                            .map(rows -> view(context, version, binding, selection, rows))));
            });
        });
    }

    private static void validateRequest(UUID projectId, UUID versionId, PreviewRequest request) {
        Objects.requireNonNull(projectId);
        Objects.requireNonNull(versionId);
        Objects.requireNonNull(request);
        Objects.requireNonNull(request.profileId());
        Objects.requireNonNull(request.datasetId());
        Objects.requireNonNull(request.datasetRevisionId());
        if (request.profileVersion() < 1 || request.profileVersion() > Integer.MAX_VALUE
            || request.itemIds() == null || request.itemIds().isEmpty() || request.itemIds().size() > MAX_ITEMS
            || request.itemIds().stream().anyMatch(Objects::isNull)
            || request.itemIds().stream().distinct().count() != request.itemIds().size()) {
            throw new IllegalArgumentException("Invalid exact selection");
        }
    }

    private Mono<Void> validateBinding(Context context, StoredGlobalEvaluatorVersion version, EvaluatorBinding binding) {
        return Mono.defer(() -> {
            PushEvaluatorSavedBindingValidator.require(version, binding, compiler);
            if (binding.executionConfiguration().mechanism() != ExecutionMechanism.LLM) return Mono.empty();
            return lineage.resolveEvaluator(context.projectId(), context.publication(), binding.evaluatorCode())
                .filter(instruction -> binding.promptVersion().equals(instruction.versionBinding())
                    && binding.promptDigest().equals(instruction.promptDigest())
                    && version.compiledPrompt().equals(instruction.rawInstruction())
                    && version.modelConfiguration().equals(instruction.modelConfiguration()))
                .switchIfEmpty(Mono.error(unavailable("EVALUATOR_MAPPING_BINDING_UNAVAILABLE"))).then();
        }).onErrorMap(IllegalArgumentException.class, error -> unavailable("EVALUATOR_MAPPING_BINDING_UNAVAILABLE"))
            .onErrorMap(IllegalStateException.class, error -> unavailable("EVALUATOR_MAPPING_BINDING_UNAVAILABLE"));
    }

    private Mono<List<PreviewRow>> rows(Context context, EvaluatorBinding binding, PreparedSelection selection) {
        return Flux.fromIterable(selection.items()).concatMap(item -> {
            if (item.state() != State.READY) return Mono.just(rejectedRow(binding, item));
            return Mono.defer(() -> references.resolve(context.projectId(), context.publication(), binding.evaluatorCode(), item.content()))
                .switchIfEmpty(Mono.error(unavailable("EVALUATOR_MAPPING_INPUT_UNAVAILABLE")))
                .map(material -> resolvedRow(binding, item, material))
                .onErrorMap(IllegalArgumentException.class, error -> unavailable("EVALUATOR_MAPPING_INPUT_UNAVAILABLE"))
                .onErrorMap(IllegalStateException.class, error -> unavailable("EVALUATOR_MAPPING_INPUT_UNAVAILABLE"));
        }).collectList();
    }

    private static PreviewRow resolvedRow(EvaluatorBinding binding, PreparedItem item, ResolvedReferences references) {
        var resolution = PushEvaluatorInputResolver.resolve(binding.executionConfiguration(), item.content(), references, item.provenance());
        Map<String, String> values = resolution.resolvedDisplayValues();
        Map<String, InputVariable> variables = binding.executionConfiguration().inputs().stream()
            .collect(java.util.stream.Collectors.toMap(InputVariable::name, value -> value));
        var inputs = resolution.inputs().stream().map(input -> {
            InputVariable variable = variables.get(input.name());
            String value = values.get(input.name());
            boolean truncated = value != null && value.codePointCount(0, value.length()) > MAX_VALUE_CODE_POINTS;
            ValueVisibility visibility = input.source() == InputSource.PROJECT_REFERENCE ? ValueVisibility.REFERENCE_METADATA_ONLY
                : value != null ? truncated ? ValueVisibility.TRUNCATED : ValueVisibility.AVAILABLE
                : input.resolutionState() == PushEvaluatorInputResolver.ResolutionState.OMITTED_OPTIONAL
                    ? ValueVisibility.OMITTED : ValueVisibility.UNAVAILABLE;
            return new InputMapping(input.name(), input.source(), input.required(), SourceValueState.valueOf(input.sourceState().name()),
                input.sourceStateReason().name(), MappingState.valueOf(input.resolutionState().name()), input.reason().name(),
                visibility, truncated ? value.substring(0, value.offsetByCodePoints(0, MAX_VALUE_CODE_POINTS)) : value,
                reference(variable, references));
        }).toList();
        return new PreviewRow(item.itemId(), item.ordinal(), item.itemRevision(), PreparationState.READY, item.reasonCode(),
            InputInvocationState.valueOf(resolution.invocationState().name()), resolution.applicability(), inputs,
            resolution.conditions().stream().map(value -> new ConditionMapping(value.inputName(), value.operator(), value.matched())).toList());
    }

    private static PreviewRow rejectedRow(EvaluatorBinding binding, PreparedItem item) {
        var inputs = binding.executionConfiguration().inputs().stream().map(input -> new InputMapping(
            input.name(), input.source(), input.required(), SourceValueState.valueOf(item.provenance()
                .getOrDefault(input.source(), PushEvaluatorInputResolver.SourceState.UNAVAILABLE).name()),
            "SOURCE_NOT_EVALUATED", item.state() == State.INVALID_SOURCE ? MappingState.INVALID_INPUT : MappingState.UNAVAILABLE_SOURCE,
            item.reasonCode(), ValueVisibility.UNAVAILABLE, null, reference(input, null))).toList();
        var conditions = binding.executionConfiguration().applicabilityPolicy() == null ? List.<ConditionMapping>of()
            : binding.executionConfiguration().applicabilityPolicy().conditions().stream()
                .map(value -> new ConditionMapping(value.inputName(), value.operator(), null)).toList();
        return new PreviewRow(item.itemId(), item.ordinal(), item.itemRevision(), PreparationState.valueOf(item.state().name()),
            item.reasonCode(), InputInvocationState.NOT_EVALUATED, null, inputs, conditions);
    }

    private static ReferenceSelection reference(InputVariable input, ResolvedReferences references) {
        if (input.source() != InputSource.PROJECT_REFERENCE) return null;
        var material = references == null ? null : references.materials().get(ReferenceKey.from(input));
        boolean available = material != null && material.contentState() == EvaluatorReferenceContentState.AVAILABLE;
        return new ReferenceSelection(input.referenceType(), input.referenceVersionId(), input.referenceEntryIds(),
            references == null ? ReferenceState.NOT_EVALUATED : available ? ReferenceState.AVAILABLE : ReferenceState.UNAVAILABLE,
            available ? material.referenceDigest() : null, available ? material.sourceEntryCount() : null,
            available ? material.entries().size() : null);
    }

    private static Preview view(Context context, StoredGlobalEvaluatorVersion version, EvaluatorBinding binding,
                                PreparedSelection selection, List<PreviewRow> rows) {
        return new Preview(VERSION, context.projectId(), binding.evaluatorCode(), version.versionId(), version.version(),
            new PreviewContext(context.profileId(), context.profileFamilyId(), context.profileVersion(), context.profileFingerprint(),
                context.publicationId(), context.publication().executionPlanDigest(), binding.definitionDigest()),
            new DatasetSelection(selection.revision().datasetId(), selection.revision().revisionId(), selection.revision().revisionNumber(),
                selection.revision().purpose().name()), PushEvaluatorInputResolver.VERSION, PushEvaluatorMappingSourceReader.VERSION,
            MAX_VALUE_CODE_POINTS, rows, Instant.now(), false, false);
    }

    private static PushQualityFailure unavailable(String code) { return new PushQualityFailure(UNPROCESSABLE_ENTITY, code); }
}
