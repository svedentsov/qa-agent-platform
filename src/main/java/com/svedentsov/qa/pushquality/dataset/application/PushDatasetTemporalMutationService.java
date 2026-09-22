package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.DatasetMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ItemMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.Operation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.CanonicalItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.ValidationRequest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_EDIT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Single command boundary for temporal dataset and item lifecycle mutations.
 *
 * <p>Every write obtains the project/permission decision first, locks the
 * aggregate, conditionally allocates exactly one successor revision and writes
 * both the temporal fact and its canonical audit outbox event in one reactive
 * transaction. No command delegates to the retired CRUD read/write port.</p>
 */
@Service
public final class PushDatasetTemporalMutationService {

    private static final String CHANGE_PATCH = "PATCH";
    private static final String CHANGE_ARCHIVE = "ARCHIVE";
    private static final String CHANGE_RESTORE = "RESTORE";
    private static final String CHANGE_DELETE = "DELETE";
    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );
    private static final Set<String> DATASET_PATCH_FIELDS = Set.of(
        "name",
        "description"
    );
    private static final Set<String> ITEM_PATCH_FIELDS = Set.of(
        "input",
        "expectedResult"
    );
    private static final Set<String> INPUT_FIELDS = Set.of(
        "title",
        "body",
        "insightTitle",
        "insightDescription"
    );
    private static final Set<String> EXPECTED_RESULT_FIELDS = Set.of(
        "overallVerdict",
        "evaluatorExpectations"
    );
    private static final Set<String> EXPECTATION_FIELDS = Set.of(
        "evaluatorCode",
        "expectedDecision",
        "expectedScore",
        "expectedFindingCodes",
        "rationale"
    );
    private static final Set<String> SCORE_FIELDS = Set.of("min", "max");

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetTemporalMutationPort mutations;
    private final PushDatasetRevisionAllocator revisions;
    private final VersionedDatasetSubjectAdapterRegistry subjects;
    private final PushDatasetItemCanonicalizationService canonicalizer;
    private final PushDatasetAuditPort audit;
    private final Clock clock;
    private final TransactionalOperator transactions;

    @Autowired
    public PushDatasetTemporalMutationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetRevisionAllocator revisions,
        VersionedDatasetSubjectAdapterRegistry subjects,
        PushDatasetItemCanonicalizationService canonicalizer,
        PushDatasetAuditPort audit,
        Clock clock,
        ReactiveTransactionManager transactionManager
    ) {
        this(
            projects,
            permissions,
            mutations,
            revisions,
            subjects,
            canonicalizer,
            audit,
            clock,
            TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager")
            )
        );
    }

    PushDatasetTemporalMutationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTemporalMutationPort mutations,
        PushDatasetRevisionAllocator revisions,
        VersionedDatasetSubjectAdapterRegistry subjects,
        PushDatasetItemCanonicalizationService canonicalizer,
        PushDatasetAuditPort audit,
        Clock clock,
        TransactionalOperator transactions
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.mutations = Objects.requireNonNull(mutations, "mutations");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.subjects = Objects.requireNonNull(subjects, "subjects");
        this.canonicalizer = Objects.requireNonNull(canonicalizer, "canonicalizer");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public Mono<DatasetCommandResult> createDataset(
        UUID projectId,
        CreateDataset request
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(request, "request");
        return transaction(authorize(projectId, PUSH_QUALITY_DATASET_CREATE)
            .flatMap(identity -> {
                ValidDataset valid = validateCreate(request);
                VersionedSubjectSchema subject = pushSubject();
                UUID datasetId = UUID.randomUUID();
                Instant occurredAt = clock.instant();
                return mutations.create(new CreateDatasetCommand(
                    projectId,
                    datasetId,
                    UUID.randomUUID(),
                    "dataset-" + datasetId,
                    valid.name(),
                    valid.description(),
                    valid.purpose(),
                    subject,
                    valid.targetEvaluatorCode(),
                    valid.anchorEvaluatorVersionId(),
                    actor(identity),
                    occurredAt
                )).flatMap(created -> {
                    DatasetCommandResult result = datasetResult(
                        created.datasetId(),
                        created.currentRevision(),
                        created.lifecycle()
                    );
                    return audit.write(new DatasetMutation(
                        created.projectId(),
                        created.datasetId(),
                        created.purpose(),
                        created.lifecycle(),
                        created.currentRevision(),
                        Operation.CREATED,
                        occurredAt
                    )).thenReturn(result);
                });
            }))
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    public Mono<DatasetCommandResult> patchDataset(
        UUID projectId,
        UUID datasetId,
        String ifMatch,
        DatasetPatch patch
    ) {
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        Objects.requireNonNull(patch, "patch");
        return descriptorMutation(
            projectId,
            datasetId,
            expectedRevision,
            CHANGE_PATCH,
            Operation.UPDATED,
            current -> applyDatasetPatch(current, patch)
        );
    }

    public Mono<DatasetCommandResult> archiveDataset(
        UUID projectId,
        UUID datasetId,
        String ifMatch
    ) {
        return transitionDataset(
            projectId,
            datasetId,
            PushDatasetEtag.requireRevision(ifMatch),
            DatasetStatus.ACTIVE,
            DatasetStatus.ARCHIVED,
            CHANGE_ARCHIVE,
            Operation.ARCHIVED
        );
    }

    public Mono<DatasetCommandResult> restoreDataset(
        UUID projectId,
        UUID datasetId,
        String ifMatch
    ) {
        return transitionDataset(
            projectId,
            datasetId,
            PushDatasetEtag.requireRevision(ifMatch),
            DatasetStatus.ARCHIVED,
            DatasetStatus.ACTIVE,
            CHANGE_RESTORE,
            Operation.RESTORED
        );
    }

    public Mono<DatasetCommandResult> tombstoneDataset(
        UUID projectId,
        UUID datasetId,
        String ifMatch
    ) {
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        return transaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> mutations.lockCurrent(projectId, datasetId)
                .switchIfEmpty(datasetNotFound())
                .flatMap(current -> {
                    if (current.lifecycle() == DatasetStatus.DELETED) {
                        return Mono.error(failure(
                            CONFLICT,
                            "PUSH_DATASET_LIFECYCLE_CONFLICT"
                        ));
                    }
                    return mutations.dependencies(projectId, datasetId)
                        .flatMap(dependencies -> {
                            if (dependencies.inUse()) {
                                return Mono.error(failure(
                                    CONFLICT,
                                    "PUSH_DATASET_IN_USE"
                                ));
                            }
                            return allocate(current, expectedRevision, identity)
                                .flatMap(revision -> appendDescriptor(
                                    current,
                                    revision,
                                    current.name(),
                                    current.description(),
                                    DatasetStatus.DELETED,
                                    CHANGE_DELETE,
                                    identity
                                ).flatMap(result -> audit.write(new DatasetMutation(
                                    projectId,
                                    datasetId,
                                    current.purpose(),
                                    DatasetStatus.DELETED,
                                    revision,
                                    Operation.DELETED,
                                    result.occurredAt()
                                )).thenReturn(result.commandResult())));
                        });
                })))
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    public Mono<ItemCommandResult> createItem(
        UUID projectId,
        UUID datasetId,
        String ifMatch,
        CreateItem request
    ) {
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        Objects.requireNonNull(request, "request");
        return transaction(authorize(projectId, PUSH_QUALITY_DATASET_CREATE)
            .flatMap(identity -> mutations.lockCurrent(projectId, datasetId)
                .switchIfEmpty(datasetNotFound())
                .flatMap(current -> {
                    requireActiveDataset(current);
                    LabelStatus labelStatus = initialLabel(request.initialLabelStatus());
                    return canonicalize(current, request.input(), request.expectedResult())
                        .flatMap(item -> allocate(current, expectedRevision, identity)
                            .flatMap(revision -> {
                                UUID itemId = UUID.randomUUID();
                                Instant occurredAt = clock.instant();
                                return mutations.appendItem(new CreateItemCommand(
                                    current,
                                    itemId,
                                    UUID.randomUUID(),
                                    "item-" + itemId,
                                    revision,
                                    asObject(item.input()),
                                    asObject(item.oracle()),
                                    item.inputSha256(),
                                    item.oracleSha256(),
                                    labelStatus,
                                    "MANUAL",
                                    actor(identity),
                                    occurredAt
                                )).then(audit.write(new ItemMutation(
                                    projectId,
                                    datasetId,
                                    itemId,
                                    labelStatus,
                                    ItemLifecycle.ACTIVE,
                                    revision,
                                    Operation.CREATED,
                                    occurredAt
                                )).thenReturn(itemResult(
                                    datasetId,
                                    itemId,
                                    revision,
                                    ItemLifecycle.ACTIVE
                                )));
                            }));
                })))
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    public Mono<ItemCommandResult> patchItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch,
        ItemPatch patch
    ) {
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        Objects.requireNonNull(itemId, "itemId");
        Objects.requireNonNull(patch, "patch");
        return itemMutation(
            projectId,
            datasetId,
            itemId,
            expectedRevision,
            CHANGE_PATCH,
            Operation.UPDATED,
            (current, before) -> applyItemPatch(current, before, patch),
            ItemLifecycle.ACTIVE
        );
    }

    public Mono<ItemCommandResult> archiveItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch
    ) {
        return transitionItem(
            projectId,
            datasetId,
            itemId,
            PushDatasetEtag.requireRevision(ifMatch),
            ItemLifecycle.ACTIVE,
            ItemLifecycle.ARCHIVED,
            CHANGE_ARCHIVE,
            Operation.ARCHIVED
        );
    }

    public Mono<ItemCommandResult> restoreItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch
    ) {
        return transitionItem(
            projectId,
            datasetId,
            itemId,
            PushDatasetEtag.requireRevision(ifMatch),
            ItemLifecycle.ARCHIVED,
            ItemLifecycle.ACTIVE,
            CHANGE_RESTORE,
            Operation.RESTORED
        );
    }

    public Mono<ItemCommandResult> tombstoneItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch
    ) {
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        Objects.requireNonNull(itemId, "itemId");
        return transaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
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
                            if (before.lifecycle() == ItemLifecycle.DELETED) {
                                return Mono.error(failure(
                                    CONFLICT,
                                    "PUSH_DATASET_ITEM_LIFECYCLE_CONFLICT"
                                ));
                            }
                            return canonicalize(
                                current,
                                before.input(),
                                before.expectedResult()
                            ).flatMap(item -> allocate(
                                current,
                                expectedRevision,
                                identity
                            ).flatMap(revision -> {
                                Instant occurredAt = clock.instant();
                                return mutations.appendItemRevision(
                                    new ItemRevisionCommand(
                                        current,
                                        before,
                                        UUID.randomUUID(),
                                        revision,
                                        asObject(item.input()),
                                        asObject(item.oracle()),
                                        item.inputSha256(),
                                        item.oracleSha256(),
                                        before.reviewFacts(),
                                        ItemLifecycle.DELETED,
                                        CHANGE_DELETE,
                                        actor(identity),
                                        occurredAt
                                    )
                                ).then(audit.write(new ItemMutation(
                                    projectId,
                                    datasetId,
                                    itemId,
                                    before.reviewFacts().labelStatus(),
                                    ItemLifecycle.DELETED,
                                    revision,
                                    Operation.DELETED,
                                    occurredAt
                                )).thenReturn(itemResult(
                                    datasetId,
                                    itemId,
                                    revision,
                                    ItemLifecycle.DELETED
                                )));
                            }));
                        });
                })))
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    private Mono<DatasetCommandResult> descriptorMutation(
        UUID projectId,
        UUID datasetId,
        long expectedRevision,
        String changeType,
        Operation operation,
        java.util.function.Function<CurrentDataset, DescriptorValues> patch
    ) {
        return transaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> mutations.lockCurrent(projectId, datasetId)
                .switchIfEmpty(datasetNotFound())
                .flatMap(current -> {
                    requireActiveDataset(current);
                    DescriptorValues next = patch.apply(current);
                    return allocate(current, expectedRevision, identity)
                        .flatMap(revision -> appendDescriptor(
                            current,
                            revision,
                            next.name(),
                            next.description(),
                            current.lifecycle(),
                            changeType,
                            identity
                        ).flatMap(result -> audit.write(new DatasetMutation(
                            projectId,
                            datasetId,
                            current.purpose(),
                            current.lifecycle(),
                            revision,
                            operation,
                            result.occurredAt()
                        )).thenReturn(result.commandResult())));
                })))
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    private Mono<DatasetCommandResult> transitionDataset(
        UUID projectId,
        UUID datasetId,
        long expectedRevision,
        DatasetStatus expectedLifecycle,
        DatasetStatus nextLifecycle,
        String changeType,
        Operation operation
    ) {
        return transaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> mutations.lockCurrent(projectId, datasetId)
                .switchIfEmpty(datasetNotFound())
                .flatMap(current -> {
                    if (current.lifecycle() != expectedLifecycle) {
                        return Mono.error(failure(
                            CONFLICT,
                            "PUSH_DATASET_LIFECYCLE_CONFLICT"
                        ));
                    }
                    return allocate(current, expectedRevision, identity)
                        .flatMap(revision -> appendDescriptor(
                            current,
                            revision,
                            current.name(),
                            current.description(),
                            nextLifecycle,
                            changeType,
                            identity
                        ).flatMap(result -> audit.write(new DatasetMutation(
                            projectId,
                            datasetId,
                            current.purpose(),
                            nextLifecycle,
                            revision,
                            operation,
                            result.occurredAt()
                        )).thenReturn(result.commandResult())));
                })))
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
    }

    private Mono<ItemCommandResult> transitionItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long expectedRevision,
        ItemLifecycle expectedLifecycle,
        ItemLifecycle nextLifecycle,
        String changeType,
        Operation operation
    ) {
        Objects.requireNonNull(itemId, "itemId");
        return itemMutation(
            projectId,
            datasetId,
            itemId,
            expectedRevision,
            changeType,
            operation,
            (current, before) -> {
                if (before.lifecycle() != expectedLifecycle) {
                    throw failure(
                        CONFLICT,
                        "PUSH_DATASET_ITEM_LIFECYCLE_CONFLICT"
                    );
                }
                return new ItemValues(
                    before.input(),
                    before.expectedResult(),
                    nextLifecycle
                );
            },
            expectedLifecycle
        );
    }

    private Mono<ItemCommandResult> itemMutation(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long expectedRevision,
        String changeType,
        Operation operation,
        java.util.function.BiFunction<CurrentDataset, CurrentItem, ItemValues> mutation,
        ItemLifecycle requiredCurrentLifecycle
    ) {
        return transaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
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
                            if (before.lifecycle() != requiredCurrentLifecycle) {
                                return Mono.error(failure(
                                    CONFLICT,
                                    "PUSH_DATASET_ITEM_LIFECYCLE_CONFLICT"
                                ));
                            }
                            ItemValues next = mutation.apply(current, before);
                            return canonicalize(
                                current,
                                next.input(),
                                next.expectedResult()
                            ).flatMap(item -> allocate(
                                current,
                                expectedRevision,
                                identity
                            ).flatMap(revision -> {
                                Instant occurredAt = clock.instant();
                                return mutations.appendItemRevision(
                                    new ItemRevisionCommand(
                                        current,
                                        before,
                                        UUID.randomUUID(),
                                        revision,
                                        asObject(item.input()),
                                        asObject(item.oracle()),
                                        item.inputSha256(),
                                        item.oracleSha256(),
                                        before.reviewFacts(),
                                        next.lifecycle(),
                                        changeType,
                                        actor(identity),
                                        occurredAt
                                    )
                                ).then(audit.write(new ItemMutation(
                                    projectId,
                                    datasetId,
                                    itemId,
                                    before.reviewFacts().labelStatus(),
                                    next.lifecycle(),
                                    revision,
                                    operation,
                                    occurredAt
                                )).thenReturn(itemResult(
                                    datasetId,
                                    itemId,
                                    revision,
                                    next.lifecycle()
                                )));
                            }));
                        });
                })))
            .onErrorMap(IllegalStateException.class, this::databaseFailure);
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

    private Mono<CanonicalItem> canonicalize(
        CurrentDataset dataset,
        ObjectNode input,
        ObjectNode expectedResult
    ) {
        VersionedSubjectSchema subject;
        try {
            subject = subjects.require(
                dataset.subjectType(),
                dataset.adapterVersion()
            );
        } catch (IllegalArgumentException error) {
            return Mono.error(failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_SUBJECT_SCHEMA_UNSUPPORTED"
            ));
        }
        return canonicalizer.validateAndCanonicalize(new ValidationRequest(
            PushDatasetItemCanonicalizationService.DatasetPurpose.valueOf(
                dataset.purpose().name()
            ),
            dataset.targetEvaluatorCode(),
            dataset.subjectType(),
            dataset.adapterVersion(),
            subject.inputSchema(),
            subject.expectedOutputSchema(),
            subject.oracleSchema(),
            subject.metricSet(),
            input,
            expectedResult
        )).flatMap(result -> result.valid()
            ? Mono.just(result.canonicalItem())
            : Mono.error(failure(
            UNPROCESSABLE_ENTITY,
            result.violations().getFirst().code()
        )));
    }

    private DescriptorValues applyDatasetPatch(
        CurrentDataset current,
        DatasetPatch patch
    ) {
        ObjectNode fields = patch.fields();
        requireOnly(fields, DATASET_PATCH_FIELDS);
        if (fields.isEmpty()) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_PATCH_EMPTY");
        }
        String name = current.name();
        String description = current.description();
        if (fields.has("name")) {
            JsonNode value = fields.get("name");
            if (value == null || value.isNull() || !value.isTextual()) {
                throw failure(UNPROCESSABLE_ENTITY, "PUSH_DATASET_NAME_INVALID");
            }
            name = required(value.textValue(), 160, "PUSH_DATASET_NAME_INVALID");
        }
        if (fields.has("description")) {
            JsonNode value = fields.get("description");
            if (value == null || value.isNull()) {
                description = "";
            } else if (value.isTextual()) {
                description = limited(
                    value.textValue(),
                    2_000,
                    "PUSH_DATASET_DESCRIPTION_INVALID"
                );
            } else {
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_DESCRIPTION_INVALID"
                );
            }
        }
        if (name.equals(current.name()) && description.equals(current.description())) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_PATCH_EMPTY");
        }
        return new DescriptorValues(name, description);
    }

    private ItemValues applyItemPatch(
        CurrentDataset dataset,
        CurrentItem before,
        ItemPatch patch
    ) {
        ObjectNode fields = patch.fields();
        requireOnly(fields, ITEM_PATCH_FIELDS);
        if (fields.isEmpty()) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_ITEM_PATCH_EMPTY");
        }
        ObjectNode input = before.input().deepCopy();
        ObjectNode expectedResult = before.expectedResult().deepCopy();
        if (fields.has("input")) {
            JsonNode value = fields.get("input");
            if (value == null || value.isNull() || !value.isObject()) {
                throw failure(UNPROCESSABLE_ENTITY, "PUSH_DATASET_INPUT_PATCH_INVALID");
            }
            input = mergeInput(input, (ObjectNode) value);
        }
        if (fields.has("expectedResult")) {
            JsonNode value = fields.get("expectedResult");
            if (value == null || value.isNull() || !value.isObject()) {
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_EXPECTED_RESULT_PATCH_INVALID"
                );
            }
            expectedResult = mergeExpectedResult(
                expectedResult,
                (ObjectNode) value,
                dataset.purpose()
            );
        }
        if (input.equals(before.input())
            && expectedResult.equals(before.expectedResult())) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_ITEM_PATCH_EMPTY");
        }
        return new ItemValues(input, expectedResult, before.lifecycle());
    }

    private static ObjectNode mergeInput(
        ObjectNode current,
        ObjectNode patch
    ) {
        requireOnly(patch, INPUT_FIELDS);
        if (patch.isEmpty()) {
            throw failure(UNPROCESSABLE_ENTITY, "PUSH_DATASET_INPUT_PATCH_INVALID");
        }
        ObjectNode result = current.deepCopy();
        patch.fields().forEachRemaining(entry -> {
            String field = entry.getKey();
            JsonNode value = entry.getValue();
            if (value == null || value.isNull()) {
                if (field.equals("insightTitle") || field.equals("insightDescription")) {
                    result.remove(field);
                    return;
                }
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_INPUT_FIELD_NULL_FORBIDDEN"
                );
            }
            result.set(field, value.deepCopy());
        });
        return result;
    }

    private static ObjectNode mergeExpectedResult(
        ObjectNode current,
        ObjectNode patch,
        DatasetPurpose purpose
    ) {
        requireOnly(patch, EXPECTED_RESULT_FIELDS);
        if (patch.isEmpty()) {
            throw failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_EXPECTED_RESULT_PATCH_INVALID"
            );
        }
        ObjectNode result = current.deepCopy();
        if (patch.has("overallVerdict")) {
            JsonNode value = patch.get("overallVerdict");
            if (value == null || value.isNull()) {
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_ORACLE_DECISION_INVALID"
                );
            }
            result.set("overallVerdict", value.deepCopy());
        }
        if (patch.has("evaluatorExpectations")) {
            JsonNode value = patch.get("evaluatorExpectations");
            if (value == null || value.isNull()) {
                result.putArray("evaluatorExpectations");
            } else if (value.isArray()) {
                result.set(
                    "evaluatorExpectations",
                    mergeExpectations(
                        result.path("evaluatorExpectations"),
                        (ArrayNode) value,
                        purpose
                    )
                );
            } else {
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_EXPECTED_RESULT_PATCH_INVALID"
                );
            }
        }
        return result;
    }

    private static ArrayNode mergeExpectations(
        JsonNode current,
        ArrayNode patch,
        DatasetPurpose purpose
    ) {
        if (patch.size() == 0) {
            return patch.deepCopy();
        }
        if (patch.size() != 1 || !patch.get(0).isObject()) {
            throw failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_ORACLE_EXPECTATION_CARDINALITY_INVALID"
            );
        }
        ObjectNode existing = current.isArray()
            && current.size() == 1
            && current.get(0).isObject()
            ? ((ObjectNode) current.get(0)).deepCopy()
            : JsonNodeFactory.instance.objectNode();
        ObjectNode merged = mergeExpectation(
            existing,
            (ObjectNode) patch.get(0),
            purpose
        );
        ArrayNode result = JsonNodeFactory.instance.arrayNode();
        result.add(merged);
        return result;
    }

    private static ObjectNode mergeExpectation(
        ObjectNode current,
        ObjectNode patch,
        DatasetPurpose purpose
    ) {
        requireOnly(patch, EXPECTATION_FIELDS);
        if (patch.isEmpty()) {
            throw failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_EXPECTED_RESULT_PATCH_INVALID"
            );
        }
        ObjectNode result = current.deepCopy();
        patch.fields().forEachRemaining(entry -> {
            String field = entry.getKey();
            JsonNode value = entry.getValue();
            if (field.equals("expectedScore")) {
                if (value == null || value.isNull()) {
                    result.remove(field);
                } else if (value.isObject()) {
                    result.set(
                        field,
                        mergeScore(result.path(field), (ObjectNode) value)
                    );
                } else {
                    throw failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_ORACLE_SCORE_RANGE_INVALID"
                    );
                }
                return;
            }
            if (field.equals("rationale")) {
                if (value == null || value.isNull()) {
                    result.remove(field);
                } else {
                    result.set(field, value.deepCopy());
                }
                return;
            }
            if (value == null || value.isNull()) {
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_EXPECTED_RESULT_NULL_FORBIDDEN"
                );
            }
            if (purpose == DatasetPurpose.HELD_OUT && field.equals("evaluatorCode")) {
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_HELD_OUT_ORACLE_TARGET_SERVER_OWNED"
                );
            }
            result.set(field, value.deepCopy());
        });
        return result;
    }

    private static ObjectNode mergeScore(
        JsonNode current,
        ObjectNode patch
    ) {
        requireOnly(patch, SCORE_FIELDS);
        if (patch.isEmpty()) {
            throw failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_ORACLE_SCORE_RANGE_INVALID"
            );
        }
        ObjectNode result = current.isObject()
            ? ((ObjectNode) current).deepCopy()
            : JsonNodeFactory.instance.objectNode();
        patch.fields().forEachRemaining(entry -> {
            if (entry.getValue() == null || entry.getValue().isNull()) {
                result.remove(entry.getKey());
            } else {
                result.set(entry.getKey(), entry.getValue().deepCopy());
            }
        });
        return result;
    }

    private Mono<DescriptorMutationResult> appendDescriptor(
        CurrentDataset current,
        long revision,
        String name,
        String description,
        DatasetStatus lifecycle,
        String changeType,
        PushActor identity
    ) {
        Instant occurredAt = clock.instant();
        return mutations.appendDescriptor(new DescriptorRevisionCommand(
            current,
            UUID.randomUUID(),
            revision,
            name,
            description,
            lifecycle,
            changeType,
            actor(identity),
            occurredAt
        )).thenReturn(new DescriptorMutationResult(
            datasetResult(current.datasetId(), revision, lifecycle),
            occurredAt
        ));
    }

    private ValidDataset validateCreate(CreateDataset request) {
        DatasetPurpose purpose = request.purpose();
        if (purpose != DatasetPurpose.REGRESSION
            && purpose != DatasetPurpose.CALIBRATION
            && purpose != DatasetPurpose.HELD_OUT) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_PURPOSE_INVALID");
        }
        String target = request.targetEvaluatorCode();
        UUID anchor = request.anchorEvaluatorVersionId();
        if (purpose == DatasetPurpose.HELD_OUT) {
            if (target == null || !EVALUATOR_CODE.matcher(target).matches()
                || anchor == null) {
                throw failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_HELD_OUT_TARGET_REQUIRED"
                );
            }
        } else if (target != null || anchor != null) {
            throw failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_NON_GOLDEN_TARGET_FORBIDDEN"
            );
        }
        return new ValidDataset(
            required(request.name(), 160, "PUSH_DATASET_NAME_INVALID"),
            limited(
                request.description(),
                2_000,
                "PUSH_DATASET_DESCRIPTION_INVALID"
            ),
            purpose,
            target,
            anchor
        );
    }

    private VersionedSubjectSchema pushSubject() {
        try {
            return subjects.require(
                PushMessageEvaluatorDatasetSubjectAdapter.SUBJECT_TYPE,
                PushMessageEvaluatorDatasetSubjectAdapter.ADAPTER_VERSION
            );
        } catch (IllegalArgumentException error) {
            throw failure(
                SERVICE_UNAVAILABLE,
                "PUSH_DATASET_SUBJECT_SCHEMA_UNSUPPORTED"
            );
        }
    }

    private static LabelStatus initialLabel(LabelStatus requested) {
        LabelStatus value = requested == null ? LabelStatus.UNLABELED : requested;
        if (value != LabelStatus.UNLABELED && value != LabelStatus.LABELED) {
            throw failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_INITIAL_LABEL_INVALID"
            );
        }
        return value;
    }

    private static void requireActiveDataset(CurrentDataset dataset) {
        if (dataset.lifecycle() != DatasetStatus.ACTIVE) {
            throw failure(CONFLICT, "PUSH_DATASET_LIFECYCLE_CONFLICT");
        }
    }

    private Mono<PushActor> authorize(UUID projectId, String permission) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> Mono.defer(
                () -> permissions.require(permission)
            ).thenReturn(identity));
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

    private PushQualityFailure databaseFailure(IllegalStateException error) {
        String code = error.getMessage();
        if (code != null && code.startsWith(
            "PUSH_DATASET_EVALUATOR_CATALOG_UNAVAILABLE"
        )) {
            return failure(SERVICE_UNAVAILABLE, code, error);
        }
        return failure(CONFLICT, code, error);
    }

    private static DatasetCommandResult datasetResult(
        UUID datasetId,
        long revision,
        DatasetStatus lifecycle
    ) {
        return new DatasetCommandResult(
            datasetId,
            revision,
            PushDatasetEtag.forRevision(revision),
            lifecycle
        );
    }

    private static ItemCommandResult itemResult(
        UUID datasetId,
        UUID itemId,
        long revision,
        ItemLifecycle lifecycle
    ) {
        return new ItemCommandResult(
            datasetId,
            itemId,
            revision,
            PushDatasetEtag.forRevision(revision),
            lifecycle
        );
    }

    private static void requireOnly(ObjectNode object, Set<String> allowed) {
        object.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) {
                throw failure(UNPROCESSABLE_ENTITY, "PUSH_DATASET_PATCH_FIELD_FORBIDDEN");
            }
        });
    }

    private static ObjectNode asObject(JsonNode value) {
        if (value == null || !value.isObject()) {
            throw new IllegalStateException("PUSH_DATASET_CANONICAL_OBJECT_REQUIRED");
        }
        return ((ObjectNode) value).deepCopy();
    }

    private static String required(String value, int maximum, String code) {
        String normalized = normalize(value);
        if (normalized.isEmpty()
            || normalized.length() > maximum
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
        return normalized;
    }

    private static String limited(String value, int maximum, String code) {
        String normalized = normalize(value);
        if (normalized.length() > maximum
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
        return normalized;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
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

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(
            kind,
            code == null || code.isBlank()
                ? "PUSH_DATASET_MUTATION_FAILED"
                : code
        );
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code,
        Throwable cause
    ) {
        return new PushQualityFailure(
            kind,
            code == null || code.isBlank()
                ? "PUSH_DATASET_MUTATION_FAILED"
                : code,
            cause
        );
    }

    private record ValidDataset(
        String name,
        String description,
        DatasetPurpose purpose,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId
    ) {
    }

    private record DescriptorValues(String name, String description) {
    }

    private record ItemValues(
        ObjectNode input,
        ObjectNode expectedResult,
        ItemLifecycle lifecycle
    ) {
    }

    private record DescriptorMutationResult(
        DatasetCommandResult commandResult,
        Instant occurredAt
    ) {
    }
}
