package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.DatasetMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.Operation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.CommittableRow;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.ImportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.Allocated;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CreateItemCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentDataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Commits a fully validated staged import as exactly one successor revision.
 *
 * <p>All durable writes happen in one reactive transaction: import-job lock,
 * aggregate lock, conditional revision allocation, ordered item materialization,
 * row completion, terminal job receipt and audit fact.  A process loss before
 * commit rolls all writes back; a loss after commit is replayed from the
 * immutable terminal job receipt.</p>
 */
@Service
public final class PushDatasetImportCommitService {

    public static final String BASE_REVISION_STALE =
        "PUSH_DATASET_IMPORT_BASE_REVISION_STALE";
    private static final String ITEM_KEY_CONFLICT =
        "PUSH_DATASET_IMPORT_ITEM_KEY_CONFLICT";
    private static final String IMPORT_NOT_READY =
        "PUSH_DATASET_IMPORT_NOT_READY";
    private static final String ROW_COUNT_CONFLICT =
        "PUSH_DATASET_IMPORT_COMMIT_ROW_COUNT_CONFLICT";

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetImportStagingPort staging;
    private final PushDatasetTemporalMutationPort mutations;
    private final PushDatasetRevisionAllocator revisions;
    private final PushDatasetAuditPort audit;
    private final Clock clock;
    private final TransactionalOperator transactions;

    @Autowired
    public PushDatasetImportCommitService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetImportStagingPort staging,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetRevisionAllocator revisions,
        PushDatasetAuditPort audit,
        Clock clock,
        ReactiveTransactionManager transactionManager
    ) {
        this(
            projects,
            permissions,
            staging,
            mutations,
            revisions,
            audit,
            clock,
            TransactionalOperator.create(Objects.requireNonNull(
                transactionManager,
                "transactionManager"
            ))
        );
    }

    PushDatasetImportCommitService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetImportStagingPort staging,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetRevisionAllocator revisions,
        PushDatasetAuditPort audit,
        Clock clock,
        TransactionalOperator transactions
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.staging = Objects.requireNonNull(staging, "staging");
        this.mutations = Objects.requireNonNull(mutations, "mutations");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public Mono<ImportJob> commit(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        String ifMatch
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(importJobId, "importJobId");
        long requestedRevision = PushDatasetEtag.requireRevision(ifMatch);
        return authorize(projectId)
            .flatMap(identity -> transactions.transactional(commitInTransaction(
                projectId,
                datasetId,
                importJobId,
                requestedRevision,
                identity
            )))
            .flatMap(CommitOutcome::response);
    }

    private Mono<CommitOutcome> commitInTransaction(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        long requestedRevision,
        PushActor identity
    ) {
        return staging.lockForCommit(projectId, datasetId, importJobId)
            .switchIfEmpty(importNotFound())
            .flatMap(job -> {
                if (terminal(job)) {
                    return Mono.just(CommitOutcome.success(job));
                }
                if (!"READY_TO_COMMIT".equals(job.status())
                    || job.validRowCount() < 1) {
                    return Mono.error(failure(CONFLICT, IMPORT_NOT_READY));
                }
                if (requestedRevision != job.baseRevision()) {
                    return Mono.error(failure(
                        PRECONDITION_FAILED,
                        "PUSH_DATASET_VERSION_STALE"
                    ));
                }
                return mutations.lockCurrent(projectId, datasetId)
                    .switchIfEmpty(datasetNotFound())
                    .flatMap(current -> commitCurrent(job, current, identity));
            });
    }

    private Mono<CommitOutcome> commitCurrent(
        ImportJob job,
        CurrentDataset current,
        PushActor identity
    ) {
        if (current.lifecycle() != DatasetStatus.ACTIVE) {
            return Mono.error(failure(
                CONFLICT,
                "PUSH_DATASET_LIFECYCLE_CONFLICT"
            ));
        }
        if (current.currentRevision() != job.baseRevision()) {
            return terminalFailure(job, BASE_REVISION_STALE);
        }
        return staging.hasCurrentItemKeyConflict(
                job.projectId(),
                job.datasetId(),
                job.importJobId()
            )
            .flatMap(conflicting -> conflicting
                ? terminalFailure(job, ITEM_KEY_CONFLICT)
                : allocateAndCommit(job, current, identity));
    }

    private Mono<CommitOutcome> allocateAndCommit(
        ImportJob job,
        CurrentDataset current,
        PushActor identity
    ) {
        Instant occurredAt = clock.instant();
        return revisions.allocate(new PushDatasetRevisionAllocator.AllocateCommand(
            job.projectId(),
            job.datasetId(),
            job.baseRevision(),
            actor(identity),
            occurredAt
        )).flatMap(result -> result instanceof Allocated allocated
            ? appendAndComplete(job, current, identity, allocated.revision(), occurredAt)
            : terminalFailure(job, BASE_REVISION_STALE));
    }

    private Mono<CommitOutcome> appendAndComplete(
        ImportJob job,
        CurrentDataset current,
        PushActor identity,
        long revision,
        Instant occurredAt
    ) {
        String actor = actor(identity);
        return staging.listValidRows(
                job.projectId(),
                job.datasetId(),
                job.importJobId()
            )
            .concatMap(
                row -> append(current, row, revision, actor, occurredAt)
                    .thenReturn(1),
                1
            )
            .count()
            .flatMap(materialized -> materialized == job.validRowCount()
                ? staging.completeCommit(
                    job.projectId(),
                    job.datasetId(),
                    job.importJobId(),
                    revision,
                    job.validRowCount(),
                    occurredAt
                )
                .flatMap(completed -> audit.write(new DatasetMutation(
                    current.projectId(),
                    current.datasetId(),
                    current.purpose(),
                    current.lifecycle(),
                    revision,
                    Operation.UPDATED,
                    occurredAt
                )).thenReturn(CommitOutcome.success(completed)))
                : Mono.error(failure(CONFLICT, ROW_COUNT_CONFLICT)));
    }

    private Mono<Void> append(
        CurrentDataset dataset,
        CommittableRow row,
        long revision,
        String actor,
        Instant occurredAt
    ) {
        return mutations.appendItem(new CreateItemCommand(
            dataset,
            UUID.randomUUID(),
            UUID.randomUUID(),
            row.itemKey(),
            revision,
            row.inputPayload(),
            row.oraclePayload(),
            row.inputSha256(),
            row.oracleSha256(),
            LabelStatus.UNLABELED,
            "IMPORT",
            actor,
            occurredAt
        ));
    }

    private Mono<CommitOutcome> terminalFailure(
        ImportJob job,
        String code
    ) {
        return staging.fail(
            job.projectId(),
            job.datasetId(),
            job.importJobId(),
            code,
            clock.instant()
        ).map(failed -> CommitOutcome.failure(failed, code));
    }

    private Mono<PushActor> authorize(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_DATASET_CREATE)
                .thenReturn(identity));
    }

    private static boolean terminal(ImportJob job) {
        return "COMPLETED".equals(job.status())
            || "FAILED".equals(job.status())
            || "CANCELLED".equals(job.status());
    }

    private static String actor(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username().orElse(null) != null && !identity.username().orElse(null).isBlank()) {
            return identity.username().orElse(null).trim();
        }
        throw failure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
    }

    private static <T> Mono<T> importNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_IMPORT_NOT_FOUND"));
    }

    private static <T> Mono<T> datasetNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND"));
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private record CommitOutcome(ImportJob job, String failureCode) {
        private static CommitOutcome success(ImportJob job) {
            return new CommitOutcome(Objects.requireNonNull(job, "job"), null);
        }

        private static CommitOutcome failure(ImportJob job, String failureCode) {
            return new CommitOutcome(
                Objects.requireNonNull(job, "job"),
                Objects.requireNonNull(failureCode, "failureCode")
            );
        }

        private Mono<ImportJob> response() {
            return failureCode == null
                ? Mono.just(job)
                : Mono.error(PushDatasetImportCommitService.failure(
                CONFLICT,
                failureCode
            ));
        }
    }
}
