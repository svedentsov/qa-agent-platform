package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Materializes a server-read version; project authorization belongs to the caller. */
@Component
public final class PushEvaluatorSavedVersionMaterialFactory {
    private final PushEvaluatorPromptCompiler compiler;
    private final PushEvaluatorPromptLineageCompiler lineage;

    public PushEvaluatorSavedVersionMaterialFactory(PushEvaluatorPromptCompiler compiler,
                                                     PushEvaluatorPromptLineageCompiler lineage) {
        this.compiler = Objects.requireNonNull(compiler);
        this.lineage = Objects.requireNonNull(lineage);
    }

    /**
     * Canonical comparison material for a server-read historical binding.
     * This does not replace publication execution material or attest past runtime
     * dependencies: callers must capture those at execution time separately.
     */
    public Mono<PushEvaluatorExecutionMaterial> freezeBinding(UUID projectId,
        StoredGlobalEvaluatorVersion version, EvaluatorBinding historicalBinding) {
        return Mono.defer(() -> {
            Objects.requireNonNull(historicalBinding, "historicalBinding");
            PushEvaluatorSavedBindingValidator.require(version, historicalBinding, compiler);
            if (historicalBinding.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE) {
                return Mono.error(new IllegalStateException("Exact evaluator semantic task changed"));
            }
            if (!Objects.equals(historicalBinding.promptVersion(),
                "global-evaluator-version:" + version.versionId() + ":" + version.version())) {
                return Mono.error(new IllegalStateException("Exact evaluator prompt version changed"));
            }
            Map<ReferenceType, UUID> references = new LinkedHashMap<>();
            Map<ReferenceType, List<UUID>> entries = new LinkedHashMap<>();
            historicalBinding.executionConfiguration().inputs().stream()
                .filter(input -> input.source() == InputSource.PROJECT_REFERENCE)
                .forEach(input -> {
                    references.put(input.referenceType(), input.referenceVersionId());
                    entries.put(input.referenceType(), input.referenceEntryIds());
                });
            return freeze(projectId, version, references, entries);
        });
    }

    /**
     * Admission for an actual publication must keep its exact binding identity.
     * The canonical saved-version representation above is for comparisons, not
     * a replacement for the publication that the operational worker executes.
     */
    public Mono<PushEvaluatorExecutionMaterial> freezeExecutionBinding(UUID projectId,
        StoredGlobalEvaluatorVersion version, EvaluatorBinding binding) {
        return freezeBinding(projectId, version, binding)
            .then(lineage.capture(projectId, List.of(binding)))
            .switchIfEmpty(Mono.error(new IllegalStateException("Exact execution prompt lineage is unavailable")))
            .map(captured -> new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,
                projectId, List.of(binding), captured));
    }

    public Mono<PushEvaluatorExecutionMaterial> freeze(UUID projectId, StoredGlobalEvaluatorVersion version,
        Map<ReferenceType, UUID> referenceVersions, Map<ReferenceType, List<UUID>> referenceEntries) {
        return Mono.defer(() -> {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(version, "version");
            var runtime = PushGlobalEvaluatorBindingConfiguration.bind(version, referenceVersions, referenceEntries);
            // Saved-version scope pins the immutable artifact digest here. The
            // enclosing material lineage also pins runtime/reference mappings.
            // Do not reuse the historical profile-binding digest, which included
            // mutable definitionRevision and record.toString(). Existing profile
            // publications retain their own digest unchanged.
            var binding = new EvaluatorBinding(version.definition().evaluatorCode(), version.definition().familyCode(),
                CONFIGURABLE_EVALUATOR_EXECUTE, version.versionId(), version.version(), version.contentDigest(),
                "global-evaluator-version:" + version.versionId() + ":" + version.version(), version.promptDigest(), runtime);
            PushEvaluatorSavedBindingValidator.require(version, binding, compiler);
            return lineage.capture(projectId, List.of(binding)).switchIfEmpty(Mono.error(
                new IllegalStateException("Saved evaluator prompt lineage is unavailable")))
                .map(captured -> new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,
                    projectId, List.of(binding), captured))
                .flatMap(material -> runtime.mechanism() != ExecutionMechanism.LLM ? Mono.just(material)
                    : lineage.resolveInstruction(projectId, material, binding.evaluatorCode())
                        .filter(instruction -> binding.promptVersion().equals(instruction.versionBinding())
                            && version.promptDigest().equals(instruction.promptDigest())
                            && version.compiledPrompt().equals(instruction.rawInstruction())
                            && version.modelConfiguration().equals(instruction.modelConfiguration()))
                        .switchIfEmpty(Mono.error(new IllegalStateException("Saved evaluator prompt material changed")))
                        .thenReturn(material));
        });
    }
}
