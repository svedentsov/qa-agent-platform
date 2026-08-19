package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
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
        this.permissionDecisions = permissionDecisions;
    }

    public ProjectAccessPolicy(
            SecurityContextAccessor securityContextAccessor,
            TestCaseProjectRepository projectRepository
    ) {
        this(securityContextAccessor, projectRepository, null);
    }

    public Mono<RequestIdentity> requireProjectAccess(
            UUID projectId,
            String policyCode
    ) {
        if (projectId == null) {
            return projectNotFound();
        }
        return authenticatedIdentity()
                .flatMap(identity -> projectRepository.findById(projectId)
                        .flatMap(project -> canAccess(identity, project)
                                ? Mono.just(identity)
                                : recordDenied(policyCode, projectId)
                                        .then(projectNotFound()))
                        .switchIfEmpty(projectNotFound()));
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
        if (isGlobal(identity)) {
            return true;
        }
        String projectId = String.valueOf(project.getId());
        return identity.projectIds().stream()
                .anyMatch(projectId::equalsIgnoreCase)
                || same(project.getCreatedBy(), identity.userId())
                || same(project.getCreatedBy(), identity.username());
    }

    private Mono<RequestIdentity> authenticatedIdentity() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .filter(identity -> identity.trustLevel()
                        == RequestIdentity.TrustLevel.AUTHENTICATED)
                .switchIfEmpty(projectNotFound());
    }

    private boolean isGlobal(RequestIdentity identity) {
        return identity.authorities().stream()
                .filter(Objects::nonNull)
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(GLOBAL_AUTHORITIES::contains);
    }

    private Mono<Void> recordDenied(String policyCode, UUID projectId) {
        if (permissionDecisions == null) {
            return Mono.empty();
        }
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
}
