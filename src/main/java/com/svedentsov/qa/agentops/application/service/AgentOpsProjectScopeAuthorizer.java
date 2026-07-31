package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Authorizes project-scoped AgentOps reads without granting access to the global
 * AgentOps workspace. Missing and inaccessible projects intentionally share the
 * same opaque response.
 */
@Component
@RequiredArgsConstructor
public class AgentOpsProjectScopeAuthorizer {

    private static final Set<String> GLOBAL_AUTHORITIES =
            Set.of("ADMIN", "ROLE_ADMIN");
    private static final String PROJECT_NOT_FOUND =
            "РџСЂРѕРµРєС‚ РЅРµ РЅР°Р№РґРµРЅ";
    private static final String PROJECT_SCOPE_POLICY =
            "AGENTOPS_PROJECT_SCOPE";

    private final SecurityContextAccessor securityContextAccessor;
    private final TestCaseProjectRepository projectRepository;
    private final PermissionDecisionService permissionDecisions;

    public Mono<Void> requireProjectAccess(UUID projectId) {
        if (projectId == null) {
            return projectNotFound();
        }
        return authenticatedIdentity()
                .flatMap(identity -> projectRepository.findById(projectId)
                        .switchIfEmpty(projectNotFound())
                        .flatMap(project -> canAccess(identity, project)
                                ? Mono.empty()
                                : recordDeniedAccess(projectId)
                                        .then(projectNotFound())));
    }

    private Mono<RequestIdentity> authenticatedIdentity() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .filter(identity -> identity.trustLevel()
                        == RequestIdentity.TrustLevel.AUTHENTICATED)
                .switchIfEmpty(projectNotFound());
    }

    private boolean canAccess(
            RequestIdentity identity,
            TestCaseProject project
    ) {
        if (identity.authorities().stream()
                .filter(value -> value != null)
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(GLOBAL_AUTHORITIES::contains)) {
            return true;
        }
        String projectId = String.valueOf(project.getId());
        return identity.projectIds().stream()
                .anyMatch(projectId::equalsIgnoreCase)
                || same(project.getCreatedBy(), identity.userId())
                || same(project.getCreatedBy(), identity.username());
    }

    private Mono<Void> recordDeniedAccess(UUID projectId) {
        return permissionDecisions.recordResourceDenial(
                PROJECT_SCOPE_POLICY,
                "PROJECT",
                projectId.toString()
        );
    }

    private static boolean same(String left, String right) {
        return left != null
                && right != null
                && left.trim().equalsIgnoreCase(right.trim());
    }

    private static <T> Mono<T> projectNotFound() {
        return Mono.error(new NotFoundException(PROJECT_NOT_FOUND));
    }
}
