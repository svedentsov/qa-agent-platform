package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCommandPort;
import com.svedentsov.qa.pushquality.infrastructure.PushProfilePublicationRowMapper.VersionRow;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.infrastructure.PushProfilePublicationRowMapper.*;

/**
 * Transactional PostgreSQL owner for profile publication commands.
 */
@Repository
public class PostgresPushProfilePublicationCommandRepository
    implements PushProfilePublicationCommandPort {

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final PushProfilePublicationCompiler compiler;
    private final PushProfilePublicationRowMapper rows;
    private final TransactionalOperator transactions;

    public PostgresPushProfilePublicationCommandRepository(
        DatabaseClient database,
        ObjectMapper objectMapper,
        PushProfilePublicationCompiler compiler,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.rows = new PushProfilePublicationRowMapper(
            this.objectMapper,
            this.compiler
        );
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(
                transactionManager,
                "transactionManager"
            )
        );
    }

    @Override
    public Mono<ProfileVersion> publish(
        PublishProfileCommand command
    ) {
        Mono<ProfileVersion> operation = advisoryLock(
            command.idempotencyKeyHash()
        ).then(lockFamilyForDraft(
            command.projectId(),
            command.draftId()
        )).flatMap(familyId -> replay(
            command.projectId(),
            "PUBLISH",
            command.idempotencyKeyHash(),
            command.requestFingerprint()
        ).flatMap(replay -> versionByProfile(
            command.projectId(),
            replay.profileId()
        ).flatMap(rows::hydrate)).switchIfEmpty(
            publishFresh(command, familyId)
        ));
        return transactions.transactional(operation)
            .onErrorMap(
                DuplicateKeyException.class,
                error -> new PushQualityFailure(
                    FailureKind.CONFLICT,
                    "PROFILE_NAME_VERSION_CONFLICT",
                    error
                )
            );
    }

    @Override
    public Mono<ProfileVersion> publishExactSuccessorAndMakeDefault(
        PublishExactSuccessorCommand command
    ) {
        Mono<ProfileVersion> operation = advisoryLock(
            command.idempotencyKeyHash()
        ).then(lockFamilyForDraft(
            command.projectId(),
            command.draftId()
        ).switchIfEmpty(exactFailure(
            FailureKind.NOT_FOUND,
            "PROFILE_DRAFT_NOT_FOUND"
        ))).flatMap(familyId -> lockProjectDefaultAuthority(
            command.projectId()
        ).then(replay(
                command.projectId(),
                "PUBLISH",
                command.idempotencyKeyHash(),
                command.requestFingerprint()
            ).flatMap(replay -> replayExactSuccessor(
                command,
                familyId,
                replay
            )).switchIfEmpty(publishExactSuccessorFresh(
                command,
                familyId
            ))));
        return transactions.transactional(operation)
            .onErrorMap(
                DuplicateKeyException.class,
                error -> new PushQualityFailure(
                    FailureKind.CONFLICT,
                    "PROFILE_EXACT_SUCCESSOR_CONFLICT",
                    error
                )
            );
    }

    @Override
    public Mono<ProfileVersion> makeDefault(
        VersionCommand command
    ) {
        Mono<ProfileVersion> operation = advisoryLock(
            command.idempotencyKeyHash()
        ).then(lockFamily(command.projectId(), command.profileFamilyId()))
            .flatMap(ignored -> lockProjectDefaultAuthority(
                command.projectId()
            ).then(replay(
                command.projectId(),
                "MAKE_DEFAULT",
                command.idempotencyKeyHash(),
                command.requestFingerprint()
            ).flatMap(replay -> versionByProfile(
                command.projectId(),
                replay.profileId()
            ).flatMap(rows::hydrate)).switchIfEmpty(
                versionByFamilyAndNumber(
                    command.projectId(),
                    command.profileFamilyId(),
                    command.version()
                ).flatMap(target -> {
                    if (target.availabilityStatus()
                        != AvailabilityStatus.PUBLISHED) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.CONFLICT,
                            "PROFILE_PUBLISHED_REQUIRED"
                        ));
                    }
                    return upsertDefault(command, target)
                        .then(updateFamily(command))
                        .then(insertLifecycleEvent(
                            command,
                            target,
                            "DEFAULT_CHANGED",
                            "DEFAULT_PROFILE_SELECTED"
                        ))
                        .then(insertCommand(
                            command,
                            "MAKE_DEFAULT",
                            target
                        ))
                        .then(versionByProfile(
                            command.projectId(),
                            target.profileId()
                        ).flatMap(rows::hydrate));
                })
            )));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<ProfileVersion> retire(VersionCommand command) {
        Mono<ProfileVersion> operation = advisoryLock(
            command.idempotencyKeyHash()
        ).then(lockFamily(command.projectId(), command.profileFamilyId()))
            .flatMap(ignored -> replay(
                command.projectId(),
                "RETIRE",
                command.idempotencyKeyHash(),
                command.requestFingerprint()
            ).flatMap(replay -> versionByProfile(
                command.projectId(),
                replay.profileId()
            ).flatMap(rows::hydrate)).switchIfEmpty(
                versionByFamilyAndNumber(
                    command.projectId(),
                    command.profileFamilyId(),
                    command.version()
                ).flatMap(target -> {
                    if (target.defaultProfile()) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.CONFLICT,
                            "DEFAULT_PROFILE_CANNOT_BE_RETIRED"
                        ));
                    }
                    if (target.availabilityStatus()
                        != AvailabilityStatus.PUBLISHED) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.CONFLICT,
                            "PROFILE_ALREADY_RETIRED"
                        ));
                    }
                    return retireBinding(command, target)
                        .filter(updated -> updated == 1)
                        .switchIfEmpty(Mono.error(
                            new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "PROFILE_RETIREMENT_CONFLICT"
                            )
                        ))
                        .then(updateFamily(command))
                        .then(insertLifecycleEvent(
                            command,
                            target,
                            "PROFILE_RETIRED",
                            command.reasonCode()
                        ))
                        .then(insertCommand(
                            command,
                            "RETIRE",
                            target
                        ))
                        .then(versionByProfile(
                            command.projectId(),
                            target.profileId()
                        ).flatMap(rows::hydrate));
                })
            ));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<Void> removeFamily(RemoveFamilyCommand command) {
        Mono<Boolean> operation = advisoryLock(
            command.idempotencyKeyHash()
        ).then(
            findFamilyRemovalReplay(command)
                .map(ignored -> true)
                .switchIfEmpty(Mono.defer(() -> lockFamily(
                        command.projectId(),
                        command.profileFamilyId()
                    )
                    .switchIfEmpty(exactFailure(
                        FailureKind.NOT_FOUND,
                        "PROFILE_FAMILY_NOT_FOUND"
                    ))
                    .flatMap(ignored -> findRemovalState(command))
                    .flatMap(state -> validateRemoval(state)
                        .then(markFamilyRemoved(command))
                        .filter(updated -> updated == 1L)
                        .switchIfEmpty(exactFailure(
                            FailureKind.CONFLICT,
                            "PROFILE_FAMILY_REMOVAL_CONFLICT"
                        ))
                        .then(insertFamilyRemovalEvent(command))
                        .then(insertCommand(
                            command.projectId(),
                            "REMOVE_FAMILY",
                            command.idempotencyKeyHash(),
                            command.requestFingerprint(),
                            command.profileFamilyId(),
                            null,
                            null,
                            null,
                            command.actorId(),
                            command.occurredAt()
                        ))
                        .thenReturn(true))))
        );
        return transactions.transactional(operation).then();
    }

    private Mono<ProfileVersion> publishFresh(
        PublishProfileCommand command,
        UUID familyId
    ) {
        if (!compiler.valid(command.snapshot())
            || !PROFILE_SCHEMA_VERSION.equals(
                command.snapshot().profileSchemaVersion()
            )) {
            return Mono.error(new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_PUBLICATION_SNAPSHOT_INVALID"
            ));
        }
        return lockDraft(command.projectId(), command.draftId())
            .flatMap(draft -> {
                if (!"DRAFT".equals(draft.status())) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "PROFILE_PUBLISHED_IMMUTABLE"
                    ));
                }
                if (draft.revision() != command.expectedRevision()) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.PRECONDITION_FAILED,
                        "PROFILE_DRAFT_VERSION_CONFLICT"
                    ));
                }
                if (!"VALID".equals(draft.validationState())
                    || !command.snapshot().formFingerprint().equals(
                    draft.configFingerprint()
                ) || !sameJson(
                    command.snapshot().form(),
                    draft.formJson()
                )) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.UNPROCESSABLE_ENTITY,
                        "PROFILE_DRAFT_VALIDATION_REQUIRED"
                    ));
                }
                return nextVersion(command.projectId(), familyId)
                    .flatMap(version -> persistPublishedVersion(
                        command,
                        familyId,
                        version
                    ));
            });
    }

    private Mono<ProfileVersion> publishExactSuccessorFresh(
        PublishExactSuccessorCommand command,
        UUID familyId
    ) {
        if (!compiler.valid(command.snapshot())
            || !PROFILE_SCHEMA_VERSION.equals(
                command.snapshot().profileSchemaVersion()
            )) {
            return exactFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_PUBLICATION_SNAPSHOT_INVALID"
            );
        }
        return lockDraft(command.projectId(), command.draftId())
            .switchIfEmpty(exactFailure(
                FailureKind.NOT_FOUND,
                "PROFILE_DRAFT_NOT_FOUND"
            ))
            .flatMap(draft -> validateExactDraft(command, draft))
            .then(validateSourceAuthority(command, familyId, true))
            .flatMap(source -> validateExactVersionWindow(
                command,
                familyId,
                false
            ).then(lockAndValidateActiveCatalog(
                command,
                source.form()
            )).then(persistExactSuccessor(command, familyId)));
    }

    private Mono<ProfileVersion> replayExactSuccessor(
        PublishExactSuccessorCommand command,
        UUID familyId,
        CommandReplay replay
    ) {
        return validateSourceAuthority(command, familyId, false)
            .flatMap(source -> validateExactVersionWindow(
                command,
                familyId,
                true
            ).then(lockAndValidateActiveCatalog(
                command,
                source.form()
            )).then(versionByProfile(
                command.projectId(),
                replay.profileId()
            )))
            .switchIfEmpty(exactFailure(
                FailureKind.CONFLICT,
                "PROFILE_EXACT_SUCCESSOR_REPLAY_TARGET_MISSING"
            ))
            .flatMap(target -> {
                boolean exact = target.profileFamilyId().equals(familyId)
                    && target.version() == command.expectedTargetVersion()
                    && target.availabilityStatus()
                        == AvailabilityStatus.PUBLISHED
                    && target.defaultProfile()
                    && target.configFingerprint().equals(
                        command.snapshot().snapshotFingerprint()
                    )
                    && target.snapshot().equals(command.snapshot());
                return exact
                    ? rows.hydrate(target)
                    : exactFailure(
                        FailureKind.CONFLICT,
                        "PROFILE_EXACT_SUCCESSOR_REPLAY_MISMATCH"
                    );
            });
    }

    private Mono<Void> validateExactDraft(
        PublishExactSuccessorCommand command,
        DraftLock draft
    ) {
        if (!"DRAFT".equals(draft.status())) {
            return exactFailure(
                FailureKind.CONFLICT,
                "PROFILE_PUBLISHED_IMMUTABLE"
            );
        }
        if (draft.revision() != command.expectedRevision()) {
            return exactFailure(
                FailureKind.PRECONDITION_FAILED,
                "PROFILE_DRAFT_VERSION_CONFLICT"
            );
        }
        if (!"VALID".equals(draft.validationState())
            || !command.snapshot().formFingerprint().equals(
                draft.configFingerprint()
            ) || !sameJson(
                command.snapshot().form(),
                draft.formJson()
            )) {
            return exactFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_DRAFT_VALIDATION_REQUIRED"
            );
        }
        return Mono.empty();
    }

    private Mono<SourceAuthority> validateSourceAuthority(
        PublishExactSuccessorCommand command,
        UUID familyId,
        boolean verifyExpectedDefault
    ) {
        return database.sql("""
                SELECT profile.version,
                       binding.profile_family_id,
                       binding.availability_status,
                       defaults.profile_id IS NOT NULL AS is_default,
                       snapshot.publication_snapshot_json
                           ->> 'formFingerprint' AS form_fingerprint,
                       snapshot.publication_snapshot_json
                  FROM push_evaluation_profiles profile
                  JOIN push_evaluation_profile_version_bindings binding
                    ON binding.project_id = profile.project_id
                   AND binding.profile_id = profile.id
                  JOIN push_profile_publication_snapshots snapshot
                    ON snapshot.project_id = profile.project_id
                   AND snapshot.profile_id = profile.id
                  LEFT JOIN push_evaluation_profile_defaults defaults
                    ON defaults.project_id = profile.project_id
                   AND defaults.profile_id = profile.id
                 WHERE profile.project_id = :projectId
                   AND profile.id = :profileId
                   AND binding.profile_schema_version IN (
                       'push-evaluation-profile-v1', :schemaVersion
                   )
                 FOR SHARE OF profile, binding
                """)
            .bind("projectId", command.projectId())
            .bind("profileId", command.expectedSourceProfileId())
            .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> new SourceAuthority(
                requiredUuid(row, "profile_family_id"),
                requiredInt(row, "version"),
                requiredText(row, "availability_status"),
                requiredBoolean(row, "is_default"),
                requiredText(row, "form_fingerprint"),
                rows.snapshot(row.get("publication_snapshot_json")).form()
            ))
            .one()
            .switchIfEmpty(exactFailure(
                FailureKind.CONFLICT,
                "PROFILE_EXACT_SUCCESSOR_SOURCE_MISSING"
            ))
            .flatMap(source -> {
                boolean exact = source.profileFamilyId().equals(familyId)
                    && source.version()
                        == command.expectedSourceVersion()
                    && "PUBLISHED".equals(source.availabilityStatus())
                    && source.formFingerprint().equals(
                        command.expectedSourceSnapshotDigest()
                    )
                    && (!verifyExpectedDefault
                        || source.defaultProfile()
                            == command.expectedSourceDefault());
                return exact
                    ? Mono.just(source)
                    : exactFailure(
                        FailureKind.CONFLICT,
                        "PROFILE_EXACT_SUCCESSOR_SOURCE_DRIFT"
                    );
            });
    }

    private Mono<Void> validateExactVersionWindow(
        PublishExactSuccessorCommand command,
        UUID familyId,
        boolean replay
    ) {
        return database.sql("""
                SELECT COALESCE(max(profile.version), 0) AS max_version
                  FROM push_evaluation_profile_version_bindings binding
                  JOIN push_evaluation_profiles profile
                    ON profile.project_id = binding.project_id
                   AND profile.id = binding.profile_id
                 WHERE binding.project_id = :projectId
                   AND binding.profile_family_id = :familyId
                   AND binding.profile_schema_version IN (
                       'push-evaluation-profile-v1', :schemaVersion
                   )
                """)
            .bind("projectId", command.projectId())
            .bind("familyId", familyId)
            .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> requiredInt(row, "max_version"))
            .one()
            .flatMap(maxVersion -> maxVersion == (replay
                    ? command.expectedTargetVersion()
                    : command.expectedTargetVersion() - 1)
                ? Mono.empty()
                : exactFailure(
                    FailureKind.CONFLICT,
                    replay
                        ? "PROFILE_EXACT_SUCCESSOR_REPLAY_WINDOW_DRIFT"
                        : "PROFILE_EXACT_SUCCESSOR_VERSION_WINDOW_DRIFT"
                ));
    }

    private Mono<Void> lockAndValidateActiveCatalog(
        PublishExactSuccessorCommand command,
        ConfigurableProfileForm sourceForm
    ) {
        return lockActiveEvaluatorCatalog().then(database.sql("""
                SELECT definition.evaluator_code,
                       definition.current_version_id,
                       version.version_number
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions version
                    ON version.evaluator_code = definition.evaluator_code
                   AND version.id = definition.current_version_id
                 WHERE definition.lifecycle_state = 'ACTIVE'
                 ORDER BY definition.evaluator_code
                 FOR SHARE OF definition
                """)
            .map((row, metadata) -> new ExpectedEvaluatorHead(
                requiredText(row, "evaluator_code"),
                requiredUuid(row, "current_version_id"),
                "stored-evaluator-version-"
                    + requiredInt(row, "version_number")
            ))
            .all()
            .collectList()
            .flatMap(actualHeads -> {
                List<ExpectedEvaluatorHead> expectedHeads = command
                    .expectedActiveEvaluatorHeads().stream()
                    .sorted(Comparator.comparing(
                        ExpectedEvaluatorHead::evaluatorCode
                    ))
                    .toList();
                if (actualHeads.size()
                        != command.expectedActiveEvaluatorCount()
                    || !actualHeads.equals(expectedHeads)
                    || !activeCatalogDigest(actualHeads).equals(
                        command.expectedActiveEvaluatorCatalogDigest()
                    )) {
                    return exactFailure(
                        FailureKind.CONFLICT,
                        "PROFILE_EXACT_SUCCESSOR_CATALOG_DRIFT"
                    );
                }
                Map<String, UUID> currentHeads = actualHeads.stream()
                    .collect(java.util.stream.Collectors.toMap(
                        ExpectedEvaluatorHead::evaluatorCode,
                        ExpectedEvaluatorHead::evaluatorVersionId
                    ));
                boolean exactBindings = command.snapshot().form()
                    .evaluatorBindings().size() == actualHeads.size()
                    && command.snapshot().form().evaluatorBindings()
                    .stream().allMatch(binding -> Objects.equals(
                        currentHeads.get(binding.evaluatorCode()),
                        binding.evaluatorVersionId()
                    ));
                return exactBindings
                    ? validateExactTargetForm(
                        command,
                        sourceForm,
                        actualHeads
                    )
                    : exactFailure(
                        FailureKind.CONFLICT,
                        "PROFILE_EXACT_SUCCESSOR_BINDING_DRIFT"
                    );
            }));
    }

    private Mono<Void> lockActiveEvaluatorCatalog() {
        // The definition rows own lifecycle and current-version pointers, so
        // their SHARE lock freezes the effective catalog. Immutable version
        // rows and publication snapshots need only SELECT; row-locking them
        // would incorrectly require mutation privileges from qa_runtime.
        return database.sql("""
                LOCK TABLE push_evaluator_template_definitions IN SHARE MODE
                """)
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> validateExactTargetForm(
        PublishExactSuccessorCommand command,
        ConfigurableProfileForm sourceForm,
        List<ExpectedEvaluatorHead> actualHeads
    ) {
        Map<String, UUID> currentHeads = actualHeads.stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(
                ExpectedEvaluatorHead::evaluatorCode,
                ExpectedEvaluatorHead::evaluatorVersionId
            ));
        ConfigurableProfileForm successorSource = sourceForm.forNewDraft();
        List<String> sourceCodes = successorSource.evaluatorBindings().stream()
            .map(EvaluatorSelection::evaluatorCode)
            .toList();
        if (sourceCodes.size() != currentHeads.size()
            || !currentHeads.keySet().equals(
                java.util.Set.copyOf(sourceCodes)
            )) {
            return exactFailure(
                FailureKind.CONFLICT,
                "PROFILE_EXACT_SUCCESSOR_SOURCE_CATALOG_DRIFT"
            );
        }
        List<EvaluatorSelection> reboundBindings = successorSource
            .evaluatorBindings().stream()
            .map(binding -> new EvaluatorSelection(
                binding.evaluatorCode(),
                currentHeads.get(binding.evaluatorCode()),
                binding.referenceBindings(),
                binding.referenceEntryBindings(),
                binding.enabled()
            ))
            .toList();
        PushScoreFormulaContracts.ScoreFormulaDefinition reboundFormula =
            rebindFormula(successorSource.scoreFormula(), currentHeads);
        ConfigurableProfileForm expectedTarget = new ConfigurableProfileForm(
            successorSource.schemaVersion(),
            successorSource.name(),
            successorSource.description(),
            successorSource.preset(),
            reboundBindings,
            reboundFormula,
            successorSource.decisionPolicy()
        );
        return sameCanonicalJson(
            expectedTarget,
            command.snapshot().form()
        ) ? Mono.empty() : exactFailure(
            FailureKind.CONFLICT,
            "PROFILE_EXACT_SUCCESSOR_TARGET_FORM_DRIFT"
        );
    }

    private static PushScoreFormulaContracts.ScoreFormulaDefinition
        rebindFormula(
        PushScoreFormulaContracts.ScoreFormulaDefinition source,
        Map<String, UUID> currentHeads
    ) {
        if (source == null) {
            return null;
        }
        List<PushScoreFormulaContracts.EvaluatorWeight> reboundWeights =
            source.evaluatorWeights().stream()
                .map(weight -> new PushScoreFormulaContracts.EvaluatorWeight(
                    weight.evaluatorCode(),
                    Objects.requireNonNull(
                        currentHeads.get(weight.evaluatorCode()),
                        "Formula evaluator must belong to the source form"
                    ),
                    weight.groupId(),
                    weight.weight(),
                    weight.aggregation(),
                    weight.participatesInCalculation(),
                    weight.enabled()
                ))
                .toList();
        return new PushScoreFormulaContracts.ScoreFormulaDefinition(
            source.schemaVersion(),
            source.reducer(),
            source.groups(),
            reboundWeights,
            source.missingResultPolicy(),
            source.minimumCoverage(),
            source.displayBands(),
            source.roundingPolicy(),
            source.scoreBandOverrides()
        );
    }

    private boolean sameCanonicalJson(Object expected, Object actual) {
        return objectMapper.valueToTree(expected).equals(
            objectMapper.valueToTree(actual)
        );
    }

    private String activeCatalogDigest(
        List<ExpectedEvaluatorHead> heads
    ) {
        try {
            List<Map<String, Object>> canonical = heads.stream()
                .sorted(Comparator.comparing(
                    ExpectedEvaluatorHead::evaluatorCode
                ))
                .map(head -> {
                    Map<String, Object> value = new LinkedHashMap<>();
                    value.put("evaluatorCode", head.evaluatorCode());
                    value.put(
                        "evaluatorVersionId",
                        head.evaluatorVersionId().toString()
                    );
                    value.put("policyVersion", head.policyVersion());
                    return value;
                })
                .toList();
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    objectMapper.writeValueAsString(canonical)
                        .getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint the active evaluator catalog",
                error
            );
        }
    }

    private Mono<ProfileVersion> persistExactSuccessor(
        PublishExactSuccessorCommand command,
        UUID familyId
    ) {
        UUID profileId = UUID.randomUUID();
        int version = command.expectedTargetVersion();
        return insertProfile(command, profileId, version)
            .then(insertVersionBinding(command, familyId, profileId))
            .then(insertPublicationSnapshot(command, familyId, profileId))
            .then(updatePublishedDraft(command))
            .filter(updated -> updated == 1)
            .switchIfEmpty(exactFailure(
                FailureKind.PRECONDITION_FAILED,
                "PROFILE_DRAFT_VERSION_CONFLICT"
            ))
            .then(updatePublishedFamily(command, familyId))
            .then(upsertExactDefault(command, familyId, profileId))
            .then(insertExactSuccessorEvents(
                command,
                familyId,
                profileId,
                version
            ))
            .then(insertCommand(
                command.projectId(),
                "PUBLISH",
                command.idempotencyKeyHash(),
                command.requestFingerprint(),
                familyId,
                command.draftId(),
                profileId,
                version,
                command.actorId(),
                command.occurredAt()
            ))
            .then(versionByProfile(
                command.projectId(),
                profileId
            ).flatMap(rows::hydrate));
    }

    private Mono<ProfileVersion> persistPublishedVersion(
        PublishProfileCommand command,
        UUID familyId,
        int version
    ) {
        UUID profileId = UUID.randomUUID();
        return insertProfile(command, profileId, version)
            .then(insertVersionBinding(
                command,
                familyId,
                profileId
            ))
            .then(insertPublicationSnapshot(
                command,
                familyId,
                profileId
            ))
            .then(updatePublishedDraft(command))
            .filter(updated -> updated == 1)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "PROFILE_DRAFT_VERSION_CONFLICT"
            )))
            .then(updatePublishedFamily(command, familyId))
            .then(insertPublishEvent(
                command,
                familyId,
                profileId,
                version
            ))
            .then(insertCommand(
                command.projectId(),
                "PUBLISH",
                command.idempotencyKeyHash(),
                command.requestFingerprint(),
                familyId,
                command.draftId(),
                profileId,
                version,
                command.actorId(),
                command.occurredAt()
            ))
            .then(versionByProfile(
                command.projectId(),
                profileId
            ).flatMap(rows::hydrate));
    }

    private Mono<Void> advisoryLock(String idempotencyKeyHash) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(
                    hashtextextended(:idempotencyKeyHash, 528)
                )
                """)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .fetch()
            .all()
            .then();
    }

    private Mono<Void> lockProjectDefaultAuthority(UUID projectId) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(
                    hashtextextended(
                        'push-profile-default:' || :projectId,
                        529
                    )
                )
                """)
            .bind("projectId", projectId.toString())
            .fetch()
            .all()
            .then();
    }

    private Mono<UUID> lockFamilyForDraft(
        UUID projectId,
        UUID draftId
    ) {
        return database.sql("""
                SELECT family.id
                  FROM push_evaluation_profile_drafts draft
                  JOIN push_evaluation_profile_families family
                    ON family.project_id = draft.project_id
                   AND family.id = draft.profile_family_id
                 WHERE draft.project_id = :projectId
                   AND draft.id = :draftId
                   AND draft.form_schema_version = :schemaVersion
                   AND family.removed_at IS NULL
                 FOR UPDATE OF family
                """)
            .bind("projectId", projectId)
            .bind("draftId", draftId)
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one();
    }

    private Mono<UUID> lockFamily(UUID projectId, UUID familyId) {
        return database.sql("""
                SELECT family.id
                  FROM push_evaluation_profile_families family
                 WHERE family.project_id = :projectId
                   AND family.id = :familyId
                   AND family.removed_at IS NULL
                   AND (
                       EXISTS (
                           SELECT 1
                             FROM push_evaluation_profile_drafts draft
                            WHERE draft.project_id = family.project_id
                              AND draft.profile_family_id = family.id
                              AND draft.form_schema_version
                                  = :formSchemaVersion
                       )
                       OR EXISTS (
                           SELECT 1
                             FROM push_evaluation_profile_version_bindings
                                  binding
                            WHERE binding.project_id = family.project_id
                              AND binding.profile_family_id = family.id
                              AND binding.profile_schema_version
                                  IN (
                                      'push-evaluation-profile-v1',
                                      :profileSchemaVersion
                                  )
                       )
                   )
                 FOR UPDATE OF family
                """)
            .bind("projectId", projectId)
            .bind("familyId", familyId)
            .bind("formSchemaVersion", FORM_SCHEMA_VERSION)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> requiredUuid(row, "id"))
            .one();
    }

    private Mono<DraftLock> lockDraft(UUID projectId, UUID draftId) {
        return database.sql("""
                SELECT status, revision, validation_state,
                       config_fingerprint, form_json
                  FROM push_evaluation_profile_drafts
                 WHERE project_id = :projectId
                   AND id = :draftId
                   AND form_schema_version = :schemaVersion
                 FOR UPDATE
                """)
            .bind("projectId", projectId)
            .bind("draftId", draftId)
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .map((row, metadata) -> new DraftLock(
                requiredText(row, "status"),
                requiredLong(row, "revision"),
                requiredText(row, "validation_state"),
                row.get("config_fingerprint", String.class),
                row.get("form_json")
            ))
            .one();
    }

    private Mono<CommandReplay> replay(
        UUID projectId,
        String operation,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {
        return database.sql("""
                SELECT request_fingerprint, profile_id
                  FROM push_evaluation_profile_commands
                 WHERE project_id = :projectId
                   AND operation = :operation
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", projectId)
            .bind("operation", operation)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .map((row, metadata) -> new CommandReplay(
                requiredText(row, "request_fingerprint"),
                requiredUuid(row, "profile_id")
            ))
            .one()
            .flatMap(replay -> replay.requestFingerprint().equals(
                requestFingerprint
            ) ? Mono.just(replay) : Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                "IDEMPOTENCY_KEY_REUSED"
            )));
    }

    private Mono<FamilyRemovalReplay> findFamilyRemovalReplay(
        RemoveFamilyCommand command
    ) {
        return database.sql("""
                SELECT request_fingerprint, profile_family_id
                  FROM push_evaluation_profile_commands
                 WHERE project_id = :projectId
                   AND operation = 'REMOVE_FAMILY'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, metadata) -> new FamilyRemovalReplay(
                requiredText(row, "request_fingerprint"),
                requiredUuid(row, "profile_family_id")
            ))
            .one()
            .flatMap(replay -> {
                if (!replay.requestFingerprint().equals(
                    command.requestFingerprint()
                ) || !replay.profileFamilyId().equals(
                    command.profileFamilyId()
                )) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED"
                    ));
                }
                return Mono.just(replay);
            });
    }

    private Mono<RemovalState> findRemovalState(
        RemoveFamilyCommand command
    ) {
        return database.sql("""
                SELECT EXISTS (
                           SELECT 1
                             FROM push_evaluation_profile_drafts draft
                            WHERE draft.project_id = family.project_id
                              AND draft.profile_family_id = family.id
                              AND draft.form_schema_version
                                  = :formSchemaVersion
                              AND draft.status = 'DRAFT'
                       ) AS active_draft,
                       EXISTS (
                           SELECT 1
                             FROM push_evaluation_profile_version_bindings
                                  binding
                            WHERE binding.project_id = family.project_id
                              AND binding.profile_family_id = family.id
                              AND binding.profile_schema_version
                                  IN (
                                      'push-evaluation-profile-v1',
                                      :profileSchemaVersion
                                  )
                              AND binding.availability_status = 'PUBLISHED'
                       ) AS active_version,
                       EXISTS (
                           SELECT 1
                             FROM push_evaluation_profile_defaults defaults
                            WHERE defaults.project_id = family.project_id
                              AND defaults.profile_family_id = family.id
                       ) AS default_profile
                  FROM push_evaluation_profile_families family
                 WHERE family.project_id = :projectId
                   AND family.id = :familyId
                   AND family.removed_at IS NULL
                """)
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .bind("formSchemaVersion", FORM_SCHEMA_VERSION)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> new RemovalState(
                requiredBoolean(row, "active_draft"),
                requiredBoolean(row, "active_version"),
                requiredBoolean(row, "default_profile")
            ))
            .one();
    }

    private static Mono<Void> validateRemoval(RemovalState state) {
        if (state.defaultProfile()) {
            return exactFailure(
                FailureKind.CONFLICT,
                "DEFAULT_PROFILE_CANNOT_BE_REMOVED"
            );
        }
        if (state.activeDraft()) {
            return exactFailure(
                FailureKind.CONFLICT,
                "PROFILE_ACTIVE_DRAFT_MUST_BE_ABANDONED"
            );
        }
        if (state.activeVersion()) {
            return exactFailure(
                FailureKind.CONFLICT,
                "PROFILE_ACTIVE_VERSION_MUST_BE_RETIRED"
            );
        }
        return Mono.empty();
    }

    private Mono<Long> markFamilyRemoved(RemoveFamilyCommand command) {
        return database.sql("""
                UPDATE push_evaluation_profile_families
                   SET removed_by = :actorId,
                       removed_at = :occurredAt,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND id = :familyId
                   AND removed_at IS NULL
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .fetch()
            .rowsUpdated();
    }

    private Mono<Void> insertFamilyRemovalEvent(
        RemoveFamilyCommand command
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profile_events (
                    id, project_id, profile_family_id, draft_id,
                    profile_id, event_type, reason_code, actor_id,
                    old_config_fingerprint, new_config_fingerprint,
                    old_prompt_digest, new_prompt_digest,
                    request_fingerprint, metadata_json, occurred_at
                ) VALUES (
                    :id, :projectId, :familyId, NULL,
                    NULL, 'PROFILE_FAMILY_REMOVED', 'PROFILE_USER_REMOVED',
                    :actorId, NULL, NULL, NULL, NULL,
                    :requestFingerprint, :metadataJson, :occurredAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .bind("actorId", command.actorId())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("metadataJson", json(Map.of(
                "apiContract", "v1",
                "catalogState", "REMOVED"
            )))
            .bind("occurredAt", timestamp(command.occurredAt()))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Integer> nextVersion(UUID projectId, UUID familyId) {
        return database.sql("""
                SELECT COALESCE(max(profile.version), 0) + 1
                           AS next_version
                  FROM push_evaluation_profile_version_bindings binding
                  JOIN push_evaluation_profiles profile
                    ON profile.project_id = binding.project_id
                   AND profile.id = binding.profile_id
                 WHERE binding.project_id = :projectId
                   AND binding.profile_family_id = :familyId
                """)
            .bind("projectId", projectId)
            .bind("familyId", familyId)
            .map((row, metadata) -> requiredInt(row, "next_version"))
            .one();
    }

    private Mono<Void> insertProfile(
        PublishProfileCommand command,
        UUID profileId,
        int version
    ) {
        return insertProfile(
            command.projectId(),
            command.snapshot(),
            command.actorId(),
            command.occurredAt(),
            profileId,
            version
        );
    }

    private Mono<Void> insertProfile(
        PublishExactSuccessorCommand command,
        UUID profileId,
        int version
    ) {
        return insertProfile(
            command.projectId(),
            command.snapshot(),
            command.actorId(),
            command.occurredAt(),
            profileId,
            version
        );
    }

    private Mono<Void> insertProfile(
        UUID projectId,
        PublicationSnapshot snapshot,
        String actorId,
        Instant occurredAt,
        UUID profileId,
        int version
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile,
                    brand_policy, rules_json, thresholds_json,
                    model_capability_profile,
                    config_fingerprint, created_by,
                    created_at, updated_at
                ) VALUES (
                    :id, :projectId, :name, :version, 'PUBLISHED',
                    :schemaVersion, :platformProfile,
                    :brandPolicy, :rulesJson, :thresholdsJson,
                    :modelProfile,
                    :configFingerprint, :actorId,
                    :occurredAt, :occurredAt
                )
                """)
            .bind("id", profileId)
            .bind("projectId", projectId)
            .bind("name", snapshot.form().name())
            .bind("version", version)
            .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
            .bind(
                "platformProfile",
                json(compiler.profileMetadata(snapshot))
            )
            .bind("brandPolicy", json(compiler.brandPolicy(snapshot)))
            .bind("rulesJson", json(compiler.rules(snapshot)))
            .bind("thresholdsJson", json(compiler.thresholds(snapshot)))
            .bind(
                "modelProfile",
                json(compiler.modelCapabilityProfile(snapshot))
            )
            .bind("configFingerprint", snapshot.snapshotFingerprint())
            .bind("actorId", actorId)
            .bind("occurredAt", timestamp(occurredAt))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> insertVersionBinding(
        PublishProfileCommand command,
        UUID familyId,
        UUID profileId
    ) {
        return insertVersionBinding(
            command.projectId(),
            command.occurredAt(),
            familyId,
            profileId
        );
    }

    private Mono<Void> insertVersionBinding(
        PublishExactSuccessorCommand command,
        UUID familyId,
        UUID profileId
    ) {
        return insertVersionBinding(
            command.projectId(),
            command.occurredAt(),
            familyId,
            profileId
        );
    }

    private Mono<Void> insertVersionBinding(
        UUID projectId,
        Instant occurredAt,
        UUID familyId,
        UUID profileId
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profile_version_bindings (
                    profile_id, project_id, profile_family_id,
                    availability_status, profile_schema_version,
                    published_at, retired_by, retired_at,
                    retirement_reason_code
                ) VALUES (
                    :profileId, :projectId, :familyId,
                    'PUBLISHED', :schemaVersion,
                    :publishedAt, NULL, NULL, NULL
                )
                """)
            .bind("profileId", profileId)
            .bind("projectId", projectId)
            .bind("familyId", familyId)
            .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
            .bind("publishedAt", timestamp(occurredAt))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> insertPublicationSnapshot(
        PublishProfileCommand command,
        UUID familyId,
        UUID profileId
    ) {
        return insertPublicationSnapshot(
            command.projectId(),
            command.snapshot(),
            command.actorId(),
            command.occurredAt(),
            familyId,
            profileId
        );
    }

    private Mono<Void> insertPublicationSnapshot(
        PublishExactSuccessorCommand command,
        UUID familyId,
        UUID profileId
    ) {
        return insertPublicationSnapshot(
            command.projectId(),
            command.snapshot(),
            command.actorId(),
            command.occurredAt(),
            familyId,
            profileId
        );
    }

    private Mono<Void> insertPublicationSnapshot(
        UUID projectId,
        PublicationSnapshot snapshot,
        String actorId,
        Instant occurredAt,
        UUID familyId,
        UUID profileId
    ) {
        return database.sql("""
                INSERT INTO push_profile_publication_snapshots (
                    project_id, profile_id, profile_family_id,
                    snapshot_version, form_schema_version,
                    profile_schema_version, form_fingerprint,
                    snapshot_fingerprint, policy_version,
                    policy_digest, rule_catalog_digest,
                    score_definition_version,
                    score_definition_digest,
                    publication_snapshot_json,
                    created_by, created_at
                ) VALUES (
                    :projectId, :profileId, :familyId,
                    :snapshotVersion, :formSchemaVersion,
                    :profileSchemaVersion, :formFingerprint,
                    :snapshotFingerprint, :policyVersion,
                    :policyDigest, :ruleCatalogDigest,
                    :scoreDefinitionVersion,
                    :scoreDefinitionDigest,
                    :snapshotJson, :actorId, :occurredAt
                )
                """)
            .bind("projectId", projectId)
            .bind("profileId", profileId)
            .bind("familyId", familyId)
            .bind("snapshotVersion", snapshot.snapshotVersion())
            .bind("formSchemaVersion", snapshot.formSchemaVersion())
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .bind("formFingerprint", snapshot.formFingerprint())
            .bind("snapshotFingerprint", snapshot.snapshotFingerprint())
            .bind("policyVersion", snapshot.policy().policyVersion())
            .bind("policyDigest", snapshot.policy().policyDigest())
            .bind(
                "ruleCatalogDigest",
                snapshot.policy().ruleCatalogDigest()
            )
            .bind(
                "scoreDefinitionVersion",
                snapshot.score().definitionVersion()
            )
            .bind(
                "scoreDefinitionDigest",
                snapshot.score().definitionDigest()
            )
            .bind("snapshotJson", json(snapshot))
            .bind("actorId", actorId)
            .bind("occurredAt", timestamp(occurredAt))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Long> updatePublishedDraft(
        PublishProfileCommand command
    ) {
        return updatePublishedDraft(
            command.projectId(),
            command.draftId(),
            command.expectedRevision(),
            command.snapshot().formFingerprint(),
            command.actorId(),
            command.occurredAt()
        );
    }

    private Mono<Long> updatePublishedDraft(
        PublishExactSuccessorCommand command
    ) {
        return updatePublishedDraft(
            command.projectId(),
            command.draftId(),
            command.expectedRevision(),
            command.snapshot().formFingerprint(),
            command.actorId(),
            command.occurredAt()
        );
    }

    private Mono<Long> updatePublishedDraft(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        String formFingerprint,
        String actorId,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_evaluation_profile_drafts
                   SET status = 'PUBLISHED',
                       revision = revision + 1,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND id = :draftId
                   AND form_schema_version = :schemaVersion
                   AND status = 'DRAFT'
                   AND validation_state = 'VALID'
                   AND config_fingerprint = :formFingerprint
                   AND revision = :expectedRevision
                """)
            .bind("actorId", actorId)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", projectId)
            .bind("draftId", draftId)
            .bind("schemaVersion", FORM_SCHEMA_VERSION)
            .bind(
                "formFingerprint",
                formFingerprint
            )
            .bind("expectedRevision", expectedRevision)
            .fetch()
            .rowsUpdated();
    }

    private Mono<Void> updatePublishedFamily(
        PublishProfileCommand command,
        UUID familyId
    ) {
        return updatePublishedFamily(
            command.projectId(),
            command.snapshot(),
            command.actorId(),
            command.occurredAt(),
            familyId
        );
    }

    private Mono<Void> updatePublishedFamily(
        PublishExactSuccessorCommand command,
        UUID familyId
    ) {
        return updatePublishedFamily(
            command.projectId(),
            command.snapshot(),
            command.actorId(),
            command.occurredAt(),
            familyId
        );
    }

    private Mono<Void> updatePublishedFamily(
        UUID projectId,
        PublicationSnapshot snapshot,
        String actorId,
        Instant occurredAt,
        UUID familyId
    ) {
        return database.sql("""
                UPDATE push_evaluation_profile_families
                   SET display_name = :name,
                       description = :description,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND id = :familyId
                """)
            .bind("name", snapshot.form().name())
            .bind(
                "description",
                snapshot.form().description()
            )
            .bind("actorId", actorId)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", projectId)
            .bind("familyId", familyId)
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> insertPublishEvent(
        PublishProfileCommand command,
        UUID familyId,
        UUID profileId,
        int version
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("apiContract", "v1");
        metadata.put("profileVersion", version);
        metadata.put(
            "snapshotFingerprint",
            command.snapshot().snapshotFingerprint()
        );
        metadata.put(
            "policyDigest",
            command.snapshot().policy().policyDigest()
        );
        metadata.put(
            "ruleCatalogDigest",
            command.snapshot().policy().ruleCatalogDigest()
        );
        metadata.put(
            "scoreDefinitionDigest",
            command.snapshot().score().definitionDigest()
        );
        return database.sql("""
                INSERT INTO push_evaluation_profile_events (
                    id, project_id, profile_family_id, draft_id,
                    profile_id, event_type, reason_code, actor_id,
                    old_config_fingerprint, new_config_fingerprint,
                    old_prompt_digest, new_prompt_digest,
                    request_fingerprint, metadata_json, occurred_at
                ) VALUES (
                    :id, :projectId, :familyId, :draftId,
                    :profileId, 'PROFILE_PUBLISHED',
                    'PROFILE_VALIDATED_AND_PUBLISHED', :actorId,
                    NULL, :configFingerprint,
                    NULL, NULL, :requestFingerprint,
                    :metadataJson, :occurredAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("familyId", familyId)
            .bind("draftId", command.draftId())
            .bind("profileId", profileId)
            .bind("actorId", command.actorId())
            .bind(
                "configFingerprint",
                command.snapshot().snapshotFingerprint()
            )
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("metadataJson", json(metadata))
            .bind("occurredAt", timestamp(command.occurredAt()))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> upsertExactDefault(
        PublishExactSuccessorCommand command,
        UUID familyId,
        UUID profileId
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profile_defaults (
                    project_id, profile_family_id, profile_id,
                    set_by, set_at
                ) VALUES (
                    :projectId, :familyId, :profileId,
                    :actorId, :occurredAt
                )
                ON CONFLICT (project_id)
                DO UPDATE SET
                    profile_family_id = EXCLUDED.profile_family_id,
                    profile_id = EXCLUDED.profile_id,
                    set_by = EXCLUDED.set_by,
                    set_at = EXCLUDED.set_at
                """)
            .bind("projectId", command.projectId())
            .bind("familyId", familyId)
            .bind("profileId", profileId)
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> insertExactSuccessorEvents(
        PublishExactSuccessorCommand command,
        UUID familyId,
        UUID profileId,
        int version
    ) {
        Map<String, Object> publishMetadata = new LinkedHashMap<>();
        publishMetadata.put("apiContract", "v1");
        publishMetadata.put("profileVersion", version);
        publishMetadata.put(
            "snapshotFingerprint",
            command.snapshot().snapshotFingerprint()
        );
        publishMetadata.put(
            "sourceProfileId",
            command.expectedSourceProfileId().toString()
        );
        publishMetadata.put(
            "sourceVersion",
            command.expectedSourceVersion()
        );
        publishMetadata.put(
            "activeEvaluatorCatalogDigest",
            command.expectedActiveEvaluatorCatalogDigest()
        );
        return insertExactSuccessorEvent(
            command,
            familyId,
            profileId,
            "PROFILE_PUBLISHED",
            "PROFILE_VALIDATED_AND_PUBLISHED",
            command.draftId(),
            null,
            command.snapshot().snapshotFingerprint(),
            publishMetadata
        ).then(insertExactSuccessorEvent(
            command,
            familyId,
            profileId,
            "DEFAULT_CHANGED",
            "DEFAULT_PROFILE_SELECTED",
            null,
            command.snapshot().snapshotFingerprint(),
            command.snapshot().snapshotFingerprint(),
            Map.of(
                "apiContract", "v1",
                "profileVersion", version,
                "atomicSuccessorPublication", true
            )
        ));
    }

    private Mono<Void> insertExactSuccessorEvent(
        PublishExactSuccessorCommand command,
        UUID familyId,
        UUID profileId,
        String eventType,
        String reasonCode,
        UUID draftId,
        String oldConfigFingerprint,
        String newConfigFingerprint,
        Map<String, Object> metadata
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_evaluation_profile_events (
                    id, project_id, profile_family_id, draft_id,
                    profile_id, event_type, reason_code, actor_id,
                    old_config_fingerprint, new_config_fingerprint,
                    old_prompt_digest, new_prompt_digest,
                    request_fingerprint, metadata_json, occurred_at
                ) VALUES (
                    :id, :projectId, :familyId, :draftId,
                    :profileId, :eventType, :reasonCode, :actorId,
                    :oldConfigFingerprint, :newConfigFingerprint,
                    NULL, NULL, :requestFingerprint,
                    :metadataJson, :occurredAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("familyId", familyId)
            .bind("profileId", profileId)
            .bind("eventType", eventType)
            .bind("reasonCode", reasonCode)
            .bind("actorId", command.actorId())
            .bind("newConfigFingerprint", newConfigFingerprint)
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("metadataJson", json(metadata))
            .bind("occurredAt", timestamp(command.occurredAt()));
        statement = bindNullable(
            statement,
            "draftId",
            draftId,
            UUID.class
        );
        statement = bindNullable(
            statement,
            "oldConfigFingerprint",
            oldConfigFingerprint,
            String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<Void> upsertDefault(
        VersionCommand command,
        VersionRow target
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profile_defaults (
                    project_id, profile_family_id, profile_id,
                    set_by, set_at
                ) VALUES (
                    :projectId, :familyId, :profileId,
                    :actorId, :occurredAt
                )
                ON CONFLICT (project_id)
                DO UPDATE SET
                    profile_family_id = EXCLUDED.profile_family_id,
                    profile_id = EXCLUDED.profile_id,
                    set_by = EXCLUDED.set_by,
                    set_at = EXCLUDED.set_at
                """)
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .bind("profileId", target.profileId())
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Long> retireBinding(
        VersionCommand command,
        VersionRow target
    ) {
        return database.sql("""
                UPDATE push_evaluation_profile_version_bindings
                   SET availability_status = 'RETIRED',
                       retired_by = :actorId,
                       retired_at = :occurredAt,
                       retirement_reason_code = :reasonCode
                 WHERE project_id = :projectId
                   AND profile_id = :profileId
                   AND profile_schema_version = :schemaVersion
                   AND availability_status = 'PUBLISHED'
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("reasonCode", command.reasonCode())
            .bind("projectId", command.projectId())
            .bind("profileId", target.profileId())
            .bind("schemaVersion", PROFILE_SCHEMA_VERSION)
            .fetch()
            .rowsUpdated();
    }

    private Mono<Void> updateFamily(VersionCommand command) {
        return database.sql("""
                UPDATE push_evaluation_profile_families
                   SET updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND id = :familyId
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> insertLifecycleEvent(
        VersionCommand command,
        VersionRow target,
        String eventType,
        String reasonCode
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_profile_events (
                    id, project_id, profile_family_id, draft_id,
                    profile_id, event_type, reason_code, actor_id,
                    old_config_fingerprint, new_config_fingerprint,
                    old_prompt_digest, new_prompt_digest,
                    request_fingerprint, metadata_json, occurred_at
                ) VALUES (
                    :id, :projectId, :familyId, NULL,
                    :profileId, :eventType, :reasonCode, :actorId,
                    :configFingerprint, :configFingerprint,
                    NULL, NULL, :requestFingerprint,
                    :metadataJson, :occurredAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("familyId", command.profileFamilyId())
            .bind("profileId", target.profileId())
            .bind("eventType", eventType)
            .bind("reasonCode", reasonCode)
            .bind("actorId", command.actorId())
            .bind("configFingerprint", target.configFingerprint())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("metadataJson", json(Map.of(
                "apiContract", "v1",
                "profileVersion", target.version()
            )))
            .bind("occurredAt", timestamp(command.occurredAt()))
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> insertCommand(
        VersionCommand command,
        String operation,
        VersionRow target
    ) {
        return insertCommand(
            command.projectId(),
            operation,
            command.idempotencyKeyHash(),
            command.requestFingerprint(),
            command.profileFamilyId(),
            null,
            target.profileId(),
            target.version(),
            command.actorId(),
            command.occurredAt()
        );
    }

    private Mono<Void> insertCommand(
        UUID projectId,
        String operation,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID familyId,
        UUID draftId,
        UUID profileId,
        Integer version,
        String actorId,
        Instant completedAt
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_evaluation_profile_commands (
                    id, project_id, operation,
                    idempotency_key_hash, request_fingerprint,
                    profile_family_id, draft_id, profile_id,
                    profile_version, actor_id, completed_at
                ) VALUES (
                    :id, :projectId, :operation,
                    :idempotencyKeyHash, :requestFingerprint,
                    :familyId, :draftId, :profileId,
                    :profileVersion, :actorId, :completedAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", projectId)
            .bind("operation", operation)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("requestFingerprint", requestFingerprint)
            .bind("familyId", familyId)
            .bind("actorId", actorId)
            .bind("completedAt", timestamp(completedAt));
        statement = bindNullable(
            statement,
            "draftId",
            draftId,
            UUID.class
        );
        statement = bindNullable(
            statement,
            "profileId",
            profileId,
            UUID.class
        );
        statement = bindNullable(
            statement,
            "profileVersion",
            version,
            Integer.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<VersionRow> versionByProfile(
        UUID projectId,
        UUID profileId
    ) {
        return database.sql(PushProfilePublicationRowMapper.versionSelect("""
                 WHERE binding.project_id = :projectId
                   AND binding.profile_id = :profileId
                   AND binding.profile_schema_version
                       IN (
                           'push-evaluation-profile-v1',
                           :profileSchemaVersion
                       )
                """))
            .bind("projectId", projectId)
            .bind("profileId", profileId)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> rows.versionRow(row))
            .one();
    }

    private Mono<VersionRow> versionByFamilyAndNumber(
        UUID projectId,
        UUID familyId,
        int version
    ) {
        return database.sql(PushProfilePublicationRowMapper.versionSelect("""
                 WHERE binding.project_id = :projectId
                   AND binding.profile_family_id = :familyId
                   AND profile.version = :version
                   AND binding.profile_schema_version
                       IN (
                           'push-evaluation-profile-v1',
                           :profileSchemaVersion
                       )
                """))
            .bind("projectId", projectId)
            .bind("familyId", familyId)
            .bind("version", version)
            .bind("profileSchemaVersion", PROFILE_SCHEMA_VERSION)
            .map((row, metadata) -> rows.versionRow(row))
            .one();
    }

    boolean sameJson(Object expected, Object actual) {
        try {
            JsonNode expectedJson = objectMapper.readTree(
                objectMapper.writeValueAsString(expected)
            );
            JsonNode actualJson = objectMapper.readTree(PushProfilePublicationRowMapper.jsonString(actual));
            return expectedJson.equals(actualJson);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not compare profile form snapshot",
                error
            );
        }
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not serialize profile lifecycle metadata",
                error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            return objectMapper.readValue(PushProfilePublicationRowMapper.jsonString(value), type);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored profile lifecycle metadata is invalid",
                error
            );
        }
    }

    private static DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec statement,
        String name,
        Object value,
        Class<?> type
    ) {
        return value == null
            ? statement.bindNull(name, type)
            : statement.bind(name, value);
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static <T> Mono<T> exactFailure(
        FailureKind kind,
        String code
    ) {
        return Mono.error(new PushQualityFailure(kind, code));
    }

    private record DraftLock(
        String status,
        long revision,
        String validationState,
        String configFingerprint,
        Object formJson
    ) {
    }

    private record CommandReplay(
        String requestFingerprint,
        UUID profileId
    ) {
    }

    private record FamilyRemovalReplay(
        String requestFingerprint,
        UUID profileFamilyId
    ) {
    }

    private record RemovalState(
        boolean activeDraft,
        boolean activeVersion,
        boolean defaultProfile
    ) {
    }

    private record SourceAuthority(
        UUID profileFamilyId,
        int version,
        String availabilityStatus,
        boolean defaultProfile,
        String formFingerprint,
        ConfigurableProfileForm form
    ) {
    }


}
