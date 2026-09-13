package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/** Execution-derived review does not promote sources into independent control. */
@Service
public final class PushGoldenRegressionWaveService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetAnnotationPort annotations;
    private final PushGoldenExecutionCandidatePort candidates;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;

    public PushGoldenRegressionWaveService(PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions, PushGoldenDatasetAnnotationPort annotations,
        PushGoldenExecutionCandidatePort candidates, ObjectMapper mapper) {
        this.projects = projects;
        this.permissions = permissions;
        this.annotations = annotations;
        this.candidates = candidates;
        this.mapper = mapper;
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
    }

    public Mono<PushGoldenDatasetAnnotationPort.Wave> start(UUID projectId, UUID datasetId,
        long revision, List<UUID> candidateIds, String idempotencyKey, UUID correlationId,
        PushGoldenAiExecution aiExecution) {
        if (datasetId == null || revision < 1 || candidateIds == null || candidateIds.isEmpty()
            || candidateIds.size() > 100 || candidateIds.stream().anyMatch(java.util.Objects::isNull)
            || new HashSet<>(candidateIds).size() != candidateIds.size()) {
            return Mono.error(new PushQualityFailure(BAD_REQUEST, "GOLDEN_REGRESSION_SELECTION_INVALID"));
        }
        String key = idempotencyKey == null ? "" : idempotencyKey.trim();
        if (key.length() < 16 || key.length() > 128) {
            return Mono.error(new PushQualityFailure(BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"));
        }
        List<UUID> ids = List.copyOf(candidateIds);
        String keyHash = PushEvaluatorQualityPolicyService.sha256Text(key);
        // Shared namespace makes reuse of an independent-wave key a conflict.
        UUID waveId = PushStableIds.forFact(datasetId, "golden-dataset-wave", keyHash);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE).thenReturn(identity))
            .flatMap(identity -> {
                if (!identity.trustedForWorkflow() || identity.userId() == null) {
                    return Mono.error(new PushQualityFailure(UNAUTHORIZED, "TRUSTED_GOLDEN_DATASET_ACTOR_REQUIRED"));
                }
                final UUID actor;
                try { actor = UUID.fromString(identity.userId().trim()); }
                catch (IllegalArgumentException invalid) {
                    return Mono.error(new PushQualityFailure(UNAUTHORIZED, "LOCAL_HUMAN_USER_ID_REQUIRED"));
                }
                return annotations.findContext(projectId, datasetId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND")))
                    .flatMap(context -> {
                        String fingerprint = canonicalizer.sha256(Map.of(
                            "schemaVersion", "push-quality-golden-regression-wave-command-v1",
                            "projectId", projectId, "datasetId", datasetId,
                            "revision", revision, "candidateIds", ids, "idempotencyKeyHash", keyHash));
                        return annotations.findWave(projectId, datasetId, waveId)
                            .flatMap(existing -> {
                                if (!existing.requestFingerprint().equals(fingerprint)) {
                                    return Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_DATASET_WAVE_IDEMPOTENCY_CONFLICT"));
                                }
                                return annotations.startWave(command(context, actor, waveId, revision, ids.size(),
                                    existing.waveNumber(), fingerprint, keyHash, correlationId, aiExecution,
                                    List.of(), mapper.createObjectNode(), existing.selectionHash()));
                            })
                            .switchIfEmpty(Mono.defer(() -> candidates.reviewSources(projectId, datasetId,
                                    context.evaluatorCode(), ids).collectList()
                                .flatMap(sources -> {
                                    if (sources.size() != ids.size()) {
                                        return Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_REGRESSION_SOURCE_UNAVAILABLE"));
                                    }
                                    return annotations.nextRegressionWaveNumber(projectId, datasetId).flatMap(number -> {
                                        var units = new ArrayList<PushGoldenDatasetAnnotationPort.WaveUnit>();
                                        var manifest = mapper.createObjectNode()
                                            .put("schemaVersion", "push-quality-golden-regression-selection-v1")
                                            .put("sourcePurpose", "EXECUTION_REGRESSION")
                                            .put("waveId", waveId.toString());
                                        var items = manifest.putArray("items");
                                        for (int i = 0; i < sources.size(); i++) {
                                            var source = sources.get(i);
                                            UUID unit = PushStableIds.forFact(waveId, "golden-dataset-annotation-unit", source.id().toString());
                                            units.add(new PushGoldenDatasetAnnotationPort.WaveUnit(unit, null, i + 1,
                                                source.inputHash(), mapper.createArrayNode().add("EXECUTION_REGRESSION"), source.id()));
                                            items.addObject().put("unitId", unit.toString()).put("candidateId", source.id().toString())
                                                .put("ordinal", i + 1).put("frozenInputHash", source.inputHash());
                                        }
                                        return annotations.startWave(command(context, actor, waveId, revision, ids.size(),
                                            number, fingerprint, keyHash, correlationId, aiExecution, units, manifest,
                                            canonicalizer.sha256(manifest)));
                                    });
                                })))
                            .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_DATASET_WAVE_CONFLICT_OR_STALE")));
                    });
            });
    }

    public Mono<PushGoldenDatasetAnnotationPort.Wave> find(UUID projectId, UUID datasetId, UUID waveId) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ))
            .then(annotations.findWave(projectId, datasetId, waveId))
            .filter(wave -> wave.sourcePurpose() == PushGoldenDatasetAnnotationPort.SourcePurpose.EXECUTION_REGRESSION)
            .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "GOLDEN_REGRESSION_WAVE_NOT_FOUND")));
    }

    private PushGoldenDatasetAnnotationPort.StartWave command(PushGoldenDatasetAnnotationPort.DatasetContext context,
        UUID actor, UUID waveId, long revision, int size, int number, String fingerprint, String keyHash,
        UUID correlationId, PushGoldenAiExecution aiExecution, List<PushGoldenDatasetAnnotationPort.WaveUnit> units,
        com.fasterxml.jackson.databind.JsonNode manifest, String selectionHash) {
        return new PushGoldenDatasetAnnotationPort.StartWave(waveId,
            PushStableIds.forFact(waveId, "golden-dataset-event", "LABELING_STARTED"),
            context.projectId(), context.id(), context.evaluatorCode(), number, size, revision,
            manifest, selectionHash, units, fingerprint, keyHash, actor.toString(), actor,
            correlationId == null ? UUID.randomUUID() : correlationId, Instant.now(), aiExecution,
            PushGoldenDatasetAnnotationPort.SourcePurpose.EXECUTION_REGRESSION);
    }
}
