package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.*;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.NO_HASH;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.SELECTED_RUN_PROVIDER;

/** Coordinates real user decisions for J3 and re-verifies every selected platform run. */
@Component
public final class J3JourneyPauseCoordinator {

    private final PostgresJ3JourneyPauseRepository repository;
    private final J3OfficialRunSource runSource;
    private final SecurityContextAccessor identities;
    private final ObjectMapper mapper;

    public J3JourneyPauseCoordinator(
            PostgresJ3JourneyPauseRepository repository,
            J3OfficialRunSource runSource,
            SecurityContextAccessor identities,
            ObjectMapper mapper
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.runSource = Objects.requireNonNull(runSource, "runSource");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.mapper = Objects.requireNonNull(mapper, "mapper").copy().findAndRegisterModules()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    public Mono<StoredPause> register(RegisterCommand command) {
        RegisterCommand value = requireStage(Objects.requireNonNull(command, "command"));
        UUID pauseId = stableId("pause", value.runId(), value.stepId(), value.phase());
        UUID titleArtifactId = stableId("title", pauseId);
        UUID descriptionArtifactId = stableId("description", pauseId);
        Optional<DraftMaterial> material = value.phase() == Phase.DEFECT_DRAFT
                ? Optional.of(draft(value, titleArtifactId, descriptionArtifactId))
                : Optional.empty();
        String snapshotJson = json(value.snapshot());
        String targetJson = json(Map.of(
                "schemaVersion", "j3-human-pause-target-v1",
                "workspaceId", value.workspaceId(),
                "runId", value.runId(),
                "stepId", value.stepId(),
                "requestId", value.requestId(),
                "approvalId", value.approvalId(),
                "phase", value.phase().name(),
                "scopeHash", value.snapshot().scope().scopeHash(),
                "snapshotHash", value.snapshot().snapshotHash(),
                "draftHash", material.map(item -> item.draft().draftHash()).orElse("")));
        CreatePause create = new CreatePause(
                pauseId, titleArtifactId, descriptionArtifactId, value,
                targetJson, J3JourneyEvidenceHashing.sha256(targetJson), snapshotJson,
                material.map(DraftMaterial::draft), material.map(item -> json(item.draft())),
                material.map(DraftMaterial::title), material.map(DraftMaterial::description));
        return repository.register(create).map(stored -> exactRegistration(value, stored));
    }

    public Mono<PauseView> find(UUID pauseId) {
        return repository.find(pauseId).map(StoredPause::view);
    }

    public Mono<PauseView> findByAssistantRun(
            UUID assistantRunId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        return repository.findByAssistantRun(
                assistantRunId, workspaceId, tenantId, projectId, sessionId)
                .map(StoredPause::view);
    }

    public Mono<Boolean> belongsToScope(
            UUID pauseId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        return repository.belongsToScope(pauseId, workspaceId, tenantId, projectId, sessionId);
    }

    public Flux<CandidateRun> candidates(UUID pauseId) {
        return repository.find(pauseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("J3_PAUSE_NOT_FOUND")))
                .flatMapMany(stored -> runSource.list(assistantScope(stored))
                        .filter(option -> option.completedAt() != null)
                        .concatMap(option -> runSource.readCompleted(
                                        assistantScope(stored), J3RunContextContracts.runId(option.runRef()))
                                .filter(run -> selectable(stored, run))
                                .map(this::candidate)
                                .onErrorResume(ignored -> Mono.empty()))
                        .sort(Comparator.comparing(CandidateRun::completedAt).reversed()
                                .thenComparing(CandidateRun::runRef)));
    }

    public Mono<PauseView> decide(DecisionCommand command) {
        DecisionCommand value = Objects.requireNonNull(command, "command");
        return repository.find(value.pauseId())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("J3_PAUSE_NOT_FOUND")))
                .flatMap(stored -> {
                    if (!stored.view().approvalId().equals(value.approvalId())) {
                        return Mono.error(new SecurityException("J3_APPROVAL_IS_NOT_CURRENT"));
                    }
                    return trustedActor().flatMap(actor -> decision(stored, value, actor));
                })
                .map(StoredPause::view);
    }

    public Mono<VerifiedDecision> verifiedDecision(RegisterCommand command) {
        RegisterCommand expected = Objects.requireNonNull(command, "command");
        UUID pauseId = stableId("pause", expected.runId(), expected.stepId(), expected.phase());
        return repository.find(pauseId)
                .switchIfEmpty(Mono.error(new SecurityException("J3_REGISTERED_PAUSE_MISSING")))
                .map(stored -> exactRegistration(expected, stored))
                .flatMap(stored -> stored.decision()
                        .map(decision -> verifyStoredDecision(stored, decision))
                        .orElseGet(Mono::empty));
    }

    public Mono<WaitResult> waitForDecision(WaitCommand command) {
        return repository.waitForDecision(command);
    }

    public Mono<SelectedRunHandle> createSelectedHandle(
            RunStartRequest request,
            Phase phase
    ) {
        RunStartRequest value = Objects.requireNonNull(request, "request");
        return repository.findByRequest(value.requestId(), phase)
                .switchIfEmpty(Mono.error(new SecurityException("J3_SELECTED_RUN_PAUSE_MISSING")))
                .flatMap(stored -> stored.decision()
                        .filter(decision -> decision.decision() == UserDecision.APPROVED)
                        .map(decision -> selectedForRequest(stored, decision, value))
                        .orElseGet(() -> Mono.error(new SecurityException(
                                "J3_SELECTED_RUN_DECISION_MISSING"))))
                .flatMap(selected -> repository.createSelectedHandle(
                        stableId("selected-handle", value.requestId()), value.requestId(),
                        phase, value.binding(), json(value.binding())));
    }

    public Mono<AuthoritativeRun> officialSelected(UUID handleId) {
        return repository.findSelectedHandle(handleId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("J3_SELECTED_RUN_HANDLE_NOT_FOUND")))
                .flatMap(handle -> repository.findByRequest(handle.requestId(), handle.phase())
                        .switchIfEmpty(Mono.error(new SecurityException("J3_SELECTED_RUN_PAUSE_MISSING")))
                        .flatMap(stored -> currentSelected(stored, handle)
                                .map(run -> selectedOfficial(handle, stored, run))));
    }

    public Mono<PostgresJ3JourneyPauseRepository.ProtectedText> readProtected(UUID artifactId) {
        return repository.readProtected(artifactId);
    }

    private Mono<StoredPause> decision(
            StoredPause stored,
            DecisionCommand command,
            String actor
    ) {
        if (stored.decision().isPresent()) {
            StoredDecision existing = stored.decision().orElseThrow();
            if (existing.decision() != command.decision()) {
                return Mono.error(new IllegalStateException("J3_PAUSE_ALREADY_DECIDED"));
            }
        }
        if (command.decision() == UserDecision.REJECTED) {
            if (!command.selectedRunRef().isBlank()) {
                return Mono.error(new IllegalArgumentException("J3_REJECT_DECISION_HAS_RUN"));
            }
            return storeDecision(stored, command, actor, stored.view().targetHash(), Optional.empty());
        }
        if (stored.view().phase() == Phase.DEFECT_DRAFT) {
            if (!command.selectedRunRef().isBlank() || stored.draft().isEmpty()) {
                return Mono.error(new IllegalArgumentException("J3_DEFECT_DRAFT_DECISION_INVALID"));
            }
            return storeDecision(stored, command, actor,
                    stored.draft().orElseThrow().draftHash(), Optional.empty());
        }
        if (command.selectedRunRef().isBlank()) {
            return Mono.error(new IllegalArgumentException("J3_COMPLETED_RUN_SELECTION_REQUIRED"));
        }
        UUID sourceRunId = J3RunContextContracts.runId(command.selectedRunRef());
        return runSource.readCompleted(assistantScope(stored), sourceRunId)
                .filter(run -> selectable(stored, run))
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J3_SELECTED_RUN_DOES_NOT_MATCH_PAUSE")))
                .flatMap(run -> storeDecision(stored, command, actor,
                        evidenceHash(stored, run), Optional.of(run)));
    }

    private Mono<StoredPause> storeDecision(
            StoredPause stored,
            DecisionCommand command,
            String actor,
            String evidenceHash,
            Optional<J3RunContextContracts.CompletedRun> selected
    ) {
        StoreDecision value = new StoreDecision(
                stableId("decision", command.pauseId(), command.idempotencyKey()),
                command, actor, J3JourneyEvidenceHashing.sha256(command.reason()),
                evidenceHash, selected, selected.map(this::json));
        return repository.decide(value);
    }

    private Mono<VerifiedDecision> verifyStoredDecision(
            StoredPause stored,
            StoredDecision decision
    ) {
        EvidenceKind kind = switch (stored.view().phase()) {
            case REPRODUCTION -> EvidenceKind.REPRODUCTION_PLAN;
            case DEFECT_DRAFT -> EvidenceKind.APPROVAL;
            case RETEST -> EvidenceKind.RETEST;
        };
        if (decision.decision() == UserDecision.REJECTED) {
            return Mono.just(verified(stored, decision, kind, Optional.empty()));
        }
        if (stored.view().phase() == Phase.DEFECT_DRAFT) {
            if (stored.draft().isEmpty()
                    || !decision.evidenceHash().equals(stored.draft().orElseThrow().draftHash())) {
                return Mono.error(new SecurityException("J3_DEFECT_DECISION_EVIDENCE_INVALID"));
            }
            return Mono.just(verified(stored, decision, kind, Optional.empty()));
        }
        UUID sourceRunId = decision.selectedSourceRunId()
                .orElseThrow(() -> new SecurityException("J3_SELECTED_RUN_ID_MISSING"));
        return runSource.readCompleted(assistantScope(stored), sourceRunId)
                .filter(run -> decision.selectedSourceDigest().orElse("").equals(run.sourceDigest()))
                .filter(run -> selectable(stored, run))
                .filter(run -> decision.evidenceHash().equals(evidenceHash(stored, run)))
                .switchIfEmpty(Mono.error(new SecurityException("J3_SELECTED_RUN_CHANGED")))
                .map(run -> verified(stored, decision, kind, Optional.of(run)));
    }

    private VerifiedDecision verified(
            StoredPause stored,
            StoredDecision decision,
            EvidenceKind kind,
            Optional<J3RunContextContracts.CompletedRun> selected
    ) {
        EvidenceRef evidence = new EvidenceRef(
                decision.decisionId(), stored.snapshot().scope().scopeHash(), kind,
                decision.evidenceHash(), EvidenceIntegrity.VERIFIED,
                "postgres:j3-human-decision", stored.view().pauseId().toString(),
                decision.decidedAt());
        return new VerifiedDecision(
                stored.view().pauseId(), stored.view().approvalId(), stored.view().phase(),
                decision.decision(), decision.decidedBy(), evidence,
                stored.draft(), selected, decision.decidedAt());
    }

    private Mono<J3RunContextContracts.CompletedRun> selectedForRequest(
            StoredPause stored,
            StoredDecision decision,
            RunStartRequest request
    ) {
        UUID sourceRunId = decision.selectedSourceRunId()
                .orElseThrow(() -> new SecurityException("J3_SELECTED_RUN_ID_MISSING"));
        return runSource.readCompleted(assistantScope(stored), sourceRunId)
                .filter(run -> decision.selectedSourceDigest().orElse("").equals(run.sourceDigest()))
                .filter(run -> selectable(stored, run))
                .filter(run -> requestMatches(stored, request, run))
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J3_SELECTED_RUN_REQUEST_BINDING_INVALID")));
    }

    private Mono<J3RunContextContracts.CompletedRun> currentSelected(
            StoredPause stored,
            SelectedRunHandle handle
    ) {
        return runSource.readCompleted(assistantScope(stored), handle.sourceRunId())
                .filter(run -> run.sourceDigest().equals(handle.sourceDigest()))
                .filter(run -> selectable(stored, run))
                .switchIfEmpty(Mono.error(new SecurityException("J3_SELECTED_RUN_CHANGED")));
    }

    private AuthoritativeRun selectedOfficial(
            SelectedRunHandle handle,
            StoredPause stored,
            J3RunContextContracts.CompletedRun selected
    ) {
        AuthoritativeRun source = selected.authoritativeRun();
        if (!requestBindingMatchesSelected(handle.binding(), source.binding())) {
            throw new SecurityException("J3_SELECTED_RUN_BINDING_CHANGED");
        }
        var locator = new RunLocator(
                SELECTED_RUN_PROVIDER,
                handle.binding().scopeHash(),
                "completed-test-runs",
                handle.handleId().toString(),
                1);
        return new AuthoritativeRun(
                locator, handle.binding(), source.executedTestIds(), source.observations(),
                source.outcome(), source.exitCode(), source.resultDigest(), source.evidence(),
                source.startedAt(), source.finishedAt(), source.fetchedAt());
    }

    private boolean requestMatches(
            StoredPause stored,
            RunStartRequest request,
            J3RunContextContracts.CompletedRun selected
    ) {
        RunPurpose expectedPurpose = stored.view().phase() == Phase.REPRODUCTION
                ? RunPurpose.REPRODUCTION : RunPurpose.RETEST;
        if (request.binding().purpose() != expectedPurpose
                || !request.requestId().equals(stored.view().requestId())
                || request.requestedAt().isAfter(stored.decision().orElseThrow().decidedAt())
                || !requestBindingMatchesSelected(request.binding(),
                selected.authoritativeRun().binding())
                || !DefectJourneyHashing.selectedTestSetHash(request.orderedTestIds())
                .equals(request.binding().selectedTestSetHash())) {
            return false;
        }
        ReproductionRecipe recipe = stored.snapshot().analysis().recipe().orElseThrow();
        return request.executionSpec().runnerProfile().equals(recipe.runnerProfile())
                && request.executionSpec().environmentHash().equals(recipe.environmentHash())
                && request.executionSpec().inputBundleHash().equals(recipe.inputBundleHash());
    }

    private boolean requestBindingMatchesSelected(RunBinding request, RunBinding source) {
        return request.scopeHash().equals(source.scopeHash())
                && request.commitHash().equals(source.commitHash())
                && request.selectedTestSetHash().equals(source.selectedTestSetHash())
                && request.configurationHash().equals(source.configurationHash());
    }

    private boolean selectable(
            StoredPause stored,
            J3RunContextContracts.CompletedRun selected
    ) {
        AuthoritativeRun run = selected.authoritativeRun();
        JourneySnapshot snapshot = stored.snapshot();
        ReproductionRecipe recipe = snapshot.analysis().recipe().orElseThrow();
        boolean exactTests = DefectJourneyHashing.selectedTestSetHash(run.executedTestIds())
                .equals(DefectJourneyHashing.selectedTestSetHash(recipe.targetTestIds()));
        boolean laterRun = !run.finishedAt().isBefore(stored.view().requestedAt());
        if (!exactTests || !laterRun || run.resultDigest().equals(
                snapshot.originalRun().resultDigest())) {
            return false;
        }
        if (stored.view().phase() == Phase.REPRODUCTION) {
            if (run.outcome() != RunOutcome.FAILED
                    || !run.binding().commitHash().equals(
                    snapshot.originalRun().binding().commitHash())) {
                return false;
            }
            Set<String> expectedFingerprints = snapshot.analysis().clusters().stream()
                    .map(FailureCluster::fingerprintHash).collect(java.util.stream.Collectors.toSet());
            return run.observations().stream()
                    .filter(item -> item.outcome() == TestOutcome.FAILED)
                    .map(DefectJourneyHashing::failureFingerprint)
                    .anyMatch(expectedFingerprints::contains);
        }
        return stored.view().phase() == Phase.RETEST
                && run.outcome() == RunOutcome.PASSED
                && !run.binding().commitHash().equals(
                snapshot.originalRun().binding().commitHash());
    }

    private String evidenceHash(
            StoredPause stored,
            J3RunContextContracts.CompletedRun run
    ) {
        return stored.view().phase() == Phase.REPRODUCTION
                ? J3JourneyEvidenceHashing.reproductionTarget(
                mapper, stored.snapshot(), run.authoritativeRun().binding().configurationHash())
                : J3JourneyEvidenceHashing.retestTarget(
                mapper, stored.snapshot(), run.authoritativeRun().binding().commitHash(),
                run.authoritativeRun().binding().configurationHash());
    }

    private CandidateRun candidate(J3RunContextContracts.CompletedRun completed) {
        var option = completed.option();
        var binding = completed.authoritativeRun().binding();
        return new CandidateRun(
                option.runRef(), option.title(), option.sourceLabel(), option.status().name(),
                binding.commitHash(), binding.configurationHash(), option.totalTests(),
                option.passedTests(), option.failedTests(), option.completedAt());
    }

    private DraftMaterial draft(
            RegisterCommand command,
            UUID titleArtifactId,
            UUID descriptionArtifactId
    ) {
        JourneySnapshot snapshot = command.snapshot();
        var reproduction = snapshot.reproduction().orElseThrow();
        List<String> tests = snapshot.analysis().recipe().orElseThrow().targetTestIds();
        String firstTest = tests.getFirst();
        String title = "Падение подтверждено повторным прогоном: " + firstTest;
        if (title.length() > 500) title = title.substring(0, 500);
        List<String> clusterHashes = new ArrayList<>(reproduction.matchedClusterHashes());
        clusterHashes.sort(String::compareTo);
        String description = String.join("\n", List.of(
                "## Наблюдение",
                "Падение подтверждено отдельным завершённым прогоном.",
                "",
                "## Проверяемая привязка",
                "- Исходный прогон: `" + snapshot.originalRun().locator().externalRunId() + "`",
                "- Коммит: `" + snapshot.originalRun().binding().commitHash() + "`",
                "- Тесты: `" + String.join("`, `", tests) + "`",
                "- Подтверждённые группы падений: `" + String.join("`, `", clusterHashes) + "`",
                "- Квитанция воспроизведения: `" + reproduction.receiptHash() + "`",
                "",
                "## Причина",
                snapshot.analysis().rootCause().map(cause ->
                        cause.cause().name() + " (" + cause.reasonCode() + ", уверенность "
                                + cause.confidenceBasisPoints() + "/10000)").orElse("Не установлена")));
        String titleHash = J3JourneyEvidenceHashing.sha256(title);
        String descriptionHash = J3JourneyEvidenceHashing.sha256(description);
        ProtectedArtifactRef titleRef = new ProtectedArtifactRef(
                titleArtifactId.toString(), titleHash, "text/plain");
        ProtectedArtifactRef descriptionRef = new ProtectedArtifactRef(
                descriptionArtifactId.toString(), descriptionHash, "text/markdown");
        DefectDraft unhashed = new DefectDraft(
                snapshot.scope().scopeHash(), reproduction.receiptHash(),
                snapshot.scope().projectId(), "BUG", Severity.HIGH,
                titleRef, descriptionRef, List.of(), NO_HASH);
        DefectDraft draft = new DefectDraft(
                unhashed.scopeHash(), unhashed.reproductionReceiptHash(),
                unhashed.trackerProject(), unhashed.issueType(), unhashed.severity(),
                unhashed.titleArtifact(), unhashed.descriptionArtifact(),
                unhashed.attachmentArtifacts(), DefectJourneyHashing.defectDraftHash(unhashed));
        return new DraftMaterial(draft, title, description);
    }

    private RegisterCommand requireStage(RegisterCommand command) {
        JourneyStage expected = switch (command.phase()) {
            case REPRODUCTION -> JourneyStage.ANALYZED;
            case DEFECT_DRAFT -> JourneyStage.REPRODUCED;
            case RETEST -> JourneyStage.DEFECT_CREATED;
        };
        if (command.snapshot().stage() != expected
                || !DefectJourneyHashing.snapshotHash(command.snapshot())
                .equals(command.snapshot().snapshotHash())) {
            throw new IllegalArgumentException("J3_PAUSE_STAGE_OR_HASH_INVALID");
        }
        return command;
    }

    private StoredPause exactRegistration(RegisterCommand expected, StoredPause stored) {
        PauseView view = stored.view();
        if (!view.workspaceId().equals(expected.workspaceId())
                || !view.runId().equals(expected.runId())
                || !view.stepId().equals(expected.stepId())
                || !view.requestId().equals(expected.requestId())
                || !view.approvalId().equals(expected.approvalId())
                || view.phase() != expected.phase()
                || !view.snapshotHash().equals(expected.snapshot().snapshotHash())
                || !stored.scope().equals(expected.scope())
                || !stored.snapshot().equals(expected.snapshot())) {
            throw new SecurityException("J3_PAUSE_REGISTRATION_MISMATCH");
        }
        return stored;
    }

    private QaAssistantContracts.AssistantScope assistantScope(StoredPause stored) {
        return new QaAssistantContracts.AssistantScope(
                stored.scope().tenantId(), stored.scope().projectId(),
                stored.scope().sessionId(), stored.view().workspaceId());
    }

    private Mono<String> trustedActor() {
        return identities.getCurrentTrustedIdentity()
                .map(this::actor)
                .filter(value -> !value.isBlank())
                .switchIfEmpty(Mono.error(new SecurityException("J3_TRUSTED_ACTOR_REQUIRED")));
    }

    private String actor(RequestIdentity identity) {
        return identity.userId() != null && !identity.userId().isBlank()
                ? identity.userId().strip()
                : Objects.requireNonNullElse(identity.username(), "").strip();
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("J3_PAUSE_JSON_ENCODING_FAILED", error);
        }
    }

    private static UUID stableId(String namespace, Object... values) {
        StringBuilder canonical = new StringBuilder("j3-pause-id-v1\n").append(namespace);
        for (Object value : values) canonical.append('\0').append(Objects.toString(value, "<null>"));
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    private record DraftMaterial(DefectDraft draft, String title, String description) { }
}
