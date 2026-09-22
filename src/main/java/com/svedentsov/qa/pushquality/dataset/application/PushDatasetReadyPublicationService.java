package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ReadyManifestPublication;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.HeldOutBinding;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.PublishRequest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.ReadyManifest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestPort.PublishedManifest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReviewCommandService.ReadinessAssessment;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentDataset;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ReadyPublicationResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * P2 exact ready-publication command boundary.
 *
 * <p>Publication locks one current draft, runs the same assessment used by
 * readiness preflight, persists the immutable ordered manifest and emits its
 * audit fact in one transaction. It deliberately exposes no REST transport;
 * P2-06 owns HTTP/OpenAPI wiring.</p>
 */
@Service
public final class PushDatasetReadyPublicationService {

    private static final Pattern SAFE_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{0,119}"
    );

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetTemporalMutationPort mutations;
    private final PushDatasetReviewCommandService readiness;
    private final PushDatasetReadyManifestFactory manifests;
    private final PushDatasetReadyManifestPort manifestStore;
    private final PushDatasetAuditPort audit;
    private final Clock clock;
    private final TransactionalOperator transactions;

    @Autowired
    public PushDatasetReadyPublicationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetReviewCommandService readiness,
        PushDatasetReadyManifestFactory manifests,
        PushDatasetReadyManifestPort manifestStore,
        PushDatasetAuditPort audit,
        Clock clock,
        ReactiveTransactionManager transactionManager
    ) {
        this(
            projects,
            permissions,
            mutations,
            readiness,
            manifests,
            manifestStore,
            audit,
            clock,
            TransactionalOperator.create(Objects.requireNonNull(
                transactionManager,
                "transactionManager"
            ))
        );
    }

    PushDatasetReadyPublicationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetReviewCommandService readiness,
        PushDatasetReadyManifestFactory manifests,
        PushDatasetReadyManifestPort manifestStore,
        PushDatasetAuditPort audit,
        Clock clock,
        TransactionalOperator transactions
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.mutations = Objects.requireNonNull(mutations, "mutations");
        this.readiness = Objects.requireNonNull(readiness, "readiness");
        this.manifests = Objects.requireNonNull(manifests, "manifests");
        this.manifestStore = Objects.requireNonNull(
            manifestStore,
            "manifestStore"
        );
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public Mono<ReadyPublicationResult> publishReady(
        UUID projectId,
        UUID datasetId,
        String ifMatch
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        return transaction(authorizeBase(projectId)
            .flatMap(identity -> mutations.lockCurrent(projectId, datasetId)
                .switchIfEmpty(datasetNotFound())
                .flatMap(dataset -> {
                    requireActiveDataset(dataset);
                    requireExpectedRevision(dataset, expectedRevision);
                    return authorizePurpose(dataset)
                        .then(loadAssessment(dataset))
                        .flatMap(assessment -> publish(
                            dataset,
                            assessment,
                            identity
                        ));
                })))
            .onErrorMap(IllegalArgumentException.class, this::commandFailure)
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    private Mono<ReadinessAssessment> loadAssessment(CurrentDataset dataset) {
        Mono<List<CurrentItem>> items = mutations.listCurrentItems(
            dataset.projectId(),
            dataset.datasetId(),
            dataset.currentRevision()
        ).collectList();
        Mono<Set<UUID>> duplicates = mutations.listUnresolvedDuplicateItemIds(
            dataset.projectId(),
            dataset.datasetId(),
            dataset.currentRevision()
        ).collectList().map(Set::copyOf);
        return Mono.zip(items, duplicates)
            .flatMap(tuple -> readiness.assess(
                dataset,
                tuple.getT1(),
                tuple.getT2()
            ));
    }

    private Mono<ReadyPublicationResult> publish(
        CurrentDataset dataset,
        ReadinessAssessment assessment,
        PushActor identity
    ) {
        if (!assessment.result().ready()) {
            return Mono.error(failure(CONFLICT, "PUSH_DATASET_NOT_READY"));
        }
        Instant publishedAt = clock.instant();
        ReadyManifest candidate = manifests.prepare(new PublishRequest(
            UUID.randomUUID(),
            dataset.projectId(),
            dataset.datasetId(),
            dataset.descriptorVersionId(),
            dataset.currentRevision(),
            policyPurpose(dataset),
            dataset.subjectType(),
            dataset.adapterVersion(),
            dataset.inputSchema(),
            dataset.expectedOutputSchema(),
            dataset.oracleSchema(),
            dataset.metricSet(),
            assessment.policy().reviewPolicyVersion(),
            assessment.policy().coveragePolicyVersion(),
            heldOutBinding(dataset),
            Map.of(),
            coverageSummary(assessment.items()),
            assessment.policy().reviewPolicy(),
            assessment.items(),
            actor(identity),
            publishedAt
        ));
        return manifestStore.publish(candidate)
            .flatMap(published -> published.created()
                ? audit.write(publicationAudit(published, publishedAt))
                .thenReturn(result(dataset, published))
                : Mono.just(result(dataset, published)));
    }

    private static ReadyManifestPublication publicationAudit(
        PublishedManifest published,
        Instant publishedAt
    ) {
        ReadyManifest manifest = published.manifest();
        return new ReadyManifestPublication(
            manifest.projectId(),
            manifest.datasetId(),
            manifest.manifestId(),
            manifest.revision(),
            DatasetPurpose.valueOf(manifest.purpose().name()),
            manifest.manifestSha256(),
            manifest.items().size(),
            publishedAt
        );
    }

    private static ReadyPublicationResult result(
        CurrentDataset dataset,
        PublishedManifest published
    ) {
        ReadyManifest manifest = published.manifest();
        return new ReadyPublicationResult(
            dataset.datasetId(),
            manifest.manifestId(),
            manifest.revision(),
            PushDatasetEtag.forRevision(dataset.currentRevision()),
            manifest.manifestSha256(),
            manifest.items().size()
        );
    }

    private static Map<String, Integer> coverageSummary(List<ItemState> items) {
        Map<String, Integer> summary = new TreeMap<>();
        for (ItemState item : items) {
            if (item.isFinal()) {
                for (String slice : item.coverageSlices()) {
                    summary.merge(slice, 1, Integer::sum);
                }
            }
        }
        return Map.copyOf(summary);
    }

    private static HeldOutBinding heldOutBinding(CurrentDataset dataset) {
        if (dataset.purpose() != DatasetPurpose.HELD_OUT) {
            return null;
        }
        if (dataset.targetEvaluatorCode() == null
            || dataset.targetEvaluatorCode().isBlank()
            || dataset.anchorEvaluatorVersionId() == null) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_READY_MANIFEST_TARGET_INVALID"
            );
        }
        return new HeldOutBinding(
            dataset.targetEvaluatorCode(),
            dataset.anchorEvaluatorVersionId(),
            Map.of(),
            Map.of()
        );
    }

    private Mono<PushActor> authorizeBase(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_DATASET_EDIT)
                .then(permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE))
                .thenReturn(identity));
    }

    private Mono<Void> authorizePurpose(CurrentDataset dataset) {
        return dataset.purpose() == DatasetPurpose.HELD_OUT
            ? permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
            : Mono.empty();
    }

    private static void requireActiveDataset(CurrentDataset dataset) {
        if (dataset.lifecycle() != DatasetStatus.ACTIVE) {
            throw failure(CONFLICT, "PUSH_DATASET_LIFECYCLE_CONFLICT");
        }
    }

    private static void requireExpectedRevision(
        CurrentDataset dataset,
        long expectedRevision
    ) {
        if (dataset.currentRevision() != expectedRevision) {
            throw failure(
                PRECONDITION_FAILED,
                "PUSH_DATASET_VERSION_STALE"
            );
        }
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

    private static PushDatasetReadinessPolicy.DatasetPurpose policyPurpose(
        CurrentDataset dataset
    ) {
        return PushDatasetReadinessPolicy.DatasetPurpose.valueOf(
            dataset.purpose().name()
        );
    }

    private <T> Mono<T> datasetNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND"));
    }

    private <T> Mono<T> transaction(Mono<T> work) {
        return transactions.transactional(work);
    }

    private PushQualityFailure commandFailure(IllegalArgumentException error) {
        String code = safeCode(
            error.getMessage(),
            "PUSH_DATASET_READY_PUBLICATION_INVALID"
        );
        return failure(
            code.contains("ACTOR_CONFLICT")
                ? CONFLICT
                : UNPROCESSABLE_ENTITY,
            code,
            error
        );
    }

    private PushQualityFailure databaseFailure(IllegalStateException error) {
        String code = safeCode(
            error.getMessage(),
            "PUSH_DATASET_READY_PUBLICATION_CONFLICT"
        );
        if (code.startsWith("PUSH_DATASET_EVALUATOR_CATALOG_UNAVAILABLE")) {
            return failure(SERVICE_UNAVAILABLE, code, error);
        }
        return failure(CONFLICT, code, error);
    }

    private static String safeCode(String value, String fallback) {
        return value != null && SAFE_CODE.matcher(value).matches()
            ? value
            : fallback;
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code,
        Throwable cause
    ) {
        return new PushQualityFailure(kind, code, cause);
    }
}
