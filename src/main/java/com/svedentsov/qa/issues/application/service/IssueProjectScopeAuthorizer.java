package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Enforces the project boundary for Issue API resources.
 *
 * <p>Forbidden and missing resources intentionally produce the same opaque response so callers
 * cannot use Issue endpoints to enumerate projects or entities outside their trusted scope.</p>
 */
@Component
@RequiredArgsConstructor
public class IssueProjectScopeAuthorizer {

    private static final String ISSUE_NOT_FOUND = "Задача не найдена";
    private static final String PROJECT_NOT_FOUND = "Проект не найден";
    private static final Set<String> GLOBAL_AUTHORITIES = Set.of("ADMIN", "ROLE_ADMIN");

    private final SecurityContextAccessor securityContextAccessor;
    private final IssueRepository issueRepository;
    private final TestCaseProjectRepository projectRepository;

    public Mono<Void> requireIssueAccess(UUID issueId) {
        if (issueId == null) {
            return issueNotFound();
        }
        return issueRepository.findById(issueId)
                .switchIfEmpty(issueNotFound())
                .flatMap(issue -> requireProjectAccess(issue.getProjectId()))
                .onErrorResume(NotFoundException.class, ignored -> issueNotFound());
    }

    public Mono<Void> requireIssuesAccess(Collection<UUID> issueIds) {
        if (issueIds == null) {
            return issueNotFound();
        }
        return Flux.fromIterable(issueIds)
                .concatMap(this::requireIssueAccess)
                .then();
    }

    public Mono<Void> requireProjectAccess(UUID projectId) {
        if (projectId == null) {
            return projectNotFound();
        }
        return currentIdentity()
                .flatMap(identity -> projectRepository.findById(projectId)
                        .filter(project -> canAccess(identity, project))
                        .switchIfEmpty(projectNotFound())
                        .then());
    }

    public Mono<Void> requireGlobalAccess() {
        return currentIdentity()
                .filter(this::isGlobal)
                .switchIfEmpty(projectNotFound())
                .then();
    }

    public Mono<Boolean> canAccessProject(UUID projectId) {
        if (projectId == null) {
            return Mono.just(false);
        }
        return currentIdentity()
                .flatMap(identity -> projectRepository.findById(projectId)
                        .map(project -> canAccess(identity, project))
                        .defaultIfEmpty(false))
                .onErrorReturn(false);
    }

    private Mono<RequestIdentity> currentIdentity() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(projectNotFound());
    }

    private boolean canAccess(RequestIdentity identity, TestCaseProject project) {
        if (isGlobal(identity)) {
            return true;
        }
        String projectId = String.valueOf(project.getId());
        return identity.projectIds().stream().anyMatch(projectId::equalsIgnoreCase)
                || equalsIdentity(project.getCreatedBy(), identity.userId())
                || equalsIdentity(project.getCreatedBy(), identity.username());
    }

    private boolean isGlobal(RequestIdentity identity) {
        return identity.authorities().stream()
                .filter(value -> value != null)
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(GLOBAL_AUTHORITIES::contains);
    }

    private boolean equalsIdentity(String owner, String identityValue) {
        return owner != null
                && identityValue != null
                && owner.trim().equalsIgnoreCase(identityValue.trim());
    }

    private <T> Mono<T> issueNotFound() {
        return Mono.error(new NotFoundException(ISSUE_NOT_FOUND));
    }

    private <T> Mono<T> projectNotFound() {
        return Mono.error(new NotFoundException(PROJECT_NOT_FOUND));
    }
}
