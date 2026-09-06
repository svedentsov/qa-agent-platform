package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticVersionSnapshot;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Resolves a run only from one immutable configurable profile publication.
 */
@Component
public final class DefaultPushProfileRuntimeSnapshotResolver
    implements PushProfileRuntimeSnapshotResolver {

    private static final String SNAPSHOT_VERSION =
        "push-profile-run-lineage-v2";
    private static final Duration CAPABILITY_TIMEOUT = Duration.ofSeconds(5);

    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorLlmSettingsResolver settings;
    private final PushSemanticRuntimeCapabilityPort runtimeCapabilities;

    @org.springframework.beans.factory.annotation.Autowired
    public DefaultPushProfileRuntimeSnapshotResolver(
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorLlmSettingsResolver settings,
        PushSemanticRuntimeCapabilityPort runtimeCapabilities
    ) {
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.runtimeCapabilities = Objects.requireNonNull(
            runtimeCapabilities,
            "runtimeCapabilities"
        );
    }

    @Override
    public Mono<ProfileRuntimeSnapshot> resolveConfigurable(
        UUID projectId,
        StoredPublication stored,
        SemanticVersionSnapshot runtime,
        Instant capturedAt
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(stored, "publication");
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(capturedAt, "capturedAt");
        var publication = stored.publication();
        if (!projectId.equals(publication.projectId())
            || !publication.hasStandaloneRuntimeConfiguration()) {
            return Mono.error(new IllegalArgumentException(
                "Configurable evaluator publication is invalid"
            ));
        }
        var configuration = publication.runtimeConfiguration();
        return captureInference(projectId, publication.bindings())
            .map(inference -> new ProfileRuntimeSnapshot(
                SNAPSHOT_VERSION,
                publication.profileId(),
                configuration.profileFamilyId(),
                Math.toIntExact(publication.profileVersion()),
                configuration.profileSchemaVersion(),
                configuration.profileConfigFingerprint(),
                configuration.requestedAiMode(),
                configuration.requestedAiMode(),
                capturedAt,
                configuration.scorePolicy(),
                publication,
                inference
            ));
    }

    /** Builds an already-admitted control snapshot; no mutable defaults or provider calls. */
    public static ProfileRuntimeSnapshot frozenControlSnapshot(UUID projectId, StoredPublication stored,
        PushEvaluatorTestDependencies dependencies, Instant capturedAt) {
        var publication=Objects.requireNonNull(stored,"publication").publication();
        if (!projectId.equals(publication.projectId()) || publication.bindings().size()!=1
            || !publication.hasStandaloneRuntimeConfiguration()) {
            throw new IllegalArgumentException("Exact control publication is invalid");
        }
        Objects.requireNonNull(dependencies,"dependencies")
            .requireMaterial(PushEvaluatorExecutionMaterial.fromPublication(publication));
        var binding=publication.bindings().getFirst();
        Map<String,PushSemanticResolvedInferenceManifest.Manifest> inference=dependencies.inference()==null ? Map.of()
            :Map.of("evaluator-version:"+binding.evaluatorVersionId()+":"+binding.evaluatorVersion(),dependencies.inference());
        var configuration=publication.runtimeConfiguration();
        return new ProfileRuntimeSnapshot(SNAPSHOT_VERSION,publication.profileId(),configuration.profileFamilyId(),
            Math.toIntExact(publication.profileVersion()),configuration.profileSchemaVersion(),configuration.profileConfigFingerprint(),
            configuration.requestedAiMode(),configuration.requestedAiMode(),capturedAt,configuration.scorePolicy(),publication,inference);
    }

    private Mono<Map<String, PushSemanticResolvedInferenceManifest.Manifest>>
    captureInference(
        UUID projectId,
        List<EvaluatorBinding> bindings
    ) {
        List<EvaluatorBinding> modelBindings = List.copyOf(bindings).stream()
            .filter(binding -> binding.taskType()
                == CONFIGURABLE_EVALUATOR_EXECUTE)
            .filter(binding -> binding.executionConfiguration().mechanism()
                == ExecutionMechanism.LLM)
            .sorted(Comparator.comparing(EvaluatorBinding::evaluatorCode))
            .toList();
        if (modelBindings.isEmpty()) {
            return Mono.just(Map.of());
        }
        return Flux.fromIterable(modelBindings)
            .concatMap(this::resolveModelConfiguration)
            .collectList()
            .flatMap(materials -> {
                LinkedHashMap<String, ModelConfiguration> fallbacks =
                    new LinkedHashMap<>();
                materials.forEach(material -> fallbacks.put(
                    material.binding().evaluatorCode(),
                    material.modelConfiguration()
                ));
                return settings.resolveAll(projectId, fallbacks)
                    .flatMap(resolved -> inspectModels(resolved)
                        .map(runtime -> manifests(
                            materials,
                            resolved,
                            runtime
                        )));
            });
    }

    private Mono<BindingModel> resolveModelConfiguration(
        EvaluatorBinding binding
    ) {
        return evaluators.findVersion(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
            )
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Published evaluator version is unavailable"
            )))
            .map(version -> bindingModel(binding, version));
    }

    private static BindingModel bindingModel(
        EvaluatorBinding binding,
        StoredGlobalEvaluatorVersion version
    ) {
        if (!binding.evaluatorCode().equals(
                version.definition().evaluatorCode()
            )
            || !binding.familyCode().equals(
                version.definition().familyCode()
            )
            || !binding.evaluatorVersionId().equals(version.versionId())
            || binding.evaluatorVersion() != version.version()
            || !Objects.equals(binding.promptDigest(), version.promptDigest())
            || !PushGlobalEvaluatorBindingConfiguration
                .matchesPublishedBinding(
                    version.runtimeConfiguration(),
                    binding.executionConfiguration()
                )) {
            throw new IllegalStateException(
                "Published evaluator model material changed"
            );
        }
        return new BindingModel(binding, version.modelConfiguration());
    }

    private Mono<Map<String, PushSemanticRuntimeCapabilityPort.RuntimeFacts>>
    inspectModels(
        Map<String, PushEvaluatorLlmSettingsResolver.ResolvedSettings> resolved
    ) {
        List<String> models = resolved.values().stream()
            .map(value -> value.values().modelName())
            .distinct()
            .sorted()
            .toList();
        return Flux.fromIterable(models)
            .concatMap(model -> runtimeCapabilities.inspect(model)
                .timeout(CAPABILITY_TIMEOUT)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "Selected evaluator model returned no runtime facts"
                )))
                .map(facts -> Map.entry(model, facts)))
            .collectList()
            .map(entries -> {
                LinkedHashMap<String,
                    PushSemanticRuntimeCapabilityPort.RuntimeFacts> result =
                    new LinkedHashMap<>();
                entries.forEach(entry -> result.put(
                    entry.getKey(),
                    entry.getValue()
                ));
                return Map.copyOf(result);
            });
    }

    private static Map<String,
        PushSemanticResolvedInferenceManifest.Manifest> manifests(
        List<BindingModel> materials,
        Map<String, PushEvaluatorLlmSettingsResolver.ResolvedSettings> settings,
        Map<String, PushSemanticRuntimeCapabilityPort.RuntimeFacts> runtime
    ) {
        LinkedHashMap<String,
            PushSemanticResolvedInferenceManifest.Manifest> result =
            new LinkedHashMap<>();
        for (BindingModel material : materials) {
            EvaluatorBinding binding = material.binding();
            var resolved = Objects.requireNonNull(
                settings.get(binding.evaluatorCode()),
                "resolvedSettings"
            );
            var facts = Objects.requireNonNull(
                runtime.get(resolved.values().modelName()),
                "runtimeFacts"
            );
            String coordinate = "evaluator-version:"
                + binding.evaluatorVersionId() + ":"
                + binding.evaluatorVersion();
            if (result.put(
                coordinate,
                PushSemanticResolvedInferenceManifest.resolve(
                    CONFIGURABLE_EVALUATOR_EXECUTE,
                    material.modelConfiguration(),
                    resolved,
                    facts
                )
            ) != null) {
                throw new IllegalStateException(
                    "Published evaluator inference identity is duplicated"
                );
            }
        }
        return java.util.Collections.unmodifiableMap(result);
    }

    private record BindingModel(
        EvaluatorBinding binding,
        ModelConfiguration modelConfiguration
    ) {
        private BindingModel {
            Objects.requireNonNull(binding, "binding");
            Objects.requireNonNull(modelConfiguration, "modelConfiguration");
        }
    }

}
