package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader.DeterministicRuleIdentity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ReferenceEvidence;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Resolves only immutable audit-pinned authority and source content for rerun work. */
@Component
public final class PushEvaluatorRerunExecutionContextReader {

    private final PushEvaluationContextReader contexts;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorSavedVersionMaterialFactory materials;
    private final PushSemanticTaskContractRegistry taskContracts;
    private final PushArtifactStorePort artifacts;
    private final PushReferenceSnapshotPort referenceSnapshots;
    private final PushReferenceEvaluationEngine referenceEngine;

    public PushEvaluatorRerunExecutionContextReader(
        PushEvaluationContextReader contexts,
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorSavedVersionMaterialFactory materials,
        PushSemanticTaskContractRegistry taskContracts,
        PushArtifactStorePort artifacts,
        PushReferenceSnapshotPort referenceSnapshots,
        PushReferenceEvaluationEngine referenceEngine
    ) {
        this.contexts = Objects.requireNonNull(contexts, "contexts");
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.materials = Objects.requireNonNull(materials, "materials");
        this.taskContracts = Objects.requireNonNull(taskContracts, "taskContracts");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.referenceSnapshots = Objects.requireNonNull(
            referenceSnapshots, "referenceSnapshots"
        );
        this.referenceEngine = Objects.requireNonNull(referenceEngine, "referenceEngine");
    }

    public Mono<FrozenEvaluator> freeze(
        UUID projectId,
        UUID sourceRunId,
        String evaluatorCode
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(sourceRunId, "sourceRunId");
        String code = com.svedentsov.qa.pushquality.domain
            .PushEvaluatorRerunContracts.evaluatorCode(evaluatorCode);
        return contexts.loadCompletedEvaluationContext(projectId, sourceRunId)
            .filter(context -> projectId.equals(context.projectId())
                && sourceRunId.equals(context.runId()))
            .switchIfEmpty(Mono.error(unavailable()))
            .flatMap(context -> {
                var semantic = context.batchSemantic();
                var runtime = semantic == null ? null : semantic.profileRuntime();
                if (semantic == null || runtime == null
                    || runtime.evaluatorPublication() == null
                    || !semantic.retentionDeadline().isAfter(Instant.now())) {
                    return Mono.error(unavailable());
                }
                List<EvaluatorBinding> matching = runtime.evaluatorPublication()
                    .bindings().stream()
                    .filter(binding -> code.equals(binding.evaluatorCode()))
                    .toList();
                if (matching.size() != 1) {
                    return Mono.error(unavailable());
                }
                EvaluatorBinding binding = matching.getFirst();
                if (binding.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE) {
                    return Mono.error(unavailable());
                }
                return evaluators.findVersion(code, binding.evaluatorVersionId())
                    .filter(version -> exactVersion(version, binding))
                    .switchIfEmpty(Mono.error(unavailable()))
                    .flatMap(version -> materials.freezeExecutionBinding(
                        projectId, version, binding
                    ).map(material -> new FrozenEvaluator(
                        pinned(context, binding, version, material),
                        semantic.retentionDeadline()
                    )));
            });
    }

    public Mono<SemanticContentItem> loadItem(ClaimedTarget target) {
        ClaimedTarget required = Objects.requireNonNull(target, "target");
        if (!required.retentionDeadline().isAfter(Instant.now())) {
            return Mono.error(unavailable());
        }
        UUID contentArtifactRunId;
        try {
            contentArtifactRunId = contentArtifactRunId(required);
        } catch (IllegalArgumentException error) {
            return Mono.error(unavailable());
        }
        return artifacts.readContentRevision(
                required.projectId(),
                contentArtifactRunId,
                required.contentArtifactLocator()
            )
            .switchIfEmpty(Mono.error(unavailable()))
            .flatMap(content -> Mono.zip(
                    contexts.loadCompletedEvaluationContext(
                        required.projectId(), required.sourceRunId()
                    ),
                    contexts.loadDeterministicRuleIdentities(
                        required.projectId(), required.sourceRunId(),
                        required.sourceRowEvaluationId()
                    ),
                    referenceSnapshots.findBoundToRun(
                            required.projectId(), required.sourceRunId()
                        )
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty())
                )
                .filter(tuple -> required.projectId().equals(tuple.getT1().projectId())
                    && required.sourceRunId().equals(tuple.getT1().runId())
                    && tuple.getT1().batchSemantic() != null
                    && tuple.getT1().batchSemantic().retentionDeadline()
                        .isAfter(Instant.now()))
                .switchIfEmpty(Mono.error(unavailable()))
                .flatMap(tuple -> makeItem(
                    required, content, tuple.getT1(), tuple.getT2(), tuple.getT3()
                )));
    }

    private static UUID contentArtifactRunId(ClaimedTarget target) {
        String locator = target.contentArtifactLocator();
        String projectPrefix = "pushquality://projects/" + target.projectId()
            + "/runs/";
        if (!locator.startsWith(projectPrefix)) {
            throw new IllegalArgumentException("content artifact locator scope is invalid");
        }
        String[] coordinates = locator.substring(projectPrefix.length())
            .split("/", -1);
        if (coordinates.length != 3 || !"normalized".equals(coordinates[1])) {
            throw new IllegalArgumentException("content artifact locator shape is invalid");
        }
        UUID runId = UUID.fromString(coordinates[0]);
        UUID rowId = UUID.fromString(coordinates[2]);
        if (!runId.toString().equals(coordinates[0])
            || !rowId.toString().equals(coordinates[2])) {
            throw new IllegalArgumentException("content artifact locator is not canonical");
        }
        return runId;
    }

    private Mono<SemanticContentItem> makeItem(
        ClaimedTarget target,
        NormalizedContent content,
        EvaluationContext context,
        List<DeterministicRuleIdentity> persistedRules,
        Optional<com.svedentsov.qa.pushquality.domain.PushReferenceContracts.BoundReferenceSnapshot> boundReference
    ) {
        String actualHash = com.svedentsov.qa.pushquality.domain
            .PushContentFingerprints.normalizedContentHash(content);
        if (!target.contentHash().equals(actualHash)) {
            return Mono.error(unavailable());
        }
        if (persistedRules.stream().map(DeterministicRuleIdentity::ruleCode)
            .distinct().count() != persistedRules.size()) {
            return Mono.error(unavailable());
        }
        var referenceResult = boundReference
            .map(snapshot -> referenceEngine.evaluate(snapshot, content))
            .orElseGet(com.svedentsov.qa.pushquality.application
                .PushReferenceEvaluationEngine.EvaluationResult::empty);
        Set<String> persistedReferenceRules = persistedRules.stream()
            .filter(rule -> PushReferenceEvaluationEngine.EVALUATOR_CODES
                .contains(rule.ruleCode()))
            .map(rule -> rule.ruleCode() + "|" + rule.ruleVersion())
            .collect(Collectors.toUnmodifiableSet());
        Set<String> regeneratedReferenceRules = referenceResult.findings()
            .stream()
            .map(rule -> rule.ruleCode() + "|" + rule.ruleVersion())
            .collect(Collectors.toUnmodifiableSet());
        if (!persistedReferenceRules.equals(regeneratedReferenceRules)) {
            return Mono.error(unavailable());
        }
        List<String> existingSignals = persistedRules.stream()
            .map(DeterministicRuleIdentity::ruleCode)
            .distinct()
            .sorted()
            .limit(32)
            .toList();
        String campaign = context.batchSemantic().campaignContext();
        return Mono.just(new SemanticContentItem(
            target.targetId().toString(),
            target.contentHash(),
            content.title(),
            content.description(),
            PushSemanticDeterministicSignalEnricher.enrich(
                existingSignals, content.title(), content.description()
            ),
            referenceResult.referenceEvidence(),
            campaign,
            content.hasInsight() ? content.insightTitle() : null,
            content.hasInsight() ? content.insightDescription() : null
        ));
    }

    private PushEvaluatorRerunPort.PinnedEvaluator pinned(
        EvaluationContext context,
        EvaluatorBinding binding,
        StoredGlobalEvaluatorVersion version,
        PushEvaluatorExecutionMaterial material
    ) {
        var taskContract = taskContracts.require(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            binding.executionConfiguration().output().schemaVersion()
        );
        boolean llm = binding.executionConfiguration().mechanism()
            == ExecutionMechanism.LLM;
        String coordinate = "evaluator-version:" + binding.evaluatorVersionId()
            + ":" + binding.evaluatorVersion();
        PushSemanticResolvedInferenceManifest.Manifest inference = llm
            ? context.batchSemantic().profileRuntime()
                .evaluatorInferenceManifests().get(coordinate)
            : null;
        if (llm && (inference == null
            || inference.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE)) {
            throw unavailable();
        }
        String modelCapabilityVersion;
        String modelFingerprint;
        if (!llm) {
            modelCapabilityVersion = "NOT_USED";
            modelFingerprint = PushSemanticPromptEnvelopeFactory.rawSha256(
                "push-evaluator-test-no-model-v1"
            );
        } else if (inference.runtimeObservation() != null) {
            modelCapabilityVersion = inference.runtimeObservation()
                .observationVersion();
            modelFingerprint = inference.runtimeObservation().fingerprint();
        } else {
            var sourcePins = context.batchSemantic().versions();
            if (!sourcePins.available()) throw unavailable();
            modelCapabilityVersion = sourcePins.modelCapabilityProfileVersion();
            modelFingerprint = sourcePins.modelFingerprint();
        }
        var versions = new PushSemanticBatchVersions(
            coordinate,
            material.promptLineage().promptVersion(),
            material.promptLineage().promptDigest(),
            taskContract.rubric().rubricVersion(),
            taskContract.rubric().rubricDigest(),
            taskContract.outputSchema().outputContractVersion(),
            taskContract.outputSchema().schemaDigest(),
            modelCapabilityVersion,
            modelFingerprint,
            PushSemanticBatchSanitizer.VERSION,
            PushRowSemanticWorkflowFacade.REFERENCE_SNAPSHOT_VERSION,
            inference
        );
        String configFingerprint = com.svedentsov.qa.pushquality.domain
            .PushOperationContracts.framedFingerprint(
                "push-evaluator-rerun-config-v1",
                context.projectId().toString(),
                context.runId().toString(),
                context.configFingerprint(),
                binding.evaluatorCode(),
                binding.evaluatorVersionId().toString(),
                Integer.toString(binding.evaluatorVersion()),
                binding.definitionDigest(),
                material.promptLineage().evaluatorBindingDigest(),
                material.promptLineage().promptDigest(),
                versions.evaluationProfileVersion(),
                versions.promptVersion(),
                versions.promptDigest(),
                versions.rubricVersion(),
                versions.rubricDigest(),
                versions.outputSchemaVersion(),
                versions.outputSchemaDigest(),
                versions.modelCapabilityProfileVersion(),
                versions.modelFingerprint(),
                inference == null ? "" : inference.manifestDigest()
            );
        return new PushEvaluatorRerunPort.PinnedEvaluator(
            context.projectId(), binding.evaluatorCode(), version.versionId(),
            version.version(), binding.definitionDigest(), configFingerprint,
            material, versions
        );
    }

    private static boolean exactVersion(
        StoredGlobalEvaluatorVersion version,
        EvaluatorBinding binding
    ) {
        return version != null
            && version.versionId().equals(binding.evaluatorVersionId())
            && version.version() == binding.evaluatorVersion()
            && version.definition().evaluatorCode().equals(binding.evaluatorCode())
            && version.promptDigest().equals(binding.promptDigest());
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException(
            "The immutable evaluator rerun source context is unavailable"
        );
    }

    public record FrozenEvaluator(
        PushEvaluatorRerunPort.PinnedEvaluator pinned,
        Instant sourceRetentionDeadline
    ) {
        public FrozenEvaluator {
            Objects.requireNonNull(pinned, "pinned");
            Objects.requireNonNull(sourceRetentionDeadline, "sourceRetentionDeadline");
        }
    }
}
