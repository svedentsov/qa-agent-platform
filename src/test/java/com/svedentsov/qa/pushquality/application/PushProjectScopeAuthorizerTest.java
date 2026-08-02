package com.svedentsov.qa.pushquality.application;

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

class PushProjectScopeAuthorizerTest {

    private final TestCaseProjectRepository projectRepository = mock(
            TestCaseProjectRepository.class
    );
    private final PushProjectScopeAuthorizer authorizer = new PushProjectScopeAuthorizer(
            new SecurityContextAccessor(""),
            projectRepository
    );

    @Test
    void allowsTrustedProjectScopeOwnerAndAdministrator() {
        UUID scopedProject = UUID.randomUUID();
        UUID ownerProject = UUID.randomUUID();
        UUID adminProject = UUID.randomUUID();
        stubProject(scopedProject, "different-owner");
        stubProject(ownerProject, "owner-id");
        stubProject(adminProject, "different-owner");

        StepVerifier.create(withIdentity(
                        user("member", "member-id", List.of(scopedProject.toString())),
                        authorizer.requireProjectAccess(scopedProject)
                ))
                .assertNext(identity -> assertThat(identity.userId()).isEqualTo("member-id"))
                .verifyComplete();
        StepVerifier.create(withIdentity(
                        user("owner", "owner-id", List.of()),
                        authorizer.requireProjectAccess(ownerProject)
                ))
                .assertNext(identity -> assertThat(identity.userId()).isEqualTo("owner-id"))
                .verifyComplete();
        StepVerifier.create(withIdentity(
                        RequestIdentity.authenticated(
                                "admin",
                                "admin-id",
                                List.of("ROLE_ADMIN"),
                                List.of(),
                                List.of(),
                                List.of()
                        ),
                        authorizer.requireProjectAccess(adminProject)
                ))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void missingUnauthorizedAndClientAssertedScopesShareOpaqueNotFound() {
        UUID projectId = UUID.randomUUID();
        stubProject(projectId, "owner-id");

        StepVerifier.create(withIdentity(
                        user("other", "other-id", List.of()),
                        authorizer.requireProjectAccess(projectId)
                ))
                .expectErrorSatisfies(this::assertOpaqueNotFound)
                .verify();
        StepVerifier.create(authorizer.requireProjectAccess(projectId))
                .expectErrorSatisfies(this::assertOpaqueNotFound)
                .verify();
        RequestIdentity spoofed = new RequestIdentity(
                "spoofed",
                "spoofed-id",
                List.of("ROLE_ADMIN"),
                List.of(),
                List.of(projectId.toString()),
                List.of(),
                RequestIdentity.TrustLevel.CLIENT_ASSERTED
        );
        StepVerifier.create(withIdentity(
                        spoofed,
                        authorizer.requireProjectAccess(projectId)
                ))
                .expectErrorSatisfies(this::assertOpaqueNotFound)
                .verify();
        RequestIdentity serviceIdentity = RequestIdentity.serverFixed(
                "pushquality-automation",
                "pushquality-automation",
                List.of("ROLE_ADMIN"),
                List.of(),
                List.of(projectId.toString()),
                List.of()
        );
        StepVerifier.create(withIdentity(
                        serviceIdentity,
                        authorizer.requireProjectAccess(projectId)
                ))
                .expectErrorSatisfies(this::assertOpaqueNotFound)
                .verify();

        UUID missing = UUID.randomUUID();
        when(projectRepository.findById(missing)).thenReturn(Mono.empty());
        StepVerifier.create(withIdentity(
                        user("member", "member-id", List.of(missing.toString())),
                        authorizer.requireProjectAccess(missing)
                ))
                .expectErrorSatisfies(this::assertOpaqueNotFound)
                .verify();
    }

    @Test
    void existingForeignProjectIsAuditedButMissingProjectIsNot() {
        UUID foreignProject = UUID.randomUUID();
        UUID missingProject = UUID.randomUUID();
        stubProject(foreignProject, "owner-id");
        when(projectRepository.findById(missingProject))
                .thenReturn(Mono.empty());
        PermissionDecisionService decisions =
                mock(PermissionDecisionService.class);
        when(decisions.recordResourceDenial(
                "PUSH_QUALITY_PROJECT_SCOPE",
                "PROJECT",
                foreignProject.toString()
        )).thenReturn(Mono.empty());
        PushProjectScopeAuthorizer audited =
                new PushProjectScopeAuthorizer(
                        new SecurityContextAccessor(""),
                        projectRepository,
                        decisions
                );
        RequestIdentity outsider = user("other", "other-id", List.of());

        StepVerifier.create(withIdentity(
                        outsider,
                        audited.requireProjectAccess(foreignProject)
                ))
                .expectErrorSatisfies(this::assertOpaqueNotFound)
                .verify();
        StepVerifier.create(withIdentity(
                        outsider,
                        audited.requireProjectAccess(missingProject)
                ))
                .expectErrorSatisfies(this::assertOpaqueNotFound)
                .verify();

        verify(decisions).recordResourceDenial(
                "PUSH_QUALITY_PROJECT_SCOPE",
                "PROJECT",
                foreignProject.toString()
        );
        verify(decisions, never()).recordResourceDenial(
                "PUSH_QUALITY_PROJECT_SCOPE",
                "PROJECT",
                missingProject.toString()
        );
    }

    @Test
    void listsOnlyActiveProjectsVisibleToTheTrustedIdentity() {
        UUID owned = UUID.randomUUID();
        UUID scoped = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        TestCaseProject ownedProject = project(owned, "owner-id");
        TestCaseProject scopedProject = project(scoped, "different-owner");
        TestCaseProject foreignProject = project(foreign, "different-owner");
        when(projectRepository
                .findAllByStatusOrderBySortOrderAscCreatedAtDesc(
                        TestCaseProject.ProjectStatus.ACTIVE
                ))
                .thenReturn(Flux.just(
                        foreignProject,
                        scopedProject,
                        ownedProject
                ));

        StepVerifier.create(withIdentity(
                        user(
                                "owner",
                                "owner-id",
                                List.of(scoped.toString())
                        ),
                        authorizer.accessibleActiveProjects().collectList()
                ))
                .assertNext(projects -> assertThat(projects)
                        .extracting(TestCaseProject::getId)
                        .containsExactly(scoped, owned))
                .verifyComplete();
    }

    private void stubProject(UUID projectId, String createdBy) {
        when(projectRepository.findById(projectId)).thenReturn(Mono.just(
                project(projectId, createdBy)
        ));
    }

    private TestCaseProject project(UUID projectId, String createdBy) {
        return TestCaseProject.builder()
                .id(projectId)
                .name("project-" + projectId)
                .createdBy(createdBy)
                .status(TestCaseProject.ProjectStatus.ACTIVE)
                .build();
    }

    private RequestIdentity user(String username, String userId, List<String> projects) {
        return RequestIdentity.authenticated(
                username,
                userId,
                List.of("ROLE_USER"),
                List.of(),
                projects,
                List.of()
        );
    }

    private <T> Mono<T> withIdentity(RequestIdentity identity, Mono<T> operation) {
        return operation.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }

    private void assertOpaqueNotFound(Throwable error) {
        assertThat(error)
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Проект не найден")
                .hasMessageNotContaining("owner-id");
    }
}
