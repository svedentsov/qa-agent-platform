package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Authorizes project-scoped AgentOps reads without granting access to the global
 * AgentOps workspace. Missing and inaccessible projects intentionally share the
 * same opaque response.
 */
@Component
public class AgentOpsProjectScopeAuthorizer {

    private static final String PROJECT_SCOPE_POLICY =
            "AGENTOPS_PROJECT_SCOPE";

    private final ProjectAccessPolicy projectAccessPolicy;

    @Autowired
    public AgentOpsProjectScopeAuthorizer(ProjectAccessPolicy projectAccessPolicy) {
        this.projectAccessPolicy = java.util.Objects.requireNonNull(
                projectAccessPolicy, "projectAccessPolicy");
    }

    public Mono<Void> requireProjectAccess(UUID projectId) {
        return projectAccessPolicy.requireProjectAccess(
                projectId, PROJECT_SCOPE_POLICY).then();
    }
}
