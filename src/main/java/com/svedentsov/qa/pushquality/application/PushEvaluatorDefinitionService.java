package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ActivateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ArchiveDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .CreateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .DeleteDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .MutationMetadata;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .RestoreDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .UpdateDefinitionCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .DefinitionAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .DefinitionActionCode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .DeletionBlockers;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .EvaluatorDefinitionDeletion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .EvaluatorDefinitionView;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_ARCHIVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_DELETE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_RESTORE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorDefinitionContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorDefinitionContracts.evaluatorCode;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorDefinitionContracts.required;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Authorized project lifecycle for Push evaluator definitions. */
@Service
public final class PushEvaluatorDefinitionService {

    private static final Pattern ETAG = Pattern.compile(
            "\"push-evaluator-definition-([A-Z][A-Z0-9_]{1,119})"
                    + "-([1-9][0-9]*)\""
    );
    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorDefinitionPort definitions;
    private final PushEvaluatorPromptVersionPort promptVersions;
    private final PushEvaluatorUsagePort usage;
    private final Clock clock;

    public PushEvaluatorDefinitionService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushEvaluatorDefinitionPort definitions,
            PushEvaluatorPromptVersionPort promptVersions,
            PushEvaluatorUsagePort usage,
            Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer,
                "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.promptVersions = Objects.requireNonNull(
                promptVersions,
                "promptVersions"
        );
        this.usage = Objects.requireNonNull(usage, "usage");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<EvaluatorDefinitionView> get(
            UUID projectId,
            String evaluatorCode
    ) {
        String code = code(evaluatorCode);
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
                .then(requireDefinition(projectId, code))
                .flatMap(this::view);
    }

    public Flux<StoredEvaluatorDefinition> projectDefinitions(UUID projectId) {
        return definitions.findAll(projectId);
    }

    public Mono<EvaluatorDefinitionView> create(
            UUID projectId,
            String evaluatorCode,
            String familyCode,
            String label,
            String description,
            String idempotencyKey
    ) {
        String code = code(evaluatorCode);
        String normalizedLabel = required(label, "label", 200);
        String normalizedDescription = required(
                description,
                "description",
                2000
        );
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_CREATE)
                .flatMap(identity -> definitions.find(projectId, code)
                        .flatMap(ignored -> Mono.<StoredEvaluatorDefinition>
                                error(conflict(
                                        "PUSH_EVALUATOR_ALREADY_EXISTS"
                                )))
                        .switchIfEmpty(Mono.defer(() -> {
                    Instant now = clock.instant();
                    String actor = actor(identity);
                    MutationMetadata metadata = metadata(
                            "CREATE",
                            projectId,
                            code,
                            0,
                            familyCode + "\n" + normalizedLabel + "\n"
                                    + normalizedDescription,
                            null,
                            idempotencyKey,
                            actor,
                            now
                    );
                    StoredEvaluatorDefinition definition =
                            new StoredEvaluatorDefinition(
                                    projectId,
                                    code,
                                    familyCode,
                                    OwnershipKind.PROJECT,
                                    LifecycleState.DRAFT,
                                    null,
                                    normalizedLabel,
                                    normalizedDescription,
                                    1,
                                    false,
                                    false,
                                    actor,
                                    now,
                                    actor,
                                    now,
                                    null,
                                    null,
                                    null
                            );
                    return definitions.create(new CreateDefinitionCommand(
                            definition,
                            metadata
                    ));
                })))
                .flatMap(this::view);
    }

    public Mono<EvaluatorDefinitionView> update(
            UUID projectId,
            String evaluatorCode,
            String ifMatch,
            String idempotencyKey,
            String label,
            String description
    ) {
        String code = code(evaluatorCode);
        long expectedRevision = revision(code, ifMatch);
        String normalizedLabel = required(label, "label", 200);
        String normalizedDescription = required(
                description,
                "description",
                2000
        );
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_EDIT)
                .flatMap(identity -> requireDefinition(projectId, code)
                        .flatMap(before -> {
                            if (before.lifecycleState()
                                    == LifecycleState.ARCHIVED) {
                                return Mono.error(conflict(
                                        "PUSH_EVALUATOR_ARCHIVED"
                                ));
                            }
                            String actor = actor(identity);
                            MutationMetadata metadata = metadata(
                                    "UPDATE",
                                    projectId,
                                    code,
                                    expectedRevision,
                                    normalizedLabel + "\n"
                                            + normalizedDescription,
                                    null,
                                    idempotencyKey,
                                    actor,
                                    clock.instant()
                            );
                            return definitions.update(
                                    new UpdateDefinitionCommand(
                                            projectId,
                                            code,
                                            expectedRevision,
                                            normalizedLabel,
                                            normalizedDescription,
                                            null,
                                            metadata
                                    )
                            );
                        }))
                .flatMap(this::view);
    }

    public Mono<EvaluatorDefinitionView> archive(
            UUID projectId,
            String evaluatorCode,
            String ifMatch,
            String idempotencyKey,
            String reason
    ) {
        String code = code(evaluatorCode);
        long expectedRevision = revision(code, ifMatch);
        String normalizedReason = required(reason, "reason", 500);
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_ARCHIVE)
                .flatMap(identity -> requireDefinition(projectId, code)
                        .flatMap(before -> {
                            String actor = actor(identity);
                            MutationMetadata metadata = metadata(
                                    "ARCHIVE",
                                    projectId,
                                    code,
                                    expectedRevision,
                                    before.lifecycleState().name(),
                                    normalizedReason,
                                    idempotencyKey,
                                    actor,
                                    clock.instant()
                            );
                            return definitions.archive(
                                    new ArchiveDefinitionCommand(
                                            projectId,
                                            code,
                                            expectedRevision,
                                            null,
                                            metadata
                                    )
                            );
                        }))
                .flatMap(this::view);
    }

    public Mono<EvaluatorDefinitionView> activate(
            UUID projectId,
            String evaluatorCode,
            String ifMatch,
            String idempotencyKey
    ) {
        String code = code(evaluatorCode);
        long expectedRevision = revision(code, ifMatch);
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_EDIT)
                .flatMap(identity -> requireDefinition(projectId, code)
                        .flatMap(definition -> activationVersion(
                                definition
                        ).flatMap(versionId -> {
                            String actor = actor(identity);
                            MutationMetadata metadata = metadata(
                                    "ACTIVATE",
                                    projectId,
                                    code,
                                    expectedRevision,
                                    versionId.toString(),
                                    null,
                                    idempotencyKey,
                                    actor,
                                    clock.instant()
                            );
                            return definitions.activate(
                                    new ActivateDefinitionCommand(
                                            projectId,
                                            code,
                                            expectedRevision,
                                            versionId,
                                            metadata
                                    )
                            );
                        })))
                .flatMap(this::view);
    }

    public Mono<EvaluatorDefinitionView> restore(
            UUID projectId,
            String evaluatorCode,
            String ifMatch,
            String idempotencyKey
    ) {
        String code = code(evaluatorCode);
        long expectedRevision = revision(code, ifMatch);
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_RESTORE)
                .flatMap(identity -> definitions.find(projectId, code)
                        .switchIfEmpty(notFound())
                        .flatMap(before -> {
                            String actor = actor(identity);
                            MutationMetadata metadata = metadata(
                                    "RESTORE",
                                    projectId,
                                    code,
                                    expectedRevision,
                                    Objects.toString(before.restoreState(), "-"),
                                    null,
                                    idempotencyKey,
                                    actor,
                                    clock.instant()
                            );
                            return definitions.restore(
                                    new RestoreDefinitionCommand(
                                            projectId,
                                            code,
                                            expectedRevision,
                                            metadata
                                    )
                            );
                        }))
                .flatMap(this::view);
    }

    public Mono<EvaluatorDefinitionDeletion> delete(
            UUID projectId,
            String evaluatorCode,
            String ifMatch,
            String idempotencyKey,
            String reason
    ) {
        String code = code(evaluatorCode);
        long expectedRevision = revision(code, ifMatch);
        String normalizedReason = required(reason, "reason", 500);
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_DELETE)
                .flatMap(identity -> {
                    MutationMetadata metadata = metadata(
                            "DELETE",
                            projectId,
                            code,
                            expectedRevision,
                            normalizedReason,
                            normalizedReason,
                            idempotencyKey,
                            actor(identity),
                            clock.instant()
                    );
                    DeleteDefinitionCommand command =
                            new DeleteDefinitionCommand(
                                    projectId,
                                    code,
                                    expectedRevision,
                                    metadata
                            );
                    Mono<StoredEvaluatorDefinition> current = definitions
                            .find(projectId, code);
                    return current.flatMap(before -> blockers(before)
                            .flatMap(blockers -> {
                                    if (blockers.blocked()) {
                                        return definitions
                                                .recordDeleteRejected(
                                                        command,
                                                        before
                                                )
                                                .then(Mono.error(
                                                        archiveRequired()
                                                ));
                                    }
                                    return definitions.delete(command)
                                            .map(PushEvaluatorDefinitionService
                                                    ::deletionView);
                                }))
                            .switchIfEmpty(Mono.defer(() -> definitions
                                    .delete(command)
                                    .map(PushEvaluatorDefinitionService
                                            ::deletionView)));
                });
    }

    private Mono<StoredEvaluatorDefinition> requireDefinition(
            UUID projectId,
            String evaluatorCode
    ) {
        return definitions.find(projectId, evaluatorCode)
                .switchIfEmpty(notFound());
    }

    private Mono<EvaluatorDefinitionView> view(
            StoredEvaluatorDefinition definition
    ) {
        return Mono.zip(
                        blockers(definition),
                        permissions.can(PUSH_QUALITY_EVALUATOR_EDIT),
                        permissions.can(PUSH_QUALITY_EVALUATOR_ARCHIVE),
                        permissions.can(PUSH_QUALITY_EVALUATOR_RESTORE),
                        permissions.can(PUSH_QUALITY_EVALUATOR_DELETE)
                )
                .map(values -> {
                    DeletionBlockers blockers = values.getT1();
                    boolean archived = definition.lifecycleState()
                            == LifecycleState.ARCHIVED;
                    return new EvaluatorDefinitionView(
                            CONTRACT_VERSION,
                            definition.projectId(),
                            definition.evaluatorCode(),
                            definition.familyCode(),
                            definition.ownership(),
                            definition.lifecycleState(),
                            definition.restoreState(),
                            definition.label(),
                            definition.description(),
                            definition.definitionRevision(),
                            etag(definition),
                            blockers,
                            List.of(
                                    action(
                                            DefinitionActionCode.EDIT_METADATA,
                                            values.getT2() && !archived,
                                            archived
                                                    ? "ARCHIVED"
                                                    : permissionReason(
                                                            values.getT2()
                                                    )
                                    ),
                                    action(
                                            DefinitionActionCode.ACTIVATE,
                                            values.getT2()
                                                    && definition
                                                    .lifecycleState()
                                                    == LifecycleState.DRAFT,
                                            definition.lifecycleState()
                                                    != LifecycleState.DRAFT
                                                    ? "NOT_DRAFT"
                                                    : permissionReason(
                                                            values.getT2()
                                                    )
                                    ),
                                    action(
                                            DefinitionActionCode.ARCHIVE,
                                            values.getT3() && !archived,
                                            archived
                                                    ? "ALREADY_ARCHIVED"
                                                    : permissionReason(
                                                            values.getT3()
                                                    )
                                    ),
                                    action(
                                            DefinitionActionCode.RESTORE,
                                            values.getT4() && archived,
                                            !archived
                                                    ? "NOT_ARCHIVED"
                                                    : permissionReason(
                                                            values.getT4()
                                                    )
                                    ),
                                    action(
                                            DefinitionActionCode.DELETE,
                                            values.getT5()
                                                    && !blockers.blocked(),
                                            blockers.blocked()
                                                    ? "ARCHIVE_REQUIRED"
                                                    : permissionReason(
                                                            values.getT5()
                                                    )
                                    )
                            ),
                            definition.createdBy(),
                            definition.createdAt(),
                            definition.updatedBy(),
                            definition.updatedAt(),
                            definition.archivedBy(),
                            definition.archivedAt(),
                            definition.archiveReason()
                    );
                });
    }

    private Mono<UUID> activationVersion(
            StoredEvaluatorDefinition definition
    ) {
        if (definition.lifecycleState() == LifecycleState.ARCHIVED) {
            return Mono.error(conflict("PUSH_EVALUATOR_NOT_DRAFT"));
        }
        return Mono.zip(
                        promptVersions.findDefinition(
                                definition.projectId(),
                                definition.evaluatorCode()
                        ),
                        promptVersions.findCurrent(
                                definition.projectId(),
                                definition.evaluatorCode()
                        )
                )
                .filter(values -> definition.familyCode().equals(
                                values.getT1().familyCode()
                        )
                        && values.getT1().taskType()
                        == CONFIGURABLE_EVALUATOR_EXECUTE
                        && values.getT2().evaluatorVersionId().equals(
                                values.getT1().currentVersionId()
                        )
                        && values.getT2().evaluatorVersionId().equals(
                                values.getT1().productionVersionId()
                        )
                        && values.getT2().current()
                        && values.getT2().production()
                        && values.getT2().runtimeConfiguration().mechanism()
                        == ExecutionMechanism.LLM)
                .map(values -> values.getT2().evaluatorVersionId())
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                        "PUSH_EVALUATOR_ACTIVATION_NOT_READY"
                )));
    }

    private Mono<DeletionBlockers> blockers(
            StoredEvaluatorDefinition definition
    ) {
        return Mono.zip(
                        definitions.hasPromptDefinition(
                                definition.projectId(),
                                definition.evaluatorCode()
                        ),
                        usageCounts(
                                definition.projectId(),
                                definition.evaluatorCode()
                        )
                )
                .map(values -> new DeletionBlockers(
                        definition.ownership() == OwnershipKind.PACKAGED,
                        definition.lifecycleState() != LifecycleState.DRAFT,
                        values.getT1(),
                        definition.everBound(),
                        definition.everExecuted(),
                        !values.getT2().available(),
                        values.getT2().activeDrafts(),
                        values.getT2().published(),
                        values.getT2().historical()
                ));
    }

    private Mono<UsageCounts> usageCounts(
            UUID projectId,
            String evaluatorCode
    ) {
        return usage.load(projectId)
                .filter(document -> PushEvaluatorSelectionResolver.resolve(
                                document.form()
                        )
                        .ruleCodes()
                        .contains(evaluatorCode))
                .collectList()
                .map(rows -> new UsageCounts(
                        true,
                        (int) rows.stream().filter(row -> row.kind()
                                == com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorCatalogContracts.UsageKind
                                .ACTIVE_DRAFT).count(),
                        (int) rows.stream().filter(row -> row.kind()
                                == com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorCatalogContracts.UsageKind
                                .PUBLISHED).count(),
                        (int) rows.stream().filter(row -> row.kind()
                                == com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorCatalogContracts.UsageKind
                                .HISTORICAL).count()
                ))
                .onErrorReturn(new UsageCounts(false, 0, 0, 0));
    }

    private Mono<RequestIdentity> authorize(
            UUID projectId,
            String permission
    ) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(permission)
                        .thenReturn(identity));
    }

    private static String code(String value) {
        try {
            return evaluatorCode(value);
        } catch (IllegalArgumentException error) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PUSH_EVALUATOR_CODE_INVALID",
                    error
            );
        }
    }

    private static long revision(String evaluatorCode, String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,
                    "PUSH_EVALUATOR_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = ETAG.matcher(ifMatch.trim());
        if (!matcher.matches() || !matcher.group(1).equals(evaluatorCode)) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                    "PUSH_EVALUATOR_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(2));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                    "PUSH_EVALUATOR_IF_MATCH_INVALID",
                    error
            );
        }
    }

    private static String etag(StoredEvaluatorDefinition definition) {
        return "\"push-evaluator-definition-"
                + definition.evaluatorCode() + "-"
                + definition.definitionRevision() + "\"";
    }

    private static MutationMetadata metadata(
            String operation,
            UUID projectId,
            String evaluatorCode,
            long expectedRevision,
            String payload,
            String reason,
            String idempotencyKey,
            String actor,
            Instant occurredAt
    ) {
        String keyHash = idempotencyHash(idempotencyKey);
        String fingerprint = hash(
                "PUSH_EVALUATOR_DEFINITION_" + operation + "_V1\n"
                        + projectId + "\n" + evaluatorCode + "\n"
                        + expectedRevision + "\n" + payload + "\n"
                        + Objects.toString(reason, "-")
        );
        return new MutationMetadata(
                UUID.randomUUID(),
                UUID.randomUUID(),
                actor,
                occurredAt,
                keyHash,
                fingerprint,
                reason
        );
    }

    private static String idempotencyHash(String key) {
        if (key == null || key.isBlank()) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,
                    "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        String normalized = key.trim();
        if (normalized.length() < 8 || normalized.length() > 200) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "IDEMPOTENCY_KEY_INVALID"
            );
        }
        return hash(normalized);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            value.getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not hash evaluator definition command",
                    error
            );
        }
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null
                && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        return "unknown";
    }

    private static DefinitionAction action(
            DefinitionActionCode code,
            boolean allowed,
            String reason
    ) {
        return new DefinitionAction(code, allowed, reason);
    }

    private static String permissionReason(boolean allowed) {
        return allowed ? "AVAILABLE" : "PERMISSION_REQUIRED";
    }

    private static PushQualityFailure conflict(String code) {
        return new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                code
        );
    }

    private static PushQualityFailure archiveRequired() {
        return conflict("ARCHIVE_REQUIRED");
    }

    private static EvaluatorDefinitionDeletion deletionView(
            PushEvaluatorDefinitionPort.DeletedEvaluatorDefinition deleted
    ) {
        return new EvaluatorDefinitionDeletion(
                CONTRACT_VERSION,
                deleted.projectId(),
                deleted.evaluatorCode(),
                true,
                deleted.eventId(),
                deleted.occurredAt()
        );
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_NOT_FOUND"
        ));
    }

    private record UsageCounts(
            boolean available,
            int activeDrafts,
            int published,
            int historical
    ) {
    }
}
