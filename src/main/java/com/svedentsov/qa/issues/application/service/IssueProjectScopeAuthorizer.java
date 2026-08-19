package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.UUID;

/**
 * Enforces the project boundary for Issue API resources.
 *
 * <p>Forbidden and missing resources intentionally produce the same opaque response so callers
 * cannot use Issue endpoints to enumerate projects or entities outside their trusted scope.</p>
 */
@Component
public class IssueProjectScopeAuthorizer {

    private static final String ISSUE_NOT_FOUND = "Задача не найдена";
    private static final String PROJECT_SCOPE_POLICY = "ISSUE_PROJECT_SCOPE";

    private final IssueRepository issueRepository;
    private final ProjectAccessPolicy projectAccessPolicy;

    @Autowired
    public IssueProjectScopeAuthorizer(
            IssueRepository issueRepository,
            ProjectAccessPolicy projectAccessPolicy
    ) {
        this.issueRepository = issueRepository;
        this.projectAccessPolicy = projectAccessPolicy;
    }

    public IssueProjectScopeAuthorizer(
            SecurityContextAccessor securityContextAccessor,
            IssueRepository issueRepository,
            TestCaseProjectRepository projectRepository
    ) {
        this(issueRepository, new ProjectAccessPolicy(
                securityContextAccessor, projectRepository));
    }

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
        return projectAccessPolicy.requireProjectAccess(
                projectId, PROJECT_SCOPE_POLICY).then();
    }

    public Mono<Void> requireGlobalAccess() {
        return projectAccessPolicy.requireGlobalAccess();
    }

    public Mono<Boolean> canAccessProject(UUID projectId) {
        return projectAccessPolicy.canAccessProject(projectId);
    }

    private <T> Mono<T> issueNotFound() {
        return Mono.error(new NotFoundException(ISSUE_NOT_FOUND));
    }

}
