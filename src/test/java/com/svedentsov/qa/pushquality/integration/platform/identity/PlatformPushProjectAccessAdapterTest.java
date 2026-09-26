package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectView;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PlatformPushProjectAccessAdapterTest {

    private static final String PROJECT_SCOPE_POLICY = "PUSH_QUALITY_PROJECT_SCOPE";

    private final SecurityContextAccessor securityContext = mock(SecurityContextAccessor.class);
    private final TestCaseProjectRepository projects = mock(TestCaseProjectRepository.class);
    private final PermissionDecisionService permissionDecisions = mock(PermissionDecisionService.class);
    private final ProjectAccessPolicy policy = new ProjectAccessPolicy(
        securityContext, projects, permissionDecisions);
    private final PlatformPushProjectAccessAdapter adapter =
        new PlatformPushProjectAccessAdapter(policy);

    @Test
    void returnsActorOnlyAfterCanonicalPolicyAuthorizesProject() {
        UUID projectId = UUID.randomUUID();
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            RequestIdentity.authenticated(
                "trusted-name", "trusted-id", List.of(),
                List.of(IamPermissionCatalog.PROJECT_VIEW),
                List.of(projectId.toString()), List.of())));
        when(projects.findById(projectId)).thenReturn(Mono.just(project(projectId, "project-name", "owner")));

        StepVerifier.create(adapter.requireProjectAccess(projectId))
            .assertNext(actor -> assertThat(actor)
                .isEqualTo(new PushActor(
                    "trusted-id",
                    Optional.ofNullable("trusted-name"),
                    PushActor.TrustLevel.AUTHENTICATED
                )))
            .verifyComplete();

        verify(projects).findById(projectId);
        verify(permissionDecisions, never()).recordResourceDenial(
            PROJECT_SCOPE_POLICY, "PROJECT", projectId.toString());
    }

    @Test
    void preservesGlobalAuthenticatedProjectGrantWhenIdentityHasNoUserId() {
        UUID projectId = UUID.randomUUID();
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            RequestIdentity.authenticated(
                null, null, List.of("ADMIN"), List.of(), List.of(), List.of())));
        when(projects.findById(projectId)).thenReturn(Mono.just(project(projectId, "project-name", "owner")));

        StepVerifier.create(adapter.requireProjectAccess(projectId))
            .assertNext(actor -> assertThat(actor)
                .isEqualTo(new PushActor(
                    null,
                    Optional.empty(),
                    PushActor.TrustLevel.AUTHENTICATED
                )))
            .verifyComplete();

        verify(projects).findById(projectId);
        verify(permissionDecisions, never()).recordResourceDenial(
            PROJECT_SCOPE_POLICY, "PROJECT", projectId.toString());
    }

    @Test
    void preservesSafeNotFoundAndForbiddenPolicyOutcomes() {
        UUID projectId = UUID.randomUUID();
        when(permissionDecisions.recordResourceDenial(
            anyString(), eq("PROJECT"), anyString())).thenReturn(Mono.empty());
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(
            Mono.just(RequestIdentity.authenticated(
                "outsider", "outsider-id", List.of(), List.of(), List.of(), List.of())),
            Mono.just(RequestIdentity.authenticated(
                "outsider", "outsider-id", List.of(), List.of(), List.of(), List.of())),
            Mono.just(RequestIdentity.authenticated(
                "member", "member-id", List.of(), List.of(),
                List.of(projectId.toString()), List.of())));
        when(projects.findById(projectId)).thenReturn(
            Mono.empty(),
            Mono.just(project(projectId, "project-name", "owner-id")),
            Mono.just(project(projectId, "project-name", "owner-id")));

        StepVerifier.create(adapter.requireProjectAccess(projectId))
            .expectError(NotFoundException.class)
            .verify();
        StepVerifier.create(adapter.requireProjectAccess(projectId))
            .expectError(NotFoundException.class)
            .verify();
        StepVerifier.create(adapter.requireProjectAccess(projectId))
            .expectError(AccessDeniedException.class)
            .verify();

        verify(permissionDecisions, times(2)).recordResourceDenial(
            PROJECT_SCOPE_POLICY, "PROJECT", projectId.toString());
    }

    @Test
    void returnsOnlyActiveProjectsVisibleUnderTheCanonicalPolicyAsMinimalViews() {
        UUID visibleId = UUID.randomUUID();
        UUID hiddenId = UUID.randomUUID();
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            RequestIdentity.authenticated(
                "member", "member-id", List.of(),
                List.of(IamPermissionCatalog.PROJECT_VIEW),
                List.of(visibleId.toString()), List.of())));
        when(projects.findAllByStatusOrderBySortOrderAscCreatedAtDesc(
            TestCaseProject.ProjectStatus.ACTIVE))
            .thenReturn(Flux.just(
                project(visibleId, "visible-project", "another-owner"),
                project(hiddenId, "hidden-project", "another-owner")));

        StepVerifier.create(adapter.accessibleActiveProjects())
            .assertNext(view -> assertThat(view)
                .isEqualTo(new PushProjectView(visibleId, "visible-project")))
            .verifyComplete();
    }

    private static TestCaseProject project(UUID id, String name, String owner) {
        return TestCaseProject.builder()
            .id(id)
            .name(name)
            .createdBy(owner)
            .status(TestCaseProject.ProjectStatus.ACTIVE)
            .build();
    }
}
