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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProjectAccessPolicyTest {

    private static final String POLICY = "TEST_PROJECT_SCOPE";

    private final SecurityContextAccessor identities =
            mock(SecurityContextAccessor.class);
    private final TestCaseProjectRepository projects =
            mock(TestCaseProjectRepository.class);
    private final PermissionDecisionService denials =
            mock(PermissionDecisionService.class);
    private final ProjectAccessPolicy policy =
            new ProjectAccessPolicy(identities, projects, denials);

    @BeforeEach
    void stubDenialJournal() {
        when(denials.recordResourceDenial(
                anyString(), eq("PROJECT"), anyString())).thenReturn(Mono.empty());
    }

    @Test
    void durableMembershipOwnerAndAdministratorAreTheOnlyAcceptedScopes() {
        UUID projectId = UUID.randomUUID();
        TestCaseProject project = project(projectId, "different-owner");
        when(projects.findById(projectId)).thenReturn(Mono.just(project));

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("member", "member-id", List.of(),
                        List.of(projectId.toString()), IamPermissionCatalog.PROJECT_VIEW)));
        StepVerifier.create(policy.requireProjectAccess(projectId, POLICY))
                .assertNext(identity -> assertThat(identity.username())
                        .isEqualTo("member"))
                .verifyComplete();

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("owner", "different-owner", List.of(), List.of(),
                        IamPermissionCatalog.PROJECT_VIEW)));
        StepVerifier.create(policy.requireProjectAccess(projectId, POLICY))
                .expectNextCount(1)
                .verifyComplete();

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("admin", "admin-id", List.of("ADMIN"), List.of())));
        StepVerifier.create(policy.requireProjectAccess(projectId, POLICY))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void missingAndUnauthorizedProjectsShareSafe404ButOnlyDenialIsAudited() {
        UUID projectId = UUID.randomUUID();
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("outsider", "outsider-id", List.of(), List.of())));
        when(projects.findById(projectId))
                .thenReturn(Mono.empty(), Mono.just(project(projectId, "owner-id")));
        when(denials.recordResourceDenial(
                POLICY, "PROJECT", projectId.toString())).thenReturn(Mono.empty());

        StepVerifier.create(policy.requireProjectAccess(projectId, POLICY))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessage(ProjectAccessPolicy.PROJECT_NOT_FOUND))
                .verify();
        verify(denials, never()).recordResourceDenial(
                POLICY, "PROJECT", projectId.toString());

        StepVerifier.create(policy.requireProjectAccess(projectId, POLICY))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessage(ProjectAccessPolicy.PROJECT_NOT_FOUND))
                .verify();
        verify(denials).recordResourceDenial(
                POLICY, "PROJECT", projectId.toString());
    }

    @Test
    void serverFixedIdentityCannotEnterHumanProjectWorkflow() {
        UUID projectId = UUID.randomUUID();
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                RequestIdentity.serverFixed(
                        "fixture", "fixture", List.of("ADMIN"), List.of(),
                        List.of(projectId.toString()), List.of())));

        StepVerifier.create(policy.requireProjectAccess(projectId, POLICY))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessage(ProjectAccessPolicy.PROJECT_NOT_FOUND))
                .verify();
        verify(projects, never()).findById(projectId);
    }

    @Test
    void accessibleCatalogFiltersOutProjectsOutsideTheSessionSnapshot() {
        UUID allowedId = UUID.randomUUID();
        UUID deniedId = UUID.randomUUID();
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("member", "member-id", List.of(),
                        List.of(allowedId.toString()), IamPermissionCatalog.PROJECT_VIEW)));
        when(projects.findAllByStatusOrderBySortOrderAscCreatedAtDesc(
                TestCaseProject.ProjectStatus.ACTIVE))
                .thenReturn(Flux.just(
                        project(allowedId, "another-owner"),
                        project(deniedId, "another-owner")
                ));

        StepVerifier.create(policy.accessibleActiveProjects())
                .assertNext(project -> assertThat(project.getId()).isEqualTo(allowedId))
                .verifyComplete();
    }

    @Test
    void mutationsRequireTheirSpecificProjectPermissions() {
        UUID projectId = UUID.randomUUID();
        TestCaseProject project = project(projectId, "owner-id");
        when(projects.findById(projectId)).thenReturn(Mono.just(project));
        when(denials.recordResourceDenial(POLICY, "PROJECT", projectId.toString()))
                .thenReturn(Mono.empty());

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("owner", "owner-id", List.of(), List.of())));
        StepVerifier.create(policy.requireCreate())
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(policy.requireProjectAction(
                        projectId, POLICY, ProjectAction.EDIT))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(policy.requireProjectAction(
                        projectId, POLICY, ProjectAction.DELETE))
                .expectError(AccessDeniedException.class)
                .verify();
        verify(denials, org.mockito.Mockito.times(2)).recordResourceDenial(
                POLICY, "PROJECT", projectId.toString());

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("owner", "owner-id", List.of(), List.of(),
                        IamPermissionCatalog.PROJECT_VIEW,
                        IamPermissionCatalog.PROJECT_CREATE,
                        IamPermissionCatalog.PROJECT_EDIT)));
        StepVerifier.create(policy.requireCreate())
                .expectNextCount(1)
                .verifyComplete();
        StepVerifier.create(policy.requireProjectAction(
                        projectId, POLICY, ProjectAction.EDIT))
                .expectNextCount(1)
                .verifyComplete();

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("admin", "admin-id", List.of("ADMIN"), List.of())));
        StepVerifier.create(policy.requireProjectAction(
                        projectId, POLICY, ProjectAction.DELETE))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void platformUseAloneDoesNotRestoreProjectAccess() {
        UUID projectId = UUID.randomUUID();
        when(projects.findById(projectId)).thenReturn(Mono.just(project(projectId, "owner-id")));
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("owner", "owner-id", List.of(), List.of(),
                        IamPermissionCatalog.PLATFORM_USE)));

        StepVerifier.create(policy.requireView())
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(policy.requireProjectAction(
                        projectId, POLICY, ProjectAction.EDIT))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void capabilitiesFollowScopeOwnerAndSpecificProjectRights() {
        UUID projectId = UUID.randomUUID();
        RequestIdentity assignedDeleter = authenticated(
                "member", "member-id", List.of(), List.of(projectId.toString()),
                IamPermissionCatalog.PROJECT_VIEW,
                IamPermissionCatalog.PROJECT_DELETE);

        ProjectCapabilities active = policy.capabilities(
                assignedDeleter, projectId, "another-owner",
                TestCaseProject.ProjectStatus.ACTIVE);

        assertThat(active).isEqualTo(new ProjectCapabilities(true, false, false, false, true));
    }

    private RequestIdentity authenticated(
            String username,
            String userId,
            List<String> roles,
            List<String> projectIds,
            String... permissions
    ) {
        return RequestIdentity.authenticated(
                username, userId, roles, List.of(permissions), projectIds, List.of());
    }

    private TestCaseProject project(UUID id, String owner) {
        TestCaseProject project = new TestCaseProject();
        project.setId(id);
        project.setName("Project " + id);
        project.setCreatedBy(owner);
        project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
        return project;
    }
}
