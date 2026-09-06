package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.ItemStatus;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.Snapshot;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.Status;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.*;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.*;

/**
 * Authorized diagnostic orchestration, not an HTTP adapter or a provider runner.
 * Only immutable server-read material is persisted. Budget enforcement remains
 * mandatory at the shared worker's reservation-before-dispatch boundary.
 */
@Service
public final class PushEvaluatorTestRunService {
    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorSavedVersionMaterialFactory materials;
    private final PushEvaluatorTestDependencyResolver dependencies;
    private final PushEvaluatorMappingSourceReader sources;
    private final PushEvaluatorProjectReferenceResolver references;
    private final PushEvaluatorTestRunPort runs;
    private final PushEvaluatorTestLaunchPolicy launchPolicy;
    private final Clock clock;

    public PushEvaluatorTestRunService(PushProjectScopeAuthorizer projects, PushPermissionPort permissions,
                                       PushGlobalEvaluatorPort evaluators, PushEvaluatorSavedVersionMaterialFactory materials,
                                       PushEvaluatorTestDependencyResolver dependencies, PushEvaluatorMappingSourceReader sources,
                                       PushEvaluatorProjectReferenceResolver references, PushEvaluatorTestRunPort runs, PushEvaluatorTestLaunchPolicy launchPolicy, Clock clock) {
        this.projects = Objects.requireNonNull(projects);
        this.permissions = Objects.requireNonNull(permissions);
        this.evaluators = Objects.requireNonNull(evaluators);
        this.materials = Objects.requireNonNull(materials);
        this.dependencies = Objects.requireNonNull(dependencies);
        this.sources = Objects.requireNonNull(sources);
        this.references = Objects.requireNonNull(references);
        this.runs = Objects.requireNonNull(runs);
        this.launchPolicy = Objects.requireNonNull(launchPolicy);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Exact selected inputs and reference coordinates only; no client-owned execution state.
     */
    public record Selection(UUID datasetId, UUID revisionId, List<UUID> itemIds,
                            Map<ReferenceType, UUID> referenceVersions,
                            Map<ReferenceType, List<UUID>> referenceEntries) {
        public Selection {
            if (datasetId == null || revisionId == null || itemIds == null || itemIds.isEmpty()
                || itemIds.size() > PushEvaluatorMappingSourceReader.MAX_TEST_ITEMS || itemIds.stream().anyMatch(Objects::isNull)
                || itemIds.stream().distinct().count() != itemIds.size())
                throw failure(BAD_REQUEST, "TEST_SELECTION_INVALID");
            itemIds = List.copyOf(itemIds);
            referenceVersions = Map.copyOf(Objects.requireNonNull(referenceVersions));
            var entries = new LinkedHashMap<ReferenceType, List<UUID>>();
            Objects.requireNonNull(referenceEntries).forEach((type, ids) -> entries.put(Objects.requireNonNull(type), List.copyOf(ids)));
            referenceEntries = Map.copyOf(entries);
        }
    }

    public Mono<Snapshot> launch(UUID projectId, String evaluatorCode, UUID versionId, String idempotencyKey, Selection selection) {
        return Mono.defer(() -> {
                String code = target(projectId, evaluatorCode, versionId);
                String key = keyHash(idempotencyKey);
                Objects.requireNonNull(selection, "selection");
                return authorize(projectId, true, true).flatMap(identity -> launchPolicy.requireLaunchEnabled()
                    .then(Mono.defer(() -> prepare(projectId, code, versionId, selection)))
                    .flatMap(prepared -> authorizeSameActor(projectId, identity).flatMap(actor -> runs.create(new PushEvaluatorTestRunPort.Create(
                        UUID.randomUUID(), projectId, selection.datasetId(), selection.revisionId(), prepared.material(), prepared.dependencies(),
                        selection.itemIds(), key, actor, clock.instant())))));
            }).switchIfEmpty(Mono.error(failure(SERVICE_UNAVAILABLE, "TEST_JOB_PERSISTENCE_UNAVAILABLE")))
            .onErrorMap(PushEvaluatorTestRunService::safeFailure);
    }

    public Mono<Snapshot> read(UUID projectId, String evaluatorCode, UUID versionId, UUID runId) {
        return Mono.defer(() -> {
            String code = target(projectId, evaluatorCode, versionId);
            return authorize(projectId, false, false).then(requireRun(projectId, code, versionId, runId));
        }).onErrorMap(PushEvaluatorTestRunService::safeFailure);
    }

    /**
     * Cancellation does not need the original sources, global edit right or a healthy model.
     */
    public Mono<Snapshot> cancel(UUID projectId, String evaluatorCode, UUID versionId, UUID runId) {
        return Mono.defer(() -> {
            String code = target(projectId, evaluatorCode, versionId);
            return authorize(projectId, true, false).flatMap(identity -> requireRun(projectId, code, versionId, runId)
                .flatMap(snapshot -> authorizeSameActor(projectId, identity, false)
                    .then(Mono.defer(() -> runs.cancel(projectId, snapshot.job().id(), clock.instant())))));
        }).onErrorMap(PushEvaluatorTestRunService::safeFailure);
    }

    public Mono<Snapshot> retryFailed(UUID projectId, String evaluatorCode, UUID versionId, UUID parentRunId, String idempotencyKey) {
        return Mono.defer(() -> {
            String code = target(projectId, evaluatorCode, versionId);
            String key = keyHash(idempotencyKey);
            return authorize(projectId, true, true).flatMap(identity -> launchPolicy.requireLaunchEnabled()
                .then(Mono.defer(() -> requireRun(projectId, code, versionId, parentRunId)))
                .flatMap(parent -> {
                    if (parent.job().status() == Status.PREPARING || parent.job().status() == Status.RUNNING
                        || parent.job().status() == Status.CANCEL_REQUESTED)
                        throw failure(CONFLICT, "TEST_PARENT_NOT_TERMINAL");
                    List<UUID> failed = parent.items().stream().filter(item -> item.status() == ItemStatus.FAILED)
                        .map(PushEvaluatorTestRunPort.SelectedItem::itemId).toList();
                    if (failed.isEmpty()) throw failure(CONFLICT, "TEST_NO_FAILED_ITEMS");
                    // The repository copies the parent job's persisted material,
                    // dependency snapshot, and frozen selected rows atomically.
                    // A retry must not re-resolve mutable evaluator settings,
                    // references, or source inputs into a different request
                    // identity. Runtime verification remains at the worker's
                    // frozen-snapshot boundary.
                    return authorizeSameActor(projectId, identity)
                        .flatMap(actor -> runs.retryFailed(projectId, parentRunId, key, actor, clock.instant()));
                }));
        }).onErrorMap(PushEvaluatorTestRunService::safeFailure);
    }

    private Mono<Preparation> prepare(UUID projectId, String code, UUID versionId, Selection selection) {
        return evaluators.findVersion(code, versionId)
            .filter(version -> versionId.equals(version.versionId()) && code.equals(version.definition().evaluatorCode()))
            .switchIfEmpty(Mono.error(failure(NOT_FOUND, "PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND")))
            .flatMap(version -> {
                if (version.definition().lifecycleState() == LifecycleState.ARCHIVED) {
                    return Mono.error(failure(CONFLICT, "TEST_EVALUATOR_ARCHIVED"));
                }
                if (version.lintIssues().stream().anyMatch(issue -> issue.severity() == IssueSeverity.ERROR)) {
                    return Mono.error(failure(UNPROCESSABLE_ENTITY, "TEST_SAVED_VERSION_INVALID"));
                }
                return materials.freeze(projectId, version, selection.referenceVersions(), selection.referenceEntries())
                    .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY, "TEST_SAVED_MATERIAL_UNAVAILABLE")))
                    .onErrorMap(error -> failure(UNPROCESSABLE_ENTITY, "TEST_SAVED_MATERIAL_UNAVAILABLE"))
                    .flatMap(material -> sources.readForTest(projectId, selection.datasetId(), selection.revisionId(), selection.itemIds())
                        .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY, "TEST_SELECTED_INPUT_UNAVAILABLE")))
                        .flatMap(prepared -> validateInputs(material, prepared, selection))
                        .then(Mono.defer(() -> dependencies.capture(material, version)))
                        .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY, "TEST_DEPENDENCIES_UNAVAILABLE")))
                        .map(snapshot -> new Preparation(material, snapshot)));
            });
    }

    private Mono<Void> validateInputs(PushEvaluatorExecutionMaterial material,
                                      PushEvaluatorMappingSourceReader.PreparedSelection prepared, Selection requested) {
        var revision = prepared.revision();
        if (!revision.projectId().equals(material.projectId()) || !revision.datasetId().equals(requested.datasetId())
            || !revision.revisionId().equals(requested.revisionId())
            || !prepared.items().stream().map(PushEvaluatorMappingSourceReader.PreparedItem::itemId).toList().equals(requested.itemIds())
            || prepared.items().stream().anyMatch(item -> item.state() != PushEvaluatorMappingSourceReader.State.READY)) {
            return Mono.error(failure(UNPROCESSABLE_ENTITY, "TEST_SELECTED_INPUT_UNAVAILABLE"));
        }
        return Flux.fromIterable(prepared.items()).concatMap(item -> references.resolveMaterial(material.projectId(), material, item.content())
            .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY, "TEST_EXACT_REFERENCE_UNAVAILABLE")))
            .flatMap(resolved -> {
                var state = PushEvaluatorInputResolver.resolve(material.bindings().getFirst().executionConfiguration(),
                    item.content(), resolved, item.provenance()).invocationState();
                return state == PushEvaluatorInputResolver.InvocationState.CALLABLE || state == PushEvaluatorInputResolver.InvocationState.NOT_APPLICABLE
                    ? Mono.empty() : Mono.error(failure(UNPROCESSABLE_ENTITY, "TEST_MAPPING_" + state.name()));
            })).then();
    }

    private Mono<Snapshot> requireRun(UUID project, String code, UUID versionId, UUID runId) {
        if (runId == null) return Mono.error(failure(BAD_REQUEST, "TEST_TARGET_INVALID"));
        return Mono.defer(() -> runs.find(project, runId))
            .filter(snapshot -> project.equals(snapshot.job().projectId()) && runId.equals(snapshot.job().id())
                && snapshot.job().material().bindings().size() == 1
                && versionId.equals(snapshot.job().material().bindings().getFirst().evaluatorVersionId())
                && code.equals(snapshot.job().material().bindings().getFirst().evaluatorCode()))
            .switchIfEmpty(Mono.error(failure(NOT_FOUND, "TEST_RUN_NOT_FOUND")));
    }

    private Mono<PushActor> authorize(UUID projectId, boolean edit, boolean global) {
        return Mono.defer(() -> projects.requireProjectAccess(projectId))
            .onErrorMap(NotFoundException.class, ignored -> failure(NOT_FOUND, "TEST_PROJECT_NOT_FOUND"))
            .switchIfEmpty(Mono.error(failure(NOT_FOUND, "TEST_PROJECT_NOT_FOUND")))
            .flatMap(identity -> permissions.require(PROFILE_READ)
                .then(edit ? Mono.defer(() -> permissions.require(PROFILE_EDIT)) : Mono.empty())
                .then(global ? Mono.defer(() -> permissions.requireAdminControlPlane(PROMPT_EDIT)) : Mono.empty())
                .thenReturn(identity));
    }

    private Mono<String> authorizeSameActor(UUID project, PushActor original) {
        return authorizeSameActor(project, original, true);
    }

    private Mono<String> authorizeSameActor(UUID project, PushActor original, boolean global) {
        return authorize(project, true, global).map(current -> {
            String actor = actor(current);
            if (!actor.equals(actor(original))) throw failure(UNAUTHORIZED, "TEST_ACTOR_CHANGED");
            return actor;
        });
    }

    private static String actor(PushActor identity) {
        String value = identity.userId() == null ? identity.username().orElse(null) : identity.userId();
        if (value == null || value.isBlank()) throw failure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
        return PushEvaluatorTestRunPort.actor(value);
    }

    private static String target(UUID project, String code, UUID version) {
        try {
            Objects.requireNonNull(project);
            Objects.requireNonNull(version);
            return PushGlobalEvaluatorContracts.evaluatorCode(code);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw failure(BAD_REQUEST, "TEST_TARGET_INVALID");
        }
    }

    private static String keyHash(String key) {
        if (key == null || key.isBlank() || key.length() > 255 || key.chars().anyMatch(Character::isISOControl)) {
            throw failure(BAD_REQUEST, "TEST_IDEMPOTENCY_KEY_REQUIRED");
        }
        return PushSemanticPromptEnvelopeFactory.rawSha256(key);
    }

    private static Throwable safeFailure(Throwable error) {
        if (error instanceof PushQualityFailure || error instanceof AccessDeniedException
            || error instanceof org.springframework.security.access.AccessDeniedException) return error;
        String code = error.getMessage();
        if (error instanceof IllegalStateException && code != null && List.of("TEST_IDEMPOTENCY_CONFLICT", "TEST_PARENT_NOT_TERMINAL",
            "TEST_NO_FAILED_ITEMS", "TEST_ITEM_STATE_CONFLICT", "TEST_SELECTED_INPUT_UNAVAILABLE").contains(code)) {
            return failure(CONFLICT, code);
        }
        return failure(SERVICE_UNAVAILABLE, "TEST_PREPARATION_UNAVAILABLE");
    }

    private record Preparation(PushEvaluatorExecutionMaterial material, PushEvaluatorTestDependencies dependencies) {
    }

    private static PushQualityFailure failure(PushQualityFailure.FailureKind kind, String code) {
        return new PushQualityFailure(kind, code);
    }
}
