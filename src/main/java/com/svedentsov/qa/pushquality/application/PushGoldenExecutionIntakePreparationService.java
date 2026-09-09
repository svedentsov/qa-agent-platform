package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.*;

/** Authorized author-only preparation. The write command must re-prepare; this is not reusable authority. */
@Service
public final class PushGoldenExecutionIntakePreparationService {
    public record Preparation(UUID datasetId, long datasetRevision, Selection source, Instant expiresAt,
                              PushGoldenExecutionSourcePreparation.PreparedSource prepared) {
        /** Comparison token only, not authorization. Re-prepare inside the write transaction before comparing. */
        public String confirmationDigest() {
            return PushEvaluatorConfigurationFingerprint.digest(new com.fasterxml.jackson.databind.ObjectMapper(),
                java.util.Map.of("version","golden-execution-confirmation-v1","datasetId",datasetId.toString(),
                    "datasetRevision",datasetRevision,"source",source,
                    "sourceHash",prepared.content().sourceContentHash(),
                    "contentHash",prepared.contentDigest(),"policyHash",prepared.preparationFingerprint()));
        }
        public void requireConfirmation(String expectedDigest) {
            if(expectedDigest==null || !expectedDigest.matches("[a-f0-9]{64}") || !confirmationDigest().equals(expectedDigest)) {
                throw failure("GOLDEN_INTAKE_CONFIRMATION_CHANGED");
            }
            if(!expiresAt.isAfter(Instant.now())) throw failure("GOLDEN_INTAKE_SOURCE_CHANGED");
        }
        @Override public String toString() { return "GoldenIntakePreparation[REDACTED]"; }
    }
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorExecutionHistoryService profiles;
    private final PushEvaluatorTestResultService diagnostics;
    private final PushGoldenDatasetService datasets;
    private final PushEvaluatorAttemptExchangeBindingPort bindings;
    private final PushSemanticBatchService batches;
    private final PushSemanticBatchReadPort privateBatches;
    private final PushGoldenExecutionSourcePreparation redactor;
    private final TransactionalOperator transactions;

    public PushGoldenExecutionIntakePreparationService(PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
        PushEvaluatorExecutionHistoryService profiles, PushEvaluatorTestResultService diagnostics, PushGoldenDatasetService datasets,
        PushEvaluatorAttemptExchangeBindingPort bindings, PushSemanticBatchService batches, PushSemanticBatchReadPort privateBatches,
        PushGoldenExecutionSourcePreparation redactor, ReactiveTransactionManager manager) {
        this.projects=Objects.requireNonNull(projects); this.permissions=Objects.requireNonNull(permissions);
        this.profiles=Objects.requireNonNull(profiles); this.diagnostics=Objects.requireNonNull(diagnostics);
        this.datasets=Objects.requireNonNull(datasets); this.bindings=Objects.requireNonNull(bindings);
        this.batches=Objects.requireNonNull(batches); this.privateBatches=Objects.requireNonNull(privateBatches);
        this.redactor=Objects.requireNonNull(redactor); transactions=TransactionalOperator.create(Objects.requireNonNull(manager));
    }
    public Mono<Preparation> profile(UUID project,String code,UUID run,UUID attempt,String member,UUID dataset) {
        return prepare(project,code,null,run,attempt,member,dataset,()->profiles.attemptResult(project,code,run,attempt,member));
    }
    public Mono<Preparation> diagnostic(UUID project,String code,UUID version,UUID run,UUID attempt,String member,UUID dataset) {
        Objects.requireNonNull(version);
        return prepare(project,code,version,run,attempt,member,dataset,()->diagnostics.readAttemptResult(project,code,version,run,attempt,member));
    }
    private Mono<Preparation> prepare(UUID project,String code,UUID version,UUID run,UUID attempt,String member,UUID dataset,
        Supplier<Mono<ExecutionAttemptResult>> result) {
        return Mono.defer(()->projects.requireProjectAccess(project))
            .switchIfEmpty(Mono.error(failure("GOLDEN_INTAKE_SCOPE_UNAVAILABLE")))
            .flatMap(identity->permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .then(Mono.defer(()->permissions.require(PUSH_QUALITY_PROFILE_READ)))
                .then(Mono.defer(()->permissions.require(PUSH_QUALITY_LLM_TRACE_READ))))
            .then(Mono.defer(()->datasets.find(project,dataset)))
            .switchIfEmpty(Mono.error(failure("GOLDEN_INTAKE_TARGET_UNAVAILABLE")))
            .flatMap(target->{
                if(!project.equals(target.projectId()) || !dataset.equals(target.id()) || !code.equals(target.evaluatorCode())) {
                    return Mono.error(failure("GOLDEN_INTAKE_TARGET_UNAVAILABLE"));
                }
                return Mono.defer(result).switchIfEmpty(Mono.error(failure("GOLDEN_INTAKE_SOURCE_UNAVAILABLE")))
                    .map(found->{
                        var subject=found.subject();
                        if(!project.equals(found.projectId()) || !code.equals(found.evaluatorCode()) || !run.equals(found.runId())
                            || !attempt.equals(found.attemptId()) || !member.equals(subject.itemRef()) || !code.equals(subject.evaluatorCode())
                            || !found.evaluatorVersionId().equals(subject.evaluatorVersionId())
                            || version!=null && !version.equals(found.evaluatorVersionId())) throw failure("GOLDEN_INTAKE_SOURCE_UNAVAILABLE");
                        return new Selection(project,code,found.evaluatorVersionId(),run,attempt,member,subject.rowEvaluationId(),subject.rowId(),subject.rowNumber());
                    }).flatMap(selection->binding(selection).flatMap(binding-> {
                        if(binding.visibility()!=Visibility.AVAILABLE) return Mono.error(failure("GOLDEN_INTAKE_SOURCE_UNAVAILABLE"));
                        return batches.findBatchAccess(project,binding.semanticBatchId())
                            .switchIfEmpty(Mono.error(failure("GOLDEN_INTAKE_SOURCE_UNAVAILABLE")))
                            .flatMap(access->privateBatches.read(access)
                                .switchIfEmpty(Mono.error(failure("GOLDEN_INTAKE_SOURCE_UNAVAILABLE")))
                                .flatMap(batch->{
                                    var prepared=redactor.prepare(PushGoldenExecutionSourceSelector.select(binding,access,batch,Instant.now()));
                                    return binding(selection).flatMap(current->{
                                        if(!binding.sameIdentity(current) || current.visibility()!=Visibility.AVAILABLE
                                            || !current.expiresAt().isAfter(Instant.now()) || !access.retentionDeadline().isAfter(Instant.now())) {
                                            return Mono.error(failure("GOLDEN_INTAKE_SOURCE_CHANGED"));
                                        }
                                        return datasets.find(project,dataset).filter(target::equals)
                                            .switchIfEmpty(Mono.error(failure("GOLDEN_INTAKE_TARGET_CHANGED")))
                                            .map(ignored->{
                                                var expiresAt=current.expiresAt().isBefore(access.retentionDeadline())
                                                    ?current.expiresAt():access.retentionDeadline();
                                                if(!expiresAt.isAfter(Instant.now())) throw failure("GOLDEN_INTAKE_SOURCE_CHANGED");
                                                return new Preparation(dataset,target.aggregateRevision(),selection,expiresAt,prepared);
                                            });
                                    });
                                }));
                    }));
            }).as(transactions::transactional);
    }
    private Mono<Binding> binding(Selection selection) {
        return Mono.defer(()->bindings.find(selection)).filter(value->selection.equals(value.selection())
            && selection.attemptId().equals(value.physicalExchangeId()))
            .switchIfEmpty(Mono.error(failure("GOLDEN_INTAKE_SOURCE_UNAVAILABLE")));
    }
    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,code);
    }
}
