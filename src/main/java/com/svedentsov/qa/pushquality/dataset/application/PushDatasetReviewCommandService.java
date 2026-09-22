package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ItemMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.Operation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.ValidationRequest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.ValidationResult;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadinessPolicyCodec.PolicyBundle;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentDataset;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.ItemReviewFacts;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.ItemRevisionCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReadinessReport;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Typed P2 review command boundary for the temporal dataset aggregate.
 *
 * <p>Each state change locks the aggregate, allocates exactly one successor
 * revision, appends the immutable item fact and its payload-free audit event
 * inside one reactive transaction. This class intentionally exposes no REST
 * transport: API wiring belongs to P2-06.</p>
 */
@Service
public final class PushDatasetReviewCommandService {

    private static final String CHANGE_LABEL = "LABEL";
    private static final String CHANGE_REVIEW = "REVIEW";
    private static final String CHANGE_ADJUDICATE = "ADJUDICATE";
    private static final String EMPTY_COVERAGE_FINGERPRINT = "0".repeat(64);
    private static final Pattern SAFE_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{0,119}"
    );

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetTemporalMutationPort mutations;
    private final PushDatasetRevisionAllocator revisions;
    private final PushDatasetItemCanonicalizationService canonicalizer;
    private final PushDatasetReadinessPolicyCodec policyCodec;
    private final PushDatasetAuditPort audit;
    private final Clock clock;
    private final TransactionalOperator transactions;

    @Autowired
    public PushDatasetReviewCommandService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetRevisionAllocator revisions,
        PushDatasetItemCanonicalizationService canonicalizer,
        PushDatasetReadinessPolicyCodec policyCodec,
        PushDatasetAuditPort audit,
        Clock clock,
        ReactiveTransactionManager transactionManager
    ) {
        this(
            projects,
            permissions,
            mutations,
            revisions,
            canonicalizer,
            policyCodec,
            audit,
            clock,
            TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager")
            )
        );
    }

    PushDatasetReviewCommandService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetRevisionAllocator revisions,
        PushDatasetItemCanonicalizationService canonicalizer,
        PushDatasetReadinessPolicyCodec policyCodec,
        PushDatasetAuditPort audit,
        Clock clock,
        TransactionalOperator transactions
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.mutations = Objects.requireNonNull(mutations, "mutations");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.canonicalizer = Objects.requireNonNull(
            canonicalizer,
            "canonicalizer"
        );
        this.policyCodec = Objects.requireNonNull(policyCodec, "policyCodec");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public Mono<ItemReviewCommandResult> labelItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch
    ) {
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        return itemReviewMutation(
            projectId,
            datasetId,
            itemId,
            expectedRevision,
            CHANGE_LABEL,
            Operation.LABELED,
            (current, before, identity, occurredAt) -> {
                ItemState next = PushDatasetReadinessPolicy.label(
                    commandItemState(before),
                    actor(identity)
                );
                return labeledFacts(next, occurredAt);
            },
            PUSH_QUALITY_DATASET_EDIT,
            PUSH_QUALITY_ANNOTATE,
            PUSH_QUALITY_ORACLE_READ
        );
    }

    public Mono<ItemReviewCommandResult> reviewItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch,
        ReviewItem request
    ) {
        Objects.requireNonNull(request, "request");
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        String reasonCode = requiredReason(request.reasonCode());
        return itemReviewMutation(
            projectId,
            datasetId,
            itemId,
            expectedRevision,
            CHANGE_REVIEW,
            Operation.REVIEWED,
            (current, before, identity, occurredAt) -> {
                PolicyBundle policy = policyCodec.decode(
                    current.reviewPolicy(),
                    current.coveragePolicy()
                );
                ItemState next = PushDatasetReadinessPolicy.review(
                    commandItemState(before),
                    request.decision(),
                    actor(identity),
                    policy.reviewPolicy(),
                    policyPurpose(current)
                );
                return reviewedFacts(before, next, reasonCode, occurredAt);
            },
            PUSH_QUALITY_DATASET_EDIT,
            PUSH_QUALITY_ANNOTATE,
            PUSH_QUALITY_ORACLE_READ
        );
    }

    public Mono<ItemReviewCommandResult> adjudicateItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch,
        AdjudicateItem request
    ) {
        Objects.requireNonNull(request, "request");
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        String reasonCode = requiredReason(request.reasonCode());
        return itemReviewMutation(
            projectId,
            datasetId,
            itemId,
            expectedRevision,
            CHANGE_ADJUDICATE,
            Operation.ADJUDICATED,
            (current, before, identity, occurredAt) -> {
                if (before.reviewFacts().reviewReasonCode() == null) {
                    throw failure(
                        CONFLICT,
                        "PUSH_DATASET_REVIEW_REASON_REQUIRED"
                    );
                }
                PolicyBundle policy = policyCodec.decode(
                    current.reviewPolicy(),
                    current.coveragePolicy()
                );
                ItemState next = PushDatasetReadinessPolicy.adjudicate(
                    commandItemState(before),
                    actor(identity),
                    policy.reviewPolicy(),
                    policyPurpose(current)
                );
                return adjudicatedFacts(before, next, reasonCode, occurredAt);
            },
            PUSH_QUALITY_DATASET_EDIT,
            PUSH_QUALITY_ADJUDICATE,
            PUSH_QUALITY_ORACLE_READ
        );
    }

    /**
     * Checks the exact current revision and returns only bounded safe gap
     * coordinates. No ready manifest is written here; publication is P2-05.
     */
    public Mono<ReadinessPreflightResult> preflightReadiness(
        UUID projectId,
        UUID datasetId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        return transaction(authorize(
            projectId,
            PUSH_QUALITY_DATASET_EDIT,
            PUSH_QUALITY_ORACLE_READ
        ).flatMap(ignored -> mutations.lockCurrent(projectId, datasetId)
            .switchIfEmpty(datasetNotFound())
            .flatMap(current -> {
                requireActiveDataset(current);
                Mono<List<CurrentItem>> items = mutations.listCurrentItems(
                    projectId,
                    datasetId,
                    current.currentRevision()
                ).collectList();
                Mono<Set<UUID>> duplicates = mutations
                    .listUnresolvedDuplicateItemIds(
                        projectId,
                        datasetId,
                        current.currentRevision()
                    )
                    .collectList()
                    .map(Set::copyOf);
                return Mono.zip(items, duplicates)
                    .flatMap(tuple -> assess(
                        current,
                        tuple.getT1(),
                        tuple.getT2()
                    ).map(ReadinessAssessment::result));
            })))
            .onErrorMap(IllegalArgumentException.class, this::commandFailure)
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    /**
     * Computes the exact current-revision readiness facts for a caller that
     * already owns aggregate locking and authorization. Publication reuses this
     * assessment rather than recreating a weaker parallel readiness path.
     */
    Mono<ReadinessAssessment> assess(
        CurrentDataset dataset,
        List<CurrentItem> items,
        Set<UUID> duplicateItemIds
    ) {
        Objects.requireNonNull(dataset, "dataset");
        List<CurrentItem> currentItems = List.copyOf(Objects.requireNonNull(
            items,
            "items"
        ));
        Set<UUID> duplicates = Set.copyOf(Objects.requireNonNull(
            duplicateItemIds,
            "duplicateItemIds"
        ));
        PolicyBundle policy = policyCodec.decode(
            dataset.reviewPolicy(),
            dataset.coveragePolicy()
        );
        return Flux.fromIterable(currentItems)
            .flatMap(item -> validatedItem(dataset, item, duplicates))
            .collectList()
            .map(validated -> new ReadinessAssessment(
                policy,
                validated.stream().map(ValidatedItem::item).toList(),
                preflightResult(dataset, policy, validated)
            ));
    }

    private Mono<ItemReviewCommandResult> itemReviewMutation(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long expectedRevision,
        String changeType,
        Operation operation,
        ReviewFactMutation mutation,
        String... requiredPermissions
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(itemId, "itemId");
        Objects.requireNonNull(mutation, "mutation");
        return transaction(authorize(projectId, requiredPermissions)
            .flatMap(identity -> mutations.lockCurrent(projectId, datasetId)
                .switchIfEmpty(datasetNotFound())
                .flatMap(current -> {
                    requireActiveDataset(current);
                    return mutations.lockCurrentItem(
                            projectId,
                            datasetId,
                            itemId,
                            current.currentRevision()
                        ).switchIfEmpty(itemNotFound())
                        .flatMap(before -> {
                            if (before.lifecycle() != ItemLifecycle.ACTIVE) {
                                return Mono.error(failure(
                                    CONFLICT,
                                    "PUSH_DATASET_ITEM_LIFECYCLE_CONFLICT"
                                ));
                            }
                            Instant occurredAt = clock.instant();
                            ItemReviewFacts nextFacts = mutation.apply(
                                current,
                                before,
                                identity,
                                occurredAt
                            );
                            return allocate(current, expectedRevision, identity)
                                .flatMap(revision -> {
                                    return mutations.appendItemRevision(
                                        new ItemRevisionCommand(
                                            current,
                                            before,
                                            UUID.randomUUID(),
                                            revision,
                                            before.input(),
                                            before.expectedResult(),
                                            before.inputSha256(),
                                            before.oracleSha256(),
                                            nextFacts,
                                            before.lifecycle(),
                                            changeType,
                                            actor(identity),
                                            occurredAt
                                        )
                                    ).then(audit.write(new ItemMutation(
                                        projectId,
                                        datasetId,
                                        itemId,
                                        nextFacts.labelStatus(),
                                        before.lifecycle(),
                                        revision,
                                        operation,
                                        occurredAt
                                    ))).thenReturn(reviewResult(
                                        datasetId,
                                        itemId,
                                        revision,
                                        nextFacts
                                    ));
                                });
                        });
                })))
            .onErrorMap(IllegalArgumentException.class, this::commandFailure)
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    private Mono<ValidatedItem> validatedItem(
        CurrentDataset dataset,
        CurrentItem item,
        Set<UUID> duplicateItemIds
    ) {
        CoverageSlices coverage = coverageSlices(item.metadata());
        return canonicalizer.validateAndCanonicalize(validationRequest(
            dataset,
            item
        )).map(validation -> {
            ValidationFlags flags = validationFlags(validation);
            ItemState state = new ItemState(
                item.itemId(),
                item.itemVersionId(),
                item.itemRevision(),
                PushDatasetReadinessPolicy.ItemLifecycle.valueOf(
                    item.lifecycle().name()
                ),
                PushDatasetReadinessPolicy.LabelStatus.valueOf(
                    item.reviewFacts().labelStatus().name()
                ),
                item.reviewFacts().reviewState(),
                item.reviewFacts().adjudicationState(),
                item.reviewFacts().labeledBy(),
                item.reviewFacts().reviewedBy(),
                item.reviewFacts().adjudicatedBy(),
                flags.schemaValid(),
                flags.referenceValid(),
                !duplicateItemIds.contains(item.itemId()),
                flags.targetOracleExact(),
                coverage.slices(),
                item.inputSha256(),
                item.oracleSha256(),
                coverageFingerprint(coverage.slices())
            );
            List<ReadinessGap> extraGaps = coverage.valid()
                ? List.of()
                : List.of(new ReadinessGap(
                item.itemId(),
                "PUSH_DATASET_COVERAGE_SLICE_INVALID",
                null,
                0,
                0
            ));
            return new ValidatedItem(state, extraGaps);
        });
    }

    private static ValidationRequest validationRequest(
        CurrentDataset dataset,
        CurrentItem item
    ) {
        return new ValidationRequest(
            PushDatasetItemCanonicalizationService.DatasetPurpose.valueOf(
                dataset.purpose().name()
            ),
            dataset.targetEvaluatorCode(),
            dataset.subjectType(),
            dataset.adapterVersion(),
            dataset.inputSchema(),
            dataset.expectedOutputSchema(),
            dataset.oracleSchema(),
            dataset.metricSet(),
            item.input(),
            item.expectedResult()
        );
    }

    private static ValidationFlags validationFlags(ValidationResult validation) {
        if (validation.valid()) {
            return new ValidationFlags(true, true, true);
        }
        String code = validation.violations().getFirst().code();
        boolean referenceFailure = code.equals(
            "PUSH_DATASET_EVALUATOR_CODE_UNKNOWN"
        ) || code.equals("PUSH_DATASET_EVALUATOR_CATALOG_UNAVAILABLE");
        boolean targetFailure = code.startsWith(
            "PUSH_DATASET_HELD_OUT_ORACLE_TARGET"
        );
        boolean reference = !referenceFailure;
        boolean target = !targetFailure;
        boolean schema = referenceFailure || targetFailure;
        return new ValidationFlags(schema, reference, target);
    }

    private static CoverageSlices coverageSlices(ObjectNode metadata) {
        JsonNode value = metadata.get("slices");
        if (value == null) {
            return new CoverageSlices(Set.of(), true);
        }
        if (!value.isArray()) {
            return new CoverageSlices(Set.of(), false);
        }
        Set<String> slices = new LinkedHashSet<>();
        for (JsonNode entry : (ArrayNode) value) {
            if (!entry.isTextual()
                || !SAFE_CODE.matcher(entry.textValue()).matches()
                || !slices.add(entry.textValue())) {
                return new CoverageSlices(Set.of(), false);
            }
        }
        return new CoverageSlices(Set.copyOf(slices), true);
    }

    private static ItemState commandItemState(CurrentItem item) {
        return new ItemState(
            item.itemId(),
            item.itemVersionId(),
            item.itemRevision(),
            PushDatasetReadinessPolicy.ItemLifecycle.valueOf(
                item.lifecycle().name()
            ),
            PushDatasetReadinessPolicy.LabelStatus.valueOf(
                item.reviewFacts().labelStatus().name()
            ),
            item.reviewFacts().reviewState(),
            item.reviewFacts().adjudicationState(),
            item.reviewFacts().labeledBy(),
            item.reviewFacts().reviewedBy(),
            item.reviewFacts().adjudicatedBy(),
            true,
            true,
            true,
            true,
            Set.of(),
            item.inputSha256(),
            item.oracleSha256(),
            EMPTY_COVERAGE_FINGERPRINT
        );
    }

    private static ItemReviewFacts labeledFacts(
        ItemState next,
        Instant occurredAt
    ) {
        return new ItemReviewFacts(
            labelStatus(next),
            next.reviewState(),
            next.adjudicationState(),
            next.labeledBy(),
            occurredAt,
            null,
            null,
            null,
            null,
            null,
            null
        );
    }

    private static ItemReviewFacts reviewedFacts(
        CurrentItem before,
        ItemState next,
        String reasonCode,
        Instant occurredAt
    ) {
        return new ItemReviewFacts(
            labelStatus(next),
            next.reviewState(),
            next.adjudicationState(),
            before.reviewFacts().labeledBy(),
            before.reviewFacts().labeledAt(),
            next.reviewedBy(),
            occurredAt,
            reasonCode,
            null,
            null,
            null
        );
    }

    private static ItemReviewFacts adjudicatedFacts(
        CurrentItem before,
        ItemState next,
        String reasonCode,
        Instant occurredAt
    ) {
        return new ItemReviewFacts(
            labelStatus(next),
            next.reviewState(),
            next.adjudicationState(),
            before.reviewFacts().labeledBy(),
            before.reviewFacts().labeledAt(),
            before.reviewFacts().reviewedBy(),
            before.reviewFacts().reviewedAt(),
            before.reviewFacts().reviewReasonCode(),
            next.adjudicatedBy(),
            occurredAt,
            reasonCode
        );
    }

    private static LabelStatus labelStatus(ItemState item) {
        return LabelStatus.valueOf(item.labelStatus().name());
    }

    private static PushDatasetReadinessPolicy.DatasetPurpose policyPurpose(
        CurrentDataset dataset
    ) {
        return PushDatasetReadinessPolicy.DatasetPurpose.valueOf(
            dataset.purpose().name()
        );
    }

    private static ReadinessPreflightResult preflightResult(
        CurrentDataset dataset,
        PolicyBundle policy,
        List<ValidatedItem> validated
    ) {
        List<ItemState> items = validated.stream()
            .map(ValidatedItem::item)
            .toList();
        ReviewPolicy reviewPolicy = policy.reviewPolicy();
        ReadinessReport report = PushDatasetReadinessPolicy.preflight(
            policyPurpose(dataset),
            reviewPolicy,
            items
        );
        List<ReadinessGap> collectedGaps = new ArrayList<>();
        for (PushDatasetReadinessPolicy.ReadinessGap gap : report.gaps()) {
            collectedGaps.add(externalGap(gap));
        }
        for (ValidatedItem item : validated) {
            collectedGaps.addAll(item.extraGaps());
        }
        collectedGaps.sort(Comparator
            .comparing(
                ReadinessGap::itemId,
                Comparator.nullsLast(Comparator.comparing(UUID::toString))
            )
            .thenComparing(ReadinessGap::reasonCode)
            .thenComparing(
                gap -> gap.sliceId() == null ? "" : gap.sliceId()
            ));
        List<ReadinessGap> gaps = collectedGaps.size()
            > PushDatasetReadinessPolicy.MAX_READINESS_GAPS
            ? List.copyOf(collectedGaps.subList(
            0,
            PushDatasetReadinessPolicy.MAX_READINESS_GAPS
        ))
            : List.copyOf(collectedGaps);
        return new ReadinessPreflightResult(
            dataset.datasetId(),
            dataset.currentRevision(),
            PushDatasetEtag.forRevision(dataset.currentRevision()),
            gaps.isEmpty(),
            report.activeItemCount(),
            report.finalItemCount(),
            policy.reviewPolicyVersion(),
            policy.coveragePolicyVersion(),
            gaps
        );
    }

    private static ReadinessGap externalGap(
        PushDatasetReadinessPolicy.ReadinessGap gap
    ) {
        String code = gap.code();
        int delimiter = code.indexOf(':');
        if (delimiter < 1) {
            return new ReadinessGap(gap.itemId(), code, null, 0, 0);
        }
        String reasonCode = code.substring(0, delimiter);
        String sliceId = code.substring(delimiter + 1);
        int requiredCount = 0;
        int actualCount = 0;
        if ("PUSH_DATASET_COVERAGE_SLICE_MISSING".equals(reasonCode)) {
            requiredCount = 1;
        } else if ("PUSH_DATASET_COVERAGE_NOT_APPLICABLE_CONFLICT"
            .equals(reasonCode)) {
            requiredCount = 1;
            actualCount = 1;
        }
        return new ReadinessGap(
            gap.itemId(),
            reasonCode,
            sliceId,
            requiredCount,
            actualCount
        );
    }

    private static String coverageFingerprint(Set<String> slices) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            List<String> ordered = slices.stream().sorted().toList();
            String canonical = String.join("\n", ordered);
            return HexFormat.of().formatHex(
                digest.digest(canonical.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(
                "PUSH_DATASET_HASH_ALGORITHM_UNAVAILABLE",
                failure
            );
        }
    }

    private Mono<Long> allocate(
        CurrentDataset dataset,
        long expectedRevision,
        PushActor identity
    ) {
        return revisions.allocate(new PushDatasetRevisionAllocator.AllocateCommand(
            dataset.projectId(),
            dataset.datasetId(),
            expectedRevision,
            actor(identity),
            clock.instant()
        )).flatMap(result -> result instanceof PushDatasetRevisionAllocator.Allocated allocated
            ? Mono.just(allocated.revision())
            : Mono.error(failure(
            PRECONDITION_FAILED,
            "PUSH_DATASET_VERSION_STALE"
        )));
    }

    private Mono<PushActor> authorize(
        UUID projectId,
        String... requiredPermissions
    ) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> {
                Mono<Void> authorized = Mono.empty();
                for (String permission : requiredPermissions) {
                    authorized = authorized.then(Mono.defer(
                        () -> permissions.require(permission)
                    ));
                }
                return authorized.thenReturn(identity);
            });
    }

    private static String requiredReason(String value) {
        if (value == null || !SAFE_CODE.matcher(value).matches()) {
            throw failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_REVIEW_REASON_INVALID"
            );
        }
        return value;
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

    private static void requireActiveDataset(CurrentDataset dataset) {
        if (dataset.lifecycle() != DatasetStatus.ACTIVE) {
            throw failure(CONFLICT, "PUSH_DATASET_LIFECYCLE_CONFLICT");
        }
    }

    private <T> Mono<T> datasetNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND"));
    }

    private <T> Mono<T> itemNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_ITEM_NOT_FOUND"));
    }

    private <T> Mono<T> transaction(Mono<T> work) {
        return transactions.transactional(work);
    }

    private PushQualityFailure commandFailure(IllegalArgumentException error) {
        String code = safeCode(
            error.getMessage(),
            "PUSH_DATASET_REVIEW_COMMAND_INVALID"
        );
        return failure(
            code.contains("ACTOR_CONFLICT") ? CONFLICT : UNPROCESSABLE_ENTITY,
            code,
            error
        );
    }

    private PushQualityFailure databaseFailure(IllegalStateException error) {
        String code = safeCode(
            error.getMessage(),
            "PUSH_DATASET_REVIEW_COMMAND_CONFLICT"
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

    private static ItemReviewCommandResult reviewResult(
        UUID datasetId,
        UUID itemId,
        long revision,
        ItemReviewFacts facts
    ) {
        return new ItemReviewCommandResult(
            datasetId,
            itemId,
            revision,
            PushDatasetEtag.forRevision(revision),
            facts.labelStatus(),
            facts.reviewState(),
            facts.adjudicationState()
        );
    }

    @FunctionalInterface
    private interface ReviewFactMutation {
        ItemReviewFacts apply(
            CurrentDataset current,
            CurrentItem before,
            PushActor identity,
            Instant occurredAt
        );
    }

    private record ValidationFlags(
        boolean schemaValid,
        boolean referenceValid,
        boolean targetOracleExact
    ) {
    }

    record ReadinessAssessment(
        PolicyBundle policy,
        List<ItemState> items,
        ReadinessPreflightResult result
    ) {
        ReadinessAssessment {
            Objects.requireNonNull(policy, "policy");
            items = List.copyOf(Objects.requireNonNull(items, "items"));
            Objects.requireNonNull(result, "result");
        }
    }

    private record CoverageSlices(Set<String> slices, boolean valid) {
        private CoverageSlices {
            slices = Set.copyOf(Objects.requireNonNull(slices, "slices"));
        }
    }

    private record ValidatedItem(
        ItemState item,
        List<ReadinessGap> extraGaps
    ) {
        private ValidatedItem {
            Objects.requireNonNull(item, "item");
            extraGaps = List.copyOf(Objects.requireNonNull(
                extraGaps,
                "extraGaps"
            ));
        }
    }
}
