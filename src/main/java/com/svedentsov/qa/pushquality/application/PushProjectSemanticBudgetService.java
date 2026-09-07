package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.*;

/**
 * Budget reads are project metadata. Raising/lowering ceilings is a global-admin operation.
 */
@Service
public final class PushProjectSemanticBudgetService {
    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushProjectSemanticBudgetPort budgets;

    public PushProjectSemanticBudgetService(PushProjectScopeAuthorizer projects, PushPermissionPort permissions, PushProjectSemanticBudgetPort budgets) {
        this.projects = Objects.requireNonNull(projects);
        this.permissions = Objects.requireNonNull(permissions);
        this.budgets = Objects.requireNonNull(budgets);
    }

    public Mono<PushProjectSemanticBudgetPort.Snapshot> read(UUID project) {
        return Mono.defer(() -> authorize(project, false).then(Mono.defer(() -> budgets.read(project))))
            .switchIfEmpty(Mono.error(new PushQualityFailure(SERVICE_UNAVAILABLE, "PROJECT_BUDGET_UNAVAILABLE"))).onErrorMap(PushProjectSemanticBudgetService::safe);
    }

    public Mono<PushProjectSemanticBudgetPort.Snapshot> update(UUID project, long expectedRevision, PushProjectSemanticBudgetPort.Limits limits) {
        return Mono.defer(() -> {
            if (expectedRevision < 0 || limits == null)
                throw new PushQualityFailure(BAD_REQUEST, "PROJECT_BUDGET_UPDATE_INVALID");
            return authorize(project, true).flatMap(identity -> budgets.appendPolicy(project, expectedRevision, limits, actor(identity)));
        }).switchIfEmpty(Mono.error(new PushQualityFailure(SERVICE_UNAVAILABLE, "PROJECT_BUDGET_UNAVAILABLE"))).onErrorMap(PushProjectSemanticBudgetService::safe);
    }

    private Mono<PushActor> authorize(UUID project, boolean edit) {
        return Mono.defer(() -> projects.requireProjectAccess(Objects.requireNonNull(project)))
            .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "PROJECT_BUDGET_PROJECT_NOT_FOUND")))
            .flatMap(identity -> permissions.require(PROFILE_READ)
                .then(edit ? Mono.defer(() -> permissions.require(PROFILE_EDIT)) : Mono.empty())
                .then(edit ? Mono.defer(() -> permissions.requireAdminControlPlane(PROMPT_EDIT)) : Mono.empty()).thenReturn(identity));
    }

    private static String actor(PushActor identity) {
        String value = identity.userId() == null ? identity.username().orElse(null) : identity.userId();
        if (value == null || value.isBlank() || value.length() > 255)
            throw new PushQualityFailure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
        return value;
    }

    private static Throwable safe(Throwable error) {
        if (error instanceof PushQualityFailure || error instanceof AccessDeniedException) return error;
        if (error instanceof NotFoundException)
            return new PushQualityFailure(NOT_FOUND, "PROJECT_BUDGET_PROJECT_NOT_FOUND");
        return new PushQualityFailure(SERVICE_UNAVAILABLE, "PROJECT_BUDGET_UNAVAILABLE");
    }
}
