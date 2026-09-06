package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushGoldenExecutionBlindInput;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

@Service
public final class PushGoldenRegressionFinalizationService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetAnnotationPort annotations;
    private final PushGoldenExecutionCandidatePort candidates;
    private final PushArtifactStorePort artifacts;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;

    public PushGoldenRegressionFinalizationService(PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
        PushGoldenDatasetAnnotationPort annotations, PushGoldenExecutionCandidatePort candidates,
        PushArtifactStorePort artifacts, ObjectMapper mapper) {
        this.projects=projects; this.permissions=permissions; this.annotations=annotations;
        this.candidates=candidates; this.artifacts=artifacts; this.canonicalizer=new PushEvaluatorQualityCanonicalizer(mapper);
    }

    public Mono<PushGoldenDatasetAnnotationPort.RegressionRevision> finalizeWave(UUID projectId, UUID goldenId, UUID waveId,
        long waveRevision, String idempotencyKey, PushGoldenAiExecution execution) {
        String key=idempotencyKey==null?"":idempotencyKey.trim();
        if (goldenId==null || waveId==null || waveRevision<1 || key.length()<16 || key.length()>128) {
            return Mono.error(new PushQualityFailure(BAD_REQUEST,"GOLDEN_REGRESSION_FINALIZATION_REQUEST_INVALID"));
        }
        String keyHash=PushEvaluatorQualityPolicyService.sha256Text(key);
        String fingerprint=canonicalizer.sha256(Map.of("schemaVersion","golden-regression-finalization-v1",
            "projectId",projectId,"goldenDatasetId",goldenId,"waveId",waveId,"waveRevision",waveRevision,"keyHash",keyHash));
        return projects.requireProjectAccess(projectId)
            .flatMap(identity->permissions.require(PUSH_QUALITY_GOLDEN_CURATE).thenReturn(identity))
            .flatMap(identity->{
                final UUID actor;
                try {
                    if (!identity.trustedForWorkflow() || identity.userId()==null) throw new IllegalArgumentException();
                    actor=UUID.fromString(identity.userId().trim());
                } catch (IllegalArgumentException invalid) {
                    return Mono.error(new PushQualityFailure(UNAUTHORIZED,"TRUSTED_GOLDEN_DATASET_ACTOR_REQUIRED"));
                }
                return annotations.findRegressionRevision(projectId,goldenId,waveId)
                    .flatMap(existing->annotations.finalizeRegression(new PushGoldenDatasetAnnotationPort.FinalizeRegression(
                        projectId,goldenId,waveId,waveRevision,existing.datasetId(),existing.revisionId(),List.of(),
                        existing.contentHash(),fingerprint,keyHash,actor,Instant.now(),execution)))
                    .switchIfEmpty(Mono.defer(()->annotations.findWave(projectId,goldenId,waveId)
                        .filter(wave->wave.sourcePurpose()==PushGoldenDatasetAnnotationPort.SourcePurpose.EXECUTION_REGRESSION)
                        .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND,"GOLDEN_REGRESSION_WAVE_NOT_FOUND")))
                        .flatMap(wave->{
                            if (wave.aggregateRevision()!=waveRevision || wave.selectedSize()<1
                                || wave.selectedSize()!=wave.adjudicatedSize()) {
                                return Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_REVIEW_INCOMPLETE_OR_STALE"));
                            }
                            return candidates.adjudicatedSources(projectId,goldenId,waveId).collectList().flatMap(sources->{
                                if (sources.size()!=wave.selectedSize()) return Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_SOURCE_UNAVAILABLE"));
                                return Flux.fromIterable(sources).concatMap(source->{
                                    if (!source.expiresAt().isAfter(Instant.now())) return Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_SOURCE_EXPIRED"));
                                    return artifacts.readGoldenExecutionCandidate(projectId,goldenId,source.candidateId(),source.artifactLocator())
                                        .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_SOURCE_UNAVAILABLE")))
                                        .map(bytes->{
                                            var input=PushGoldenExecutionBlindInput.decode(bytes,source.artifactHash());
                                            if (input.title()==null || input.body()==null) throw new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_INPUT_INCOMPLETE");
                                            return new PushGoldenDatasetAnnotationPort.RegressionItem(source,new PushInput(input.title(),input.body(),
                                                "und","PUSH","GOLDEN_REGRESSION",source.candidateId().toString(),input.insightTitle(),
                                                input.insightDescription(),source.candidateId().toString(),null,null,input.campaignContext()));
                                        });
                                }).collectList().flatMap(items->{
                                    String hash=canonicalizer.sha256(Map.of("schemaVersion","golden-regression-revision-v1","waveId",waveId,"items",items));
                                    return annotations.finalizeRegression(new PushGoldenDatasetAnnotationPort.FinalizeRegression(projectId,goldenId,waveId,
                                        waveRevision,PushStableIds.forFact(waveId,"regression-dataset","v1"),PushStableIds.forFact(waveId,"regression-revision","v1"),
                                        items,hash,fingerprint,keyHash,actor,Instant.now(),execution));
                                });
                            });
                        })))
                    .onErrorResume(PushQualityFailure.class, failure -> {
                        // A concurrent finalizer can commit after our initial
                        // revision lookup and before the wave/source reads.
                        // Re-enter the repository command, not a read-only
                        // success path: authority and fingerprint still apply.
                        if (!java.util.Set.of("GOLDEN_REGRESSION_REVIEW_INCOMPLETE_OR_STALE",
                            "GOLDEN_REGRESSION_SOURCE_UNAVAILABLE", "GOLDEN_REGRESSION_SOURCE_EXPIRED")
                            .contains(failure.code())) return Mono.error(failure);
                        return annotations.findRegressionRevision(projectId,goldenId,waveId)
                            .flatMap(existing -> annotations.finalizeRegression(new PushGoldenDatasetAnnotationPort.FinalizeRegression(
                                projectId,goldenId,waveId,waveRevision,existing.datasetId(),existing.revisionId(),List.of(),
                                existing.contentHash(),fingerprint,keyHash,actor,Instant.now(),execution)))
                            .switchIfEmpty(Mono.error(failure));
                    });
            });
    }

    public Mono<PushGoldenDatasetAnnotationPort.RegressionRevision> findRevision(
        UUID projectId, UUID goldenId, UUID waveId) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ))
            .then(Mono.defer(() -> annotations.findRegressionRevision(projectId, goldenId, waveId)))
            .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "GOLDEN_REGRESSION_REVISION_NOT_FOUND")));
    }
}
