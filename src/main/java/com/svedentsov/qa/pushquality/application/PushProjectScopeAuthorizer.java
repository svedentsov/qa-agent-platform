package com.svedentsov.qa.pushquality.application;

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
import java.util.Set;
import java.util.UUID;

/**
 * Uses the platform's trusted identity and project ownership conventions while returning
 * the same safe 404 for missing and unauthorized projects.
 */
@Component
public final class PushProjectScopeAuthorizer {

    private static final Set<String> GLOBAL_AUTHORITIES = Set.of("ADMIN", "ROLE_ADMIN");
    private static final String PROJECT_NOT_FOUND = "Проект не найден";

    private static final String PROJECT_SCOPE_POLICY =
            "PUSH_QUALITY_PROJECT_SCOPE";

    private final SecurityContextAccessor securityContextAccessor;
    private final TestCaseProjectRepository projectRepository;
    private final PermissionDecisionService permissionDecisions;

    @Autowired
    public PushProjectScopeAuthorizer(
            SecurityContextAccessor securityContextAccessor,
            TestCaseProjectRepository projectRepository,
            PermissionDecisionService permissionDecisions
    ) {
        this.securityContextAccessor = securityContextAccessor;
        this.projectRepository = projectRepository;
        this.permissionDecisions = permissionDecisions;
    }

    public PushProjectScopeAuthorizer(
            SecurityContextAccessor securityContextAccessor,
            TestCaseProjectRepository projectRepository
    ) {
        this(securityContextAccessor, projectRepository, null);
    }

    public Mono<RequestIdentity> requireProjectAccess(UUID projectId) {
        if (projectId == null) {
            return projectNotFound();
        }
        return requireAuthenticatedIdentity()
                .flatMap(identity -> projectRepository.findById(projectId)
                        .flatMap(project -> canAccess(identity, project)
                                ? Mono.just(identity)
                                : recordDeniedProjectAccess(projectId)
                                        .then(projectNotFound()))
                        .switchIfEmpty(projectNotFound())
                );
    }

    public Flux<TestCaseProject> accessibleActiveProjects() {
        return requireAuthenticatedIdentity()
                .flatMapMany(identity -> projectRepository
                        .findAllByStatusOrderBySortOrderAscCreatedAtDesc(
                                TestCaseProject.ProjectStatus.ACTIVE
                        )
                        .filter(project -> canAccess(identity, project)));
    }

    private Mono<RequestIdentity> requireAuthenticatedIdentity() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(projectNotFound())
                .filter(identity -> identity.trustLevel()
                        == RequestIdentity.TrustLevel.AUTHENTICATED)
                .switchIfEmpty(projectNotFound());
    }

    private boolean canAccess(RequestIdentity identity, TestCaseProject project) {
        if (identity.authorities().stream()
                .filter(value -> value != null)
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(GLOBAL_AUTHORITIES::contains)) {
            return true;
        }
        String projectId = String.valueOf(project.getId());
        return identity.projectIds().stream().anyMatch(projectId::equalsIgnoreCase)
                || same(project.getCreatedBy(), identity.userId())
                || same(project.getCreatedBy(), identity.username());
    }

    private Mono<Void> recordDeniedProjectAccess(UUID projectId) {
        if (permissionDecisions == null) {
            return Mono.empty();
        }
        return permissionDecisions.recordResourceDenial(
                PROJECT_SCOPE_POLICY,
                "PROJECT",
                projectId.toString()
        );
    }

    private static boolean same(String left, String right) {
        return left != null && right != null && left.trim().equalsIgnoreCase(right.trim());
    }

    private static <T> Mono<T> projectNotFound() {
        return Mono.error(new NotFoundException(PROJECT_NOT_FOUND));
    }
}
