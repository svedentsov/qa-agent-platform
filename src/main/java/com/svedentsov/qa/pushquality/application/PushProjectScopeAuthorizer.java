package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Uses the platform's trusted identity and project ownership conventions while returning
 * the same safe 404 for missing and unauthorized projects.
 */
@Component
public final class PushProjectScopeAuthorizer {

    private static final String PROJECT_SCOPE_POLICY =
        "PUSH_QUALITY_PROJECT_SCOPE";

    private final ProjectAccessPolicy projectAccessPolicy;

    @Autowired
    public PushProjectScopeAuthorizer(ProjectAccessPolicy projectAccessPolicy) {
        this.projectAccessPolicy = projectAccessPolicy;
    }

    public PushProjectScopeAuthorizer(
            SecurityContextAccessor securityContextAccessor,
            TestCaseProjectRepository projectRepository,
            PermissionDecisionService permissionDecisions
    ) {
        this(new ProjectAccessPolicy(
                securityContextAccessor, projectRepository, permissionDecisions));
    }

    public PushProjectScopeAuthorizer(
        SecurityContextAccessor securityContextAccessor,
        TestCaseProjectRepository projectRepository
    ) {
        this(securityContextAccessor, projectRepository, null);
    }

    public Mono<RequestIdentity> requireProjectAccess(UUID projectId) {
        return projectAccessPolicy.requireProjectAccess(
                projectId, PROJECT_SCOPE_POLICY);
    }

    public Flux<TestCaseProject> accessibleActiveProjects() {
        return projectAccessPolicy.accessibleActiveProjects();
    }
}
