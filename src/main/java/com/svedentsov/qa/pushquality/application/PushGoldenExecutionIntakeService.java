package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/** Author intake only. An execution-derived candidate is never independent control evidence. */
@Service
public final class PushGoldenExecutionIntakeService {
    public enum ExpectedResult { PASS, FAIL }
    public record Request(UUID projectId,String evaluatorCode,UUID evaluatorVersionId,UUID runId,
                          UUID attemptId,String memberId,UUID datasetId,String confirmationDigest,
                          ExpectedResult expectedResult,String rationale) {
        public Request {
            Objects.requireNonNull(projectId); Objects.requireNonNull(runId); Objects.requireNonNull(attemptId);
            Objects.requireNonNull(datasetId); Objects.requireNonNull(expectedResult);
            if(evaluatorCode==null || !evaluatorCode.matches("[A-Z][A-Z0-9_]{2,119}")
                || memberId==null || !memberId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")
                || confirmationDigest==null || !confirmationDigest.matches("[a-f0-9]{64}")
                || rationale==null || rationale.isBlank() || rationale.length()>4000) {
                throw new IllegalArgumentException("Golden intake request invalid");
            }
        }
        @Override public String toString() { return "GoldenIntakeRequest[REDACTED]"; }
    }
    public record Result(PushGoldenExecutionCandidatePort.Receipt candidate,boolean cleanupPending) { }
    private record Persisted(PushGoldenExecutionCandidatePort.Receipt candidate,UUID artifactId,String locator) { }
    private final PushProjectScopeAuthorizer projects;
    private final PushGoldenExecutionIntakePreparationService preparation;
    private final PushArtifactStorePort artifacts;
    private final PushGoldenExecutionCandidatePort candidates;
    private final TransactionalOperator transactions;
    private final ObjectMapper mapper=new ObjectMapper();

    public PushGoldenExecutionIntakeService(PushProjectScopeAuthorizer projects,
        PushGoldenExecutionIntakePreparationService preparation,
        PushArtifactStorePort artifacts,PushGoldenExecutionCandidatePort candidates,ReactiveTransactionManager manager) {
        this.projects=Objects.requireNonNull(projects); this.preparation=Objects.requireNonNull(preparation);
        this.artifacts=Objects.requireNonNull(artifacts);
        this.candidates=Objects.requireNonNull(candidates);
        this.transactions=TransactionalOperator.create(Objects.requireNonNull(manager));
    }

    public Mono<Result> create(Request request) {
        Objects.requireNonNull(request);
        // Keep preparation's source locks until metadata persistence and the outer commit complete.
        return Mono.defer(()->projects.requireProjectAccess(request.projectId()))
            .switchIfEmpty(Mono.error(conflict("GOLDEN_INTAKE_SCOPE_UNAVAILABLE")))
            .flatMap(identity->{
                if(identity.userId()==null || identity.userId().isBlank() || identity.userId().length()>255)
                    return Mono.error(conflict("GOLDEN_INTAKE_ACTOR_UNAVAILABLE"));
                var source=request.evaluatorVersionId()==null
                    ?preparation.profile(request.projectId(),request.evaluatorCode(),request.runId(),request.attemptId(),request.memberId(),request.datasetId())
                    :preparation.diagnostic(request.projectId(),request.evaluatorCode(),request.evaluatorVersionId(),request.runId(),request.attemptId(),request.memberId(),request.datasetId());
                return source.switchIfEmpty(Mono.error(conflict("GOLDEN_INTAKE_SOURCE_UNAVAILABLE")))
                    .flatMap(prepared->Mono.defer(()->{
                        prepared.requireConfirmation(request.confirmationDigest());
                        var id=UUID.randomUUID();
                        return Mono.fromCallable(()->mapper.writeValueAsBytes(Map.of(
                            "version","golden-execution-candidate-v1","content",prepared.prepared().content(),
                            "authorOnly",Map.of("proposedExpectedResult",request.expectedResult().name(),
                                "rationale",request.rationale(),"source",prepared.source()),
                            "sourceClassification","EXECUTION_DERIVED","controlEligible",false)))
                            .flatMap(bytes->artifacts.storeGoldenExecutionCandidate(request.projectId(),request.datasetId(),id,bytes))
                            .switchIfEmpty(Mono.error(conflict("GOLDEN_INTAKE_ARTIFACT_UNAVAILABLE")))
                            .flatMap(stored->{
                                prepared.requireConfirmation(request.confirmationDigest());
                                var command=new PushGoldenExecutionCandidatePort.Command(id,request.datasetId(),prepared.source(),
                                    prepared.prepared().content().sourceContentHash(),prepared.prepared().contentDigest(),
                                    prepared.prepared().preparationFingerprint(),stored.plaintextSha256(),stored.locator(),
                                    identity.userId(),Instant.now(),prepared.expiresAt());
                                return candidates.createOrFindAtRevision(command,prepared.datasetRevision())
                                    .onErrorMap(IllegalStateException.class,error->
                                        java.util.Set.of("GOLDEN_CANDIDATE_TARGET_NOT_FOUND","GOLDEN_CANDIDATE_DEDUP_AMBIGUOUS","GOLDEN_INTAKE_COMMAND_CONFLICT")
                                            .contains(error.getMessage()==null?"":error.getMessage())?conflict(error.getMessage()):error)
                                    .switchIfEmpty(Mono.error(conflict("GOLDEN_INTAKE_WRITE_UNAVAILABLE")))
                                    .map(receipt->{
                                        prepared.requireConfirmation(request.confirmationDigest());
                                        return new Persisted(receipt,id,stored.locator());
                                    });
                            });
                    }));
            }).as(transactions::transactional)
            .flatMap(saved->{
                if(saved.candidate().id().equals(saved.artifactId())) return Mono.just(new Result(saved.candidate(),false));
                // A successful commit returned another candidate: our fresh artifact is definitely unreferenced.
                return artifacts.deleteUnreferencedGoldenExecutionCandidate(request.projectId(),request.datasetId(),
                    saved.artifactId(),saved.locator()).thenReturn(new Result(saved.candidate(),false))
                    .onErrorReturn(new Result(saved.candidate(),true));
            });
        // On an uncertain commit/error, retain the PostgreSQL artifact for reconciliation; never risk deleting committed data.
    }

    private static PushQualityFailure conflict(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,code);
    }
}
