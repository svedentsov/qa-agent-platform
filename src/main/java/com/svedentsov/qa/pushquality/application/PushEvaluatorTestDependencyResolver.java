package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceDependency;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;

/** Resolves exact dependencies after project authorization, without sending a prompt. */
@Component
public final class PushEvaluatorTestDependencyResolver {
    private final PushEvaluatorProjectReferenceResolver references;
    private final PushSemanticOllamaCapabilityProbe probe;
    private final PushSemanticTransportConfigurationPort transport;
    private final PushSemanticTaskContractRegistry contracts;
    private final PushEvaluatorLlmSettingsResolver llmSettings;
    private final PushSemanticRuntimeCapabilityPort runtimeCapabilities;

    @Autowired
    public PushEvaluatorTestDependencyResolver(PushEvaluatorProjectReferenceResolver references,
        PushSemanticOllamaCapabilityProbe probe, PushSemanticTransportConfigurationPort transport,
        PushSemanticTaskContractRegistry contracts,
        PushEvaluatorLlmSettingsResolver llmSettings,
        PushSemanticRuntimeCapabilityPort runtimeCapabilities) {
        this.references = Objects.requireNonNull(references);
        this.probe = Objects.requireNonNull(probe);
        this.transport = Objects.requireNonNull(transport);
        this.contracts = Objects.requireNonNull(contracts);
        this.llmSettings = Objects.requireNonNull(llmSettings);
        this.runtimeCapabilities = Objects.requireNonNull(runtimeCapabilities);
    }

    public Mono<PushEvaluatorTestDependencies> capture(PushEvaluatorExecutionMaterial material, StoredGlobalEvaluatorVersion version) {
        return capture(material, version, null, false);
    }

    /**
     * Revalidates immutable dependencies without consulting mutable project or
     * evaluator settings. This is the retry/resume path for an admitted job.
     */
    public Mono<Void> verifyFrozen(PushEvaluatorExecutionMaterial material,
        StoredGlobalEvaluatorVersion version,
        PushEvaluatorTestDependencies frozen) {
        Objects.requireNonNull(frozen, "frozen").requireMaterial(material);
        return capture(material, version, frozen.inference(), true)
            .filter(frozen::equals)
            .switchIfEmpty(Mono.error(failure("TEST_DEPENDENCIES_CHANGED")))
            .then();
    }

    /** Only the proven pre-execution recovery boundary may add observation to a new admission. */
    public Mono<PushEvaluatorTestDependencies> observeFrozenForRecovery(PushEvaluatorExecutionMaterial material,
        StoredGlobalEvaluatorVersion version, PushEvaluatorTestDependencies frozen) {
        if (frozen.inference() == null || frozen.inference().runtimeObservation() != null) {
            return Mono.error(failure("CONTROL_RECOVERY_UNOBSERVED_INFERENCE_REQUIRED"));
        }
        return verifyFrozen(material, version, frozen)
            .then(Mono.defer(() -> runtimeCapabilities.inspect(frozen.inference().modelName())))
            .timeout(Duration.ofSeconds(3))
            .switchIfEmpty(Mono.error(failure("TEST_MODEL_UNAVAILABLE")))
            .map(facts -> {
                var inference = PushSemanticResolvedInferenceManifest.observe(frozen.inference(), facts);
                var observation = inference.runtimeObservation();
                return new PushEvaluatorTestDependencies(frozen.snapshotVersion(), frozen.projectId(),
                    frozen.evaluatorVersionId(), frozen.materialFingerprint(), frozen.mechanism(), inference,
                    frozen.transport(), new PushEvaluatorTestDependencies.Capability(observation.observationVersion(),
                        observation.fingerprint()), frozen.references(), frozen.runtimeContracts(), null);
            }).onErrorMap(error -> error instanceof PushQualityFailure ? error : failure("TEST_MODEL_INCOMPATIBLE"));
    }

    private Mono<PushEvaluatorTestDependencies> capture(
        PushEvaluatorExecutionMaterial material,
        StoredGlobalEvaluatorVersion version,
        PushSemanticResolvedInferenceManifest.Manifest frozenInference,
        boolean reuseFrozenInference
    ) {
        return Mono.defer(() -> {
            if (material.bindings().size() != 1) throw failure("TEST_EXACT_VERSION_REQUIRED");
            var binding = material.bindings().getFirst();
            if (!binding.evaluatorVersionId().equals(version.versionId()) || binding.evaluatorVersion() != version.version()
                || !binding.evaluatorCode().equals(version.definition().evaluatorCode())) throw failure("TEST_EXACT_VERSION_REQUIRED");
            var registry = new LinkedHashMap<>(runtimeContracts(binding, contracts));
            registry.put("mappingSourceVersion", PushEvaluatorMappingSourceReader.VERSION);
            registry.put("datasetInputCsvVersion", com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputCsvWriter.VERSION);
            registry.put("candidateInputSchemaVersion", com.svedentsov.qa.pushquality.domain.PushCandidateInputContract.SCHEMA_VERSION);
            boolean llm = binding.executionConfiguration().mechanism() == ExecutionMechanism.LLM;
            if (reuseFrozenInference && llm != (frozenInference != null)) {
                throw failure("TEST_DEPENDENCIES_CHANGED");
            }
            var currentTransport = llm ? Objects.requireNonNull(transport.current()) : null;
            return references.resolveMaterialManifest(material.projectId(), material)
                .switchIfEmpty(Mono.error(failure("TEST_EXACT_REFERENCE_UNAVAILABLE"))).flatMap(resolved -> {
                var dependencies = resolved.stream().map(value -> new ReferenceDependency(value.reference().type(),
                    value.reference().versionId(), value.reference().entryIds(), ReferenceState.valueOf(value.state().name()),
                    value.contentDigest(), value.sourceEntryCount(), value.selectedEntryCount(), value.reasonCode())).toList();
                if (dependencies.stream().anyMatch(value -> value.state() != ReferenceState.AVAILABLE)) {
                    return Mono.error(failure("TEST_EXACT_REFERENCE_UNAVAILABLE"));
                }
                // Mono cannot carry null; keep deterministic and LLM assembly explicit.
                java.util.function.BiFunction<PushSemanticResolvedInferenceManifest.Manifest,
                    PushEvaluatorTestDependencies.Capability, PushEvaluatorTestDependencies> snapshot = (inference, capability) -> {
                    var frozen = new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION, material.projectId(),
                        binding.evaluatorVersionId(), PushEvaluatorTestDependencies.materialFingerprint(material),
                        binding.executionConfiguration().mechanism(), inference, currentTransport, capability, dependencies, registry, null);
                    frozen.requireMaterial(material);
                    return frozen;
                };
                if (!llm) {
                    return Mono.just(snapshot.apply(null, null));
                }
                return (reuseFrozenInference
                    ? frozenModel(frozenInference)
                    : currentModel(material, binding, version))
                    .map(model -> snapshot.apply(
                        model.inference(),
                        model.capability()
                    ));
            });
        }).onErrorMap(error -> error instanceof PushQualityFailure ? error : failure("TEST_DEPENDENCIES_UNAVAILABLE"));
    }

    private Mono<ResolvedModel> currentModel(
        PushEvaluatorExecutionMaterial material,
        EvaluatorBinding binding,
        StoredGlobalEvaluatorVersion version
    ) {
        return llmSettings.resolve(
                material.projectId(),
                binding.evaluatorCode(),
                version.modelConfiguration()
            )
            .flatMap(settings -> observeConfiguredModel(
                    binding,
                    version,
                    settings
                ));
    }

    private Mono<ResolvedModel> observeConfiguredModel(
        EvaluatorBinding binding,
        StoredGlobalEvaluatorVersion version,
        PushEvaluatorLlmSettingsResolver.ResolvedSettings settings
    ) {
        return Mono.defer(() -> runtimeCapabilities.inspect(
                settings.values().modelName()
            ))
            .timeout(Duration.ofSeconds(3))
            .switchIfEmpty(Mono.error(failure("TEST_MODEL_UNAVAILABLE")))
            .flatMap(facts -> {
                try {
                    var inference = PushSemanticResolvedInferenceManifest.resolve(
                        binding.taskType(),
                        version.modelConfiguration(),
                        settings,
                        facts
                    );
                    var observation = inference.runtimeObservation();
                    return Mono.just(new ResolvedModel(
                        inference,
                        new PushEvaluatorTestDependencies.Capability(
                            observation.observationVersion(),
                            observation.fingerprint()
                        )
                    ));
                } catch (IllegalArgumentException error) {
                    return Mono.error(failure("TEST_MODEL_INCOMPATIBLE"));
                }
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error : failure("TEST_MODEL_UNAVAILABLE"));
    }

    private Mono<ResolvedModel> frozenModel(
        PushSemanticResolvedInferenceManifest.Manifest inference
    ) {
        if (inference.runtimeObservation() == null) {
            return capability().map(value -> new ResolvedModel(
                inference,
                value
            ));
        }
        return Mono.defer(() -> runtimeCapabilities.inspect(
                inference.modelName()
            ))
            .timeout(Duration.ofSeconds(3))
            .switchIfEmpty(Mono.error(failure("TEST_MODEL_UNAVAILABLE")))
            .flatMap(facts -> {
                var observed = PushSemanticResolvedInferenceManifest
                    .RuntimeObservation.capture(facts);
                if (!observed.equals(inference.runtimeObservation())) {
                    return Mono.error(failure("TEST_MODEL_INCOMPATIBLE"));
                }
                return Mono.just(new ResolvedModel(
                    inference,
                    new PushEvaluatorTestDependencies.Capability(
                        observed.observationVersion(),
                        observed.fingerprint()
                    )
                ));
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error : failure("TEST_MODEL_UNAVAILABLE"));
    }

    private Mono<PushEvaluatorTestDependencies.Capability> capability() {
        return Mono.defer(probe::probe).timeout(Duration.ofSeconds(3))
            .switchIfEmpty(Mono.error(failure("TEST_MODEL_UNAVAILABLE")))
            .flatMap(value -> value.compatible() && value.runtimeFingerprint() != null
                ? Mono.just(new PushEvaluatorTestDependencies.Capability(value.profileVersion(), value.runtimeFingerprint()))
                : Mono.error(failure("TEST_MODEL_INCOMPATIBLE")))
            .onErrorMap(error -> error instanceof PushQualityFailure ? error : failure("TEST_MODEL_UNAVAILABLE"));
    }

    static Map<String, String> runtimeContracts(EvaluatorBinding binding, PushSemanticTaskContractRegistry contracts) {
        var result = new LinkedHashMap<String, String>();
        result.put("runtimeConfigurationVersion", binding.executionConfiguration().configurationVersion());
        result.put("runtimeConfigurationDigest", PushEvaluatorTestDependencies.runtimeConfigurationFingerprint(binding.executionConfiguration()));
        result.put("inputResolutionVersion", PushEvaluatorInputResolver.VERSION);
        result.put("promptCompilerVersion", PushEvaluatorPromptCompiler.VERSION);
        result.put("campaignContextVersion", com.svedentsov.qa.pushquality.domain.PushCampaignContextContracts.CURRENT_VERSION);
        result.put("deterministicRuleSetVersion", PushDeterministicRuleEngine.RULE_SET_VERSION);
        if (binding.executionConfiguration().mechanism() == ExecutionMechanism.LLM) {
            result.put("envelopeVersion", com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ENVELOPE_VERSION);
            result.put("batchSanitizerVersion", PushSemanticBatchSanitizer.VERSION);
            result.put("evidenceCanonicalizerVersion", PushSemanticEvidenceCanonicalizer.VERSION);
            var contract = contracts.require(binding.taskType(), binding.executionConfiguration().output().schemaVersion());
            result.put("rubricVersion", contract.rubric().rubricVersion());
            result.put("rubricDigest", contract.rubric().rubricDigest());
            result.put("outputContractVersion", contract.outputSchema().outputContractVersion());
            result.put("baseOutputSchemaDigest", contract.outputSchema().schemaDigest());
            result.put("scopedSchemaVersion", PushSemanticOutputSchemaRegistry.CONFIGURABLE_EVALUATOR_SCOPED_SCHEMA_VERSION);
            result.put("securityPolicyDigest", contract.securityPolicy().policyDigest());
        }
        return Map.copyOf(result);
    }

    private static PushQualityFailure failure(String code) { return new PushQualityFailure(UNPROCESSABLE_ENTITY, code); }

    private record ResolvedModel(
        PushSemanticResolvedInferenceManifest.Manifest inference,
        PushEvaluatorTestDependencies.Capability capability
    ) {
        private ResolvedModel {
            Objects.requireNonNull(inference, "inference");
            Objects.requireNonNull(capability, "capability");
        }
    }
}
