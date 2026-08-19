package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Test
    void durableMembershipOwnerAndAdministratorAreTheOnlyAcceptedScopes() {
        UUID projectId = UUID.randomUUID();
        TestCaseProject project = project(projectId, "different-owner");
        when(projects.findById(projectId)).thenReturn(Mono.just(project));

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("member", "member-id", List.of(),
                        List.of(projectId.toString()))));
        StepVerifier.create(policy.requireProjectAccess(projectId, POLICY))
                .assertNext(identity -> assertThat(identity.username())
                        .isEqualTo("member"))
                .verifyComplete();

        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                authenticated("owner", "different-owner", List.of(), List.of())));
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
                        List.of(allowedId.toString()))));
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

    private RequestIdentity authenticated(
            String username,
            String userId,
            List<String> roles,
            List<String> projectIds
    ) {
        return RequestIdentity.authenticated(
                username, userId, roles, List.of(), projectIds, List.of());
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
