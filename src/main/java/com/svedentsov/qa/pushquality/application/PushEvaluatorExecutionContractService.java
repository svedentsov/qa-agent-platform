package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContextReader.Context;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.*;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MODEL_BINDING_VERSION;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/** Read-only exact publication preview. No source, dispatch, quota or approval ports. */
@Service
public final class PushEvaluatorExecutionContractService {
    private final PushEvaluatorExecutionContextReader contexts;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorPromptCompiler compiler;
    private final PushEvaluatorPromptLineageCompiler lineage;
    private final PushEvaluatorProjectReferenceResolver references;
    private final PushSemanticOllamaCapabilityProbe probe;
    private final PushSemanticTaskContractRegistry contracts;
    private final PushSemanticTransportConfigurationPort transport;
    private final ObjectMapper mapper;
    private final Clock clock;

    @Autowired
    public PushEvaluatorExecutionContractService(
        PushEvaluatorExecutionContextReader contexts, PushGlobalEvaluatorPort evaluators,
        PushEvaluatorPromptCompiler compiler, PushEvaluatorPromptLineageCompiler lineage,
        PushEvaluatorProjectReferenceResolver references, PushSemanticOllamaCapabilityProbe probe,
        PushSemanticTaskContractRegistry contracts, PushSemanticTransportConfigurationPort transport, ObjectMapper mapper
    ) {
        this(contexts, evaluators, compiler, lineage, references, probe, contracts, transport, mapper, Clock.systemUTC());
    }

    PushEvaluatorExecutionContractService(
        PushEvaluatorExecutionContextReader contexts, PushGlobalEvaluatorPort evaluators,
        PushEvaluatorPromptCompiler compiler, PushEvaluatorPromptLineageCompiler lineage,
        PushEvaluatorProjectReferenceResolver references, PushSemanticOllamaCapabilityProbe probe,
        PushSemanticTaskContractRegistry contracts, PushSemanticTransportConfigurationPort transport, ObjectMapper mapper, Clock clock
    ) {
        this.contexts = Objects.requireNonNull(contexts);
        this.evaluators = Objects.requireNonNull(evaluators);
        this.compiler = Objects.requireNonNull(compiler);
        this.lineage = Objects.requireNonNull(lineage);
        this.references = Objects.requireNonNull(references);
        this.probe = Objects.requireNonNull(probe);
        this.contracts = Objects.requireNonNull(contracts);
        this.transport = Objects.requireNonNull(transport);
        this.mapper = Objects.requireNonNull(mapper);
        this.clock = Objects.requireNonNull(clock);
    }

    public Mono<ExecutionContract> read(UUID projectId, String evaluatorCode, UUID versionId,
                                         UUID profileId, long profileVersion) {
        return Mono.defer(() -> {
            String code;
            try {
                code = com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
                Objects.requireNonNull(versionId);
            } catch (IllegalArgumentException | NullPointerException invalid) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST, "EVALUATOR_EXECUTION_CONTRACT_TARGET_INVALID"));
            }
            // Context reader authorizes project + PROFILE_READ and exact profile first.
            return contexts.read(projectId, profileId, profileVersion).flatMap(context -> {
                context.requireExactEvaluator(code, versionId);
                return evaluators.findVersion(code, versionId)
                    .filter(version -> code.equals(version.definition().evaluatorCode()) && versionId.equals(version.versionId()))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND")))
                    .flatMap(version -> resolve(context, version));
            });
        });
    }

    private Mono<ExecutionContract> resolve(Context context, StoredGlobalEvaluatorVersion version) {
        EvaluatorBinding binding = context.publication() == null ? null : context.publication().bindings().stream()
            .filter(value -> value.evaluatorVersionId().equals(version.versionId())
                && value.evaluatorCode().equals(version.definition().evaluatorCode())).findFirst().orElseThrow();
        if (context.unavailableReason() != null) {
            return Mono.just(view(context, version, binding, null, unavailable("CONTEXT_UNAVAILABLE"),
                List.of(), Map.of(), List.of(context.unavailableReason())));
        }
        try {
            PushEvaluatorSavedBindingValidator.require(version, Objects.requireNonNull(binding), compiler);
        } catch (IllegalArgumentException | IllegalStateException | PushQualityFailure invalid) {
            return Mono.just(view(context, version, binding, null, unavailable("BINDING_UNAVAILABLE"),
                List.of(), Map.of(), List.of("EVALUATOR_BINDING_MATERIAL_MISMATCH")));
        }
        boolean llm = binding.executionConfiguration().mechanism() == ExecutionMechanism.LLM;
        Mono<Boolean> exactPrompt = llm
            ? Mono.defer(() -> lineage.resolveEvaluator(context.projectId(), context.publication(), binding.evaluatorCode()))
                .map(instruction -> binding.promptVersion().equals(instruction.versionBinding())
                    && binding.promptDigest().equals(instruction.promptDigest())
                    && version.compiledPrompt().equals(instruction.rawInstruction())
                    && version.modelConfiguration().equals(instruction.modelConfiguration()))
                .defaultIfEmpty(false).onErrorReturn(false)
            : Mono.just(true);
        return exactPrompt.flatMap(valid -> {
            if (!valid) {
                return Mono.just(view(context, version, binding, null, unavailable("PROMPT_LINEAGE_UNAVAILABLE"),
                    List.of(), Map.of(), List.of("EVALUATOR_PROMPT_LINEAGE_MISMATCH")));
            }
            InferenceConfiguration inference = llm ? inference(version, binding) : null;
            Map<String, String> registry;
            try {
                registry = runtimeContracts(binding);
            } catch (IllegalArgumentException invalid) {
                return Mono.just(view(context, version, binding, inference, unavailable("RUNTIME_CONTRACT_UNAVAILABLE"),
                    List.of(), Map.of(), List.of("RUNTIME_CONTRACT_UNAVAILABLE")));
            }
            Mono<ModelObservation> observation = llm ? observeModel()
                : Mono.just(new ModelObservation(ObservationState.NOT_USED, null, null, List.of()));
            return Mono.zip(references.resolveManifest(context.projectId(), context.publication(), binding.evaluatorCode()), observation)
                .map(pair -> {
                    List<ReferenceDependency> dependencies = pair.getT1().stream().map(value -> new ReferenceDependency(
                        value.reference().type(), value.reference().versionId(), value.reference().entryIds(),
                        ReferenceState.valueOf(value.state().name()), value.contentDigest(), value.sourceEntryCount(),
                        value.selectedEntryCount(), value.reasonCode()))
                        .sorted(Comparator.comparing((ReferenceDependency value) -> value.type().name())
                            .thenComparing(value -> value.versionId().toString())
                            .thenComparing(value -> value.selectedEntryIds().toString())).toList();
                    var blockers = new ArrayList<String>();
                    dependencies.stream().filter(value -> value.state() == ReferenceState.UNAVAILABLE)
                        .map(ReferenceDependency::reasonCode).distinct().forEach(blockers::add);
                    if (pair.getT2().state() == ObservationState.UNAVAILABLE) blockers.add("MODEL_OBSERVATION_UNAVAILABLE");
                    if (pair.getT2().state() == ObservationState.INCOMPATIBLE) blockers.add("MODEL_RUNTIME_INCOMPATIBLE");
                    return view(context, version, binding, inference, pair.getT2(), dependencies, registry, blockers);
                });
        });
    }

    private Map<String, String> runtimeContracts(EvaluatorBinding binding) {
        return PushEvaluatorTestDependencyResolver.runtimeContracts(binding, contracts);
    }

    private Mono<ModelObservation> observeModel() {
        return Mono.defer(probe::probe).timeout(Duration.ofSeconds(3)).map(value -> {
            if (value.runtimeFingerprint() == null || value.mismatches().contains(
                PushSemanticOllamaCapabilityProbe.ProbeMismatch.PROBE_UNAVAILABLE)) return unavailable("PROBE_UNAVAILABLE");
            return new ModelObservation(value.compatible() ? ObservationState.AVAILABLE : ObservationState.INCOMPATIBLE,
                value.profileVersion(), value.runtimeFingerprint(), value.mismatches().stream().map(Enum::name).toList());
        }).defaultIfEmpty(unavailable("PROBE_UNAVAILABLE")).onErrorReturn(unavailable("PROBE_UNAVAILABLE"));
    }

    private static ModelObservation unavailable(String reason) {
        return new ModelObservation(ObservationState.UNAVAILABLE, null, null, List.of(reason));
    }

    private static InferenceConfiguration inference(StoredGlobalEvaluatorVersion version, EvaluatorBinding binding) {
        var value = PushSemanticResolvedInferenceManifest.resolve(binding.taskType(), version.modelConfiguration());
        var observed = value.runtimeObservation();
        var runtimeObservation = observed == null ? null
            : new RuntimeObservation(
                observed.observationVersion(), observed.runtimeVersion(),
                observed.modelName(), observed.reportedManifestDigest(),
                observed.modelFamily(), observed.parameterSize(),
                observed.quantization(), observed.nativeContextTokens(),
                observed.capabilities().stream().sorted().toList(),
                observed.fingerprint()
            );
        return new InferenceConfiguration(value.manifestVersion(), value.runtimePolicyVersion(), value.taskType(), value.provider(),
            value.modelName(), value.modelSource(), value.projectDefaultModelRevision(), value.projectDefaultModelRevisionStatus(),
            value.maxOutputTokens(), value.options(), value.providerTimeoutPolicyMillis(), value.structuredOutputMode(),
            value.toolsEnabled(), value.streamEnabled(), runtimeObservation,
            value.manifestDigest());
    }

    private ExecutionContract view(Context context, StoredGlobalEvaluatorVersion version, EvaluatorBinding binding,
                                   InferenceConfiguration inference, ModelObservation observation,
                                   List<ReferenceDependency> dependencies, Map<String, String> registry, List<String> blockers) {
        TransportConfiguration currentTransport = null;
        blockers = new ArrayList<>(blockers);
        if (inference != null) {
            try {
                currentTransport = Objects.requireNonNull(transport.current());
            } catch (RuntimeException unavailable) {
                blockers.add("TRANSPORT_CONFIGURATION_UNAVAILABLE");
            }
        }
        var publication = context.publication();
        var summary = new ExecutionContext(ContextSource.valueOf(context.source().name()), context.profileId(), context.profileFamilyId(),
            context.profileVersion(), context.profileFingerprint(), context.publicationId(), context.snapshotId(),
            publication == null ? null : publication.publicationVersion(), publication == null ? null : publication.executionPlanDigest(),
            binding == null ? null : binding.definitionDigest(), context.unavailableReason());
        var saved = new SavedConfiguration(version.contentDigest(), version.promptDigest(),
            new ModelBinding(ModelBindingMode.PROJECT_DEFAULT, null, MODEL_BINDING_VERSION),
            version.modelConfiguration(), version.runtimeConfiguration());
        String fingerprint = null;
        if (blockers.isEmpty()) {
            var fields = new LinkedHashMap<String, Object>();
            fields.put("fingerprintVersion", FINGERPRINT_VERSION);
            fields.put("projectId", context.projectId());
            fields.put("evaluatorCode", version.definition().evaluatorCode());
            fields.put("evaluatorVersionId", version.versionId());
            fields.put("evaluatorVersion", version.version());
            fields.put("context", summary);
            fields.put("saved", saved);
            fields.put("effectiveRuntime", binding.executionConfiguration());
            fields.put("resolvedInference", inference);
            fields.put("currentTransport", currentTransport);
            fields.put("modelObservation", observation);
            fields.put("references", dependencies);
            fields.put("runtimeContracts", registry);
            fingerprint = PushEvaluatorConfigurationFingerprint.digest(mapper, fields);
        }
        return new ExecutionContract(VERSION, ContractKind.CURRENT_DEPENDENCY_PREVIEW,
            blockers.isEmpty() ? ResolutionStatus.RESOLVED : ResolutionStatus.PARTIAL,
            context.projectId(), version.definition().evaluatorCode(), version.versionId(), version.version(), summary, saved,
            binding == null ? null : binding.executionConfiguration(), inference, currentTransport, observation, dependencies, registry,
            FINGERPRINT_VERSION, fingerprint, blockers, clock.instant(), false, false);
    }
}
