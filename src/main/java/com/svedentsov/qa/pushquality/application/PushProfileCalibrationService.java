package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort
        .StartCalibrationCommand;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROMPT_CALIBRATE;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.ACCEPTANCE_REPEATS;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.DEVELOPMENT_CASES;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.DEVELOPMENT_REPEATS;

/** Starts and reads durable checks for exact profile prompt versions. */
@Service
public final class PushProfileCalibrationService {

    private static final String DRAFT_NOT_FOUND =
            "Push evaluation profile draft not found";
    private static final String JOB_NOT_FOUND =
            "Push profile calibration job not found";
    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfileBuilderPort drafts;
    private final PushProfilePromptSnapshotResolver promptSnapshots;
    private final PushRowSemanticVersionPinProvider versions;
    private final PushSemanticCalibrationCorpusGenerator corpora;
    private final PushProfileCalibrationFingerprintFactory fingerprints;
    private final PushProfileCalibrationPort calibrations;
    private final Clock clock;

    public PushProfileCalibrationService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushProfileBuilderPort drafts,
            PushProfilePromptSnapshotResolver promptSnapshots,
            PushRowSemanticVersionPinProvider versions,
            PushSemanticCalibrationCorpusGenerator corpora,
            PushProfileCalibrationFingerprintFactory fingerprints,
            PushProfileCalibrationPort calibrations,
            Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer,
                "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
                permissions,
                "permissions"
        );
        this.drafts = Objects.requireNonNull(drafts, "drafts");
        this.promptSnapshots = Objects.requireNonNull(
                promptSnapshots,
                "promptSnapshots"
        );
        this.versions = Objects.requireNonNull(versions, "versions");
        this.corpora = Objects.requireNonNull(corpora, "corpora");
        this.fingerprints = Objects.requireNonNull(
                fingerprints,
                "fingerprints"
        );
        this.calibrations = Objects.requireNonNull(
                calibrations,
                "calibrations"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<CalibrationJobView> startDevelopment(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType,
            String idempotencyKey
    ) {
        return start(
                projectId,
                draftId,
                taskType,
                CheckKind.DEVELOPMENT,
                idempotencyKey
        );
    }

    public Mono<CalibrationJobView> startAcceptance(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType,
            String idempotencyKey
    ) {
        return start(
                projectId,
                draftId,
                taskType,
                CheckKind.ACCEPTANCE,
                idempotencyKey
        );
    }

    public Mono<CalibrationJobView> get(
            UUID projectId,
            UUID draftId,
            UUID jobId
    ) {
        return authorize(projectId)
                .then(calibrations.find(projectId, draftId, jobId))
                .switchIfEmpty(Mono.error(new NotFoundException(
                        JOB_NOT_FOUND
                )));
    }

    public Flux<CalibrationJobView> list(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType
    ) {
        return authorize(projectId)
                .then(requireDraft(projectId, draftId))
                .thenMany(calibrations.list(projectId, draftId, taskType));
    }

    private Mono<CalibrationJobView> start(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType,
            CheckKind kind,
            String idempotencyKey
    ) {
        Objects.requireNonNull(draftId, "draftId");
        Objects.requireNonNull(taskType, "taskType");
        String keyHash = idempotencyHash(idempotencyKey);
        return authorize(projectId)
                .flatMap(identity -> requireDraft(projectId, draftId)
                        .flatMap(draft -> {
                            if (draft.status() != DraftStatus.DRAFT) {
                                return Mono.error(new PushQualityFailure(
                                        FailureKind.CONFLICT,
                                        "PROFILE_DRAFT_NOT_EDITABLE"
                                ));
                            }
                            return promptSnapshots.resolve(projectId, draft)
                                    .flatMap(snapshots -> versions.capture()
                                            .flatMap(runtime -> {
                                                if (runtime.modelFingerprint()
                                                        == null) {
                                                    return Mono.error(
                                                            new PushQualityFailure(
                                                                    FailureKind
                                                                            .SERVICE_UNAVAILABLE,
                                                                    "CALIBRATION_RUNTIME_UNAVAILABLE"
                                                            )
                                                    );
                                                }
                                                return createJob(
                                                        projectId,
                                                        draft,
                                                        taskType,
                                                        kind,
                                                        keyHash,
                                                        actor(identity),
                                                        runtime.modelFingerprint(),
                                                        snapshots
                                                );
                                            }));
                        }));
    }

    private Mono<CalibrationJobView> createJob(
            UUID projectId,
            ProfileDraft draft,
            SemanticTaskType taskType,
            CheckKind kind,
            String keyHash,
            String actor,
            String modelFingerprint,
            List<ProfilePromptSnapshot> snapshots
    ) {
        ProfilePromptSnapshot snapshot = snapshots.stream()
                .filter(value -> value.checkType().taskType().equals(
                        taskType.name()
                ))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Profile prompt bundle is incomplete"
                ));
        PromptBinding binding = fingerprints.binding(snapshot);
        PushSemanticCalibrationCorpus corpus = corpora.generate();
        var manifest = corpus.manifest();
        String taskFingerprint = fingerprints.taskFingerprint(
                binding,
                modelFingerprint,
                manifest.locale()
        );
        String calibrationFingerprint =
                fingerprints.calibrationFingerprint(
                        taskFingerprint,
                        kind,
                        manifest.corpusVersion(),
                        manifest.manifestDigest(),
                        manifest.oracleVersion()
                );
        int total = total(kind, taskType, corpus);
        String requestFingerprint = PushSemanticCanonicalTreeDigest.digest(
                "push-profile-calibration-request-v1",
                Map.of(
                        "projectId", projectId,
                        "draftId", draft.id(),
                        "draftRevision", draft.revision(),
                        "kind", kind.name(),
                        "taskType", taskType.name(),
                        "taskFingerprint", taskFingerprint,
                        "calibrationFingerprint", calibrationFingerprint
                )
        );
        StartCalibrationCommand command = new StartCalibrationCommand(
                UUID.randomUUID(),
                projectId,
                draft.id(),
                draft.revision(),
                draft.profileFamilyId(),
                kind,
                binding,
                modelFingerprint,
                taskFingerprint,
                calibrationFingerprint,
                manifest.corpusVersion(),
                manifest.manifestDigest(),
                manifest.oracleVersion(),
                manifest.locale(),
                total,
                keyHash,
                requestFingerprint,
                actor,
                clock.instant()
        );
        return calibrations.start(command)
                .switchIfEmpty(kind == CheckKind.ACCEPTANCE
                        ? Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "CALIBRATION_CORPUS_POOL_EXHAUSTED"
                ))
                        : Mono.error(new PushQualityFailure(
                        FailureKind.PRECONDITION_FAILED,
                        "DRAFT_VERSION_CONFLICT"
                )));
    }

    private static int total(
            CheckKind kind,
            SemanticTaskType taskType,
            PushSemanticCalibrationCorpus corpus
    ) {
        if (kind == CheckKind.DEVELOPMENT) {
            return DEVELOPMENT_CASES * DEVELOPMENT_REPEATS;
        }
        long cases = taskType == SemanticTaskType.REMEDIATION_PLAN
                ? corpus.heldOut().stream()
                .filter(value -> value.expected().releaseAffecting())
                .count()
                : corpus.heldOut().size();
        return Math.toIntExact(cases * ACCEPTANCE_REPEATS);
    }

    private Mono<RequestIdentity> authorize(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(
                                PUSH_QUALITY_PROMPT_CALIBRATE
                        )
                        .thenReturn(identity));
    }

    private Mono<ProfileDraft> requireDraft(
            UUID projectId,
            UUID draftId
    ) {
        return drafts.findDraft(projectId, draftId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )));
    }

    private static String idempotencyHash(String key) {
        if (key == null || key.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_REQUIRED,
                    "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        String normalized = key.trim();
        if (normalized.length() < 8 || normalized.length() > 200) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "IDEMPOTENCY_KEY_INVALID"
            );
        }
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            normalized.getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not hash calibration idempotency key",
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
}
