package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.api.ProjectCapabilities;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * One fail-closed project boundary for HTTP workflows.
 *
 * <p>A project grant is authoritative only after it has been loaded by the
 * local IAM session builder. Missing and inaccessible projects deliberately
 * share the same response so this boundary cannot be used for enumeration.</p>
 */
@Component
public final class ProjectAccessPolicy {

    public static final String PROJECT_NOT_FOUND = "Проект не найден";
    public static final String PROJECT_ACTION_FORBIDDEN =
            "Недостаточно прав для операции с проектом";

    private static final Set<String> GLOBAL_AUTHORITIES =
            Set.of("ADMIN", "ROLE_ADMIN");

    private final SecurityContextAccessor securityContextAccessor;
    private final TestCaseProjectRepository projectRepository;
    private final PermissionDecisionService permissionDecisions;

    @Autowired
    public ProjectAccessPolicy(
            SecurityContextAccessor securityContextAccessor,
            TestCaseProjectRepository projectRepository,
            PermissionDecisionService permissionDecisions
    ) {
        this.securityContextAccessor = Objects.requireNonNull(
                securityContextAccessor, "securityContextAccessor");
        this.projectRepository = Objects.requireNonNull(
                projectRepository, "projectRepository");
        this.permissionDecisions = Objects.requireNonNull(
                permissionDecisions, "permissionDecisions");
    }

    public Mono<RequestIdentity> requireProjectAccess(
            UUID projectId,
            String policyCode
    ) {
        return requireProject(projectId, policyCode, null);
    }

    /**
     * Re-checks both resource scope and command permission. The scope failure
     * remains the same opaque 404 as a missing resource.
     */
    public Mono<RequestIdentity> requireProjectAction(
            UUID projectId,
            String policyCode,
            ProjectAction action
    ) {
        return requireProject(projectId, policyCode, Objects.requireNonNull(action, "action"));
    }

    /** A project create command is never authorized from a browser-supplied scope. */
    public Mono<RequestIdentity> requireCreate() {
        return authenticatedIdentity()
                .filter(this::canCreateProject)
                .switchIfEmpty(actionForbidden());
    }

    /** Viewing the catalog also requires its explicit project permission. */
    public Mono<RequestIdentity> requireView() {
        return authenticatedIdentity()
                .filter(this::canViewProjects)
                .switchIfEmpty(actionForbidden());
    }

    public boolean canViewProjects(RequestIdentity identity) {
        return identity != null
                && identity.trustLevel() == RequestIdentity.TrustLevel.AUTHENTICATED
                && (isGlobal(identity) || has(identity, IamPermissionCatalog.PROJECT_VIEW));
    }

    /**
     * Returns whether the current trusted identity may create a project.
     * Commands still perform the authoritative server-side check.
     */
    public boolean canCreateProject(RequestIdentity identity) {
        return identity != null
                && identity.trustLevel() == RequestIdentity.TrustLevel.AUTHENTICATED
                && (isGlobal(identity) || has(identity, IamPermissionCatalog.PROJECT_CREATE));
    }

    public ProjectCapabilities capabilities(
            RequestIdentity identity,
            UUID projectId,
            String createdBy,
            TestCaseProject.ProjectStatus status
    ) {
        boolean authenticated = identity != null
                && identity.trustLevel() == RequestIdentity.TrustLevel.AUTHENTICATED;
        boolean global = authenticated && isGlobal(identity);
        boolean scoped = authenticated && (global || hasScope(identity, projectId, createdBy));
        boolean view = scoped && (global || has(identity, IamPermissionCatalog.PROJECT_VIEW));
        boolean owner = view && isOwner(identity, createdBy);
        boolean edit = view && (global
                || (owner && has(identity, IamPermissionCatalog.PROJECT_EDIT)));
        boolean archive = view && (global
                || (owner && has(identity, IamPermissionCatalog.PROJECT_ARCHIVE)));
        boolean active = status == TestCaseProject.ProjectStatus.ACTIVE;
        boolean archived = status == TestCaseProject.ProjectStatus.ARCHIVED;
        boolean delete = view && (global
                || has(identity, IamPermissionCatalog.PROJECT_DELETE));
        return new ProjectCapabilities(
                view,
                edit,
                active && archive,
                archived && archive,
                delete
        );
    }

    public Mono<Void> requireGlobalAccess() {
        return authenticatedIdentity()
                .filter(this::isGlobal)
                .switchIfEmpty(projectNotFound())
                .then();
    }

    public Mono<Boolean> canAccessProject(UUID projectId) {
        if (projectId == null) {
            return Mono.just(false);
        }
        return authenticatedIdentity()
                .flatMap(identity -> projectRepository.findById(projectId)
                        .map(project -> canAccess(identity, project))
                        .defaultIfEmpty(false))
                .onErrorReturn(false);
    }

    public Mono<RequestIdentity> currentAuthenticatedIdentity() {
        return authenticatedIdentity();
    }

    public Flux<TestCaseProject> accessibleActiveProjects() {
        return authenticatedIdentity()
                .flatMapMany(identity -> projectRepository
                        .findAllByStatusOrderBySortOrderAscCreatedAtDesc(
                                TestCaseProject.ProjectStatus.ACTIVE)
                        .filter(project -> canAccess(identity, project)));
    }

    public Flux<TestCaseProject> accessibleProjects() {
        return authenticatedIdentity()
                .flatMapMany(identity -> projectRepository
                        .findAllByOrderBySortOrderAscCreatedAtDesc()
                        .filter(project -> canAccess(identity, project)));
    }

    public boolean canAccess(
            RequestIdentity identity,
            TestCaseProject project
    ) {
        if (identity == null || project == null
                || identity.trustLevel() != RequestIdentity.TrustLevel.AUTHENTICATED) {
            return false;
        }
        return hasScope(identity, project.getId(), project.getCreatedBy())
                && (isGlobal(identity) || has(identity, IamPermissionCatalog.PROJECT_VIEW));
    }

    private Mono<RequestIdentity> requireProject(
            UUID projectId,
            String policyCode,
            ProjectAction action
    ) {
        if (projectId == null) {
            return projectNotFound();
        }
        return authenticatedIdentity()
                .flatMap(identity -> projectRepository.findById(projectId)
                        .flatMap(project -> authorize(
                                identity, project, policyCode, projectId, action))
                        .switchIfEmpty(projectNotFound()));
    }

    private Mono<RequestIdentity> authorize(
            RequestIdentity identity,
            TestCaseProject project,
            String policyCode,
            UUID projectId,
            ProjectAction action
    ) {
        if (!hasScope(identity, project.getId(), project.getCreatedBy())) {
            return recordDenied(policyCode, projectId).then(projectNotFound());
        }
        if (!isGlobal(identity) && !has(identity, IamPermissionCatalog.PROJECT_VIEW)) {
            return recordDenied(policyCode, projectId).then(actionForbidden());
        }
        if (action != null && !canPerform(identity, project, action)) {
            return recordDenied(policyCode, projectId).then(actionForbidden());
        }
        return Mono.just(identity);
    }

    private boolean canPerform(
            RequestIdentity identity,
            TestCaseProject project,
            ProjectAction action
    ) {
        if (identity == null || project == null || action == null
                || identity.trustLevel() != RequestIdentity.TrustLevel.AUTHENTICATED) {
            return false;
        }
        if (isGlobal(identity)) {
            return true;
        }
        boolean owner = isOwner(identity, project.getCreatedBy());
        return switch (action) {
            case EDIT -> owner && has(identity, IamPermissionCatalog.PROJECT_EDIT);
            case ARCHIVE, RESTORE -> owner
                    && has(identity, IamPermissionCatalog.PROJECT_ARCHIVE);
            case DELETE -> has(identity, IamPermissionCatalog.PROJECT_DELETE);
        };
    }

    private boolean hasScope(
            RequestIdentity identity,
            UUID projectId,
            String createdBy
    ) {
        if (identity == null || identity.trustLevel() != RequestIdentity.TrustLevel.AUTHENTICATED) {
            return false;
        }
        if (isGlobal(identity)) {
            return true;
        }
        String normalizedProjectId = String.valueOf(projectId);
        return identity.projectIds().stream()
                .anyMatch(normalizedProjectId::equalsIgnoreCase)
                || isOwner(identity, createdBy);
    }

    private boolean isOwner(RequestIdentity identity, String createdBy) {
        return same(createdBy, identity.userId()) || same(createdBy, identity.username());
    }

    private boolean has(RequestIdentity identity, String authority) {
        if (identity == null || authority == null) {
            return false;
        }
        return identity.authorities().stream()
                .filter(Objects::nonNull)
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(authority::equals);
    }

    private Mono<RequestIdentity> authenticatedIdentity() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .filter(identity -> identity.trustLevel()
                        == RequestIdentity.TrustLevel.AUTHENTICATED)
                .switchIfEmpty(projectNotFound());
    }

    private boolean isGlobal(RequestIdentity identity) {
        return identity != null && identity.authorities().stream()
                .filter(Objects::nonNull)
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(GLOBAL_AUTHORITIES::contains);
    }

    private Mono<Void> recordDenied(String policyCode, UUID projectId) {
        return permissionDecisions.recordResourceDenial(
                requirePolicyCode(policyCode),
                "PROJECT",
                projectId.toString()
        );
    }

    private static String requirePolicyCode(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("policyCode is required");
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean same(String left, String right) {
        return left != null && right != null
                && left.trim().equalsIgnoreCase(right.trim());
    }

    private static <T> Mono<T> projectNotFound() {
        return Mono.error(new NotFoundException(PROJECT_NOT_FOUND));
    }

    private static <T> Mono<T> actionForbidden() {
        return Mono.error(new AccessDeniedException(PROJECT_ACTION_FORBIDDEN));
    }
}
