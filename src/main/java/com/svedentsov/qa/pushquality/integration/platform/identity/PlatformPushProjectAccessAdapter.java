package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectAccessPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectView;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Keeps canonical platform project authorization and visibility enforcement authoritative.
 */
@Component
public final class PlatformPushProjectAccessAdapter implements PushProjectAccessPort {

    private static final String PROJECT_SCOPE_POLICY = "PUSH_QUALITY_PROJECT_SCOPE";

    private final ProjectAccessPolicy projectAccessPolicy;

    public PlatformPushProjectAccessAdapter(ProjectAccessPolicy projectAccessPolicy) {
        this.projectAccessPolicy = Objects.requireNonNull(projectAccessPolicy, "projectAccessPolicy");
    }

    @Override
    public Mono<PushActor> requireProjectAccess(UUID projectId) {
        return projectAccessPolicy.requireProjectAccess(projectId, PROJECT_SCOPE_POLICY)
            .map(PlatformPushActorAdapter::fromTrustedIdentity);
    }

    @Override
    public Flux<PushProjectView> accessibleActiveProjects() {
        return projectAccessPolicy.accessibleActiveProjects()
            .map(PlatformPushProjectAccessAdapter::toProjectView);
    }

    private static PushProjectView toProjectView(TestCaseProject project) {
        return new PushProjectView(project.getId(), project.getName());
    }
}
