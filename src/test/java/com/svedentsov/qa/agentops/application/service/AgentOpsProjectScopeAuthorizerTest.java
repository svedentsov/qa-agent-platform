package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentOpsProjectScopeAuthorizerTest {

    private final TestCaseProjectRepository projectRepository =
            mock(TestCaseProjectRepository.class);
    private final PermissionDecisionService permissionDecisions =
            mock(PermissionDecisionService.class);
    private final AgentOpsProjectScopeAuthorizer authorizer =
            new AgentOpsProjectScopeAuthorizer(
                    new ProjectAccessPolicy(new SecurityContextAccessor(""),
                            projectRepository, permissionDecisions)
            );

    @Test
    void allowsAuthenticatedProjectMemberWithoutGlobalAgentOpsPermission() {
        UUID projectId = UUID.randomUUID();
        when(projectRepository.findById(projectId))
                .thenReturn(Mono.just(project(projectId, "different-owner")));

        StepVerifier.create(withIdentity(
                        RequestIdentity.authenticated(
                                "member",
                                "member-id",
                                List.of("ROLE_USER"),
                                List.of(IamPermissionCatalog.PROJECT_VIEW),
                                List.of(projectId.toString()),
                                List.of()
                        ),
                        authorizer.requireProjectAccess(projectId)
                ))
                .verifyComplete();

        verify(permissionDecisions, never()).recordResourceDenial(
                "AGENTOPS_PROJECT_SCOPE",
                "PROJECT",
                projectId.toString()
        );
    }

    @Test
    void hidesAndAuditsExistingForeignProject() {
        UUID projectId = UUID.randomUUID();
        when(projectRepository.findById(projectId))
                .thenReturn(Mono.just(project(projectId, "owner-id")));
        when(permissionDecisions.recordResourceDenial(
                "AGENTOPS_PROJECT_SCOPE",
                "PROJECT",
                projectId.toString()
        )).thenReturn(Mono.empty());

        StepVerifier.create(withIdentity(
                        RequestIdentity.authenticated(
                                "outsider",
                                "outsider-id",
                                List.of("ROLE_USER"),
                                List.of(),
                                List.of(),
                                List.of()
                        ),
                        authorizer.requireProjectAccess(projectId)
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessageNotContaining(projectId.toString()))
                .verify();

        verify(permissionDecisions).recordResourceDenial(
                "AGENTOPS_PROJECT_SCOPE",
                "PROJECT",
                projectId.toString()
        );
    }

    @Test
    void rejectsClientAssertedAdministrativeScope() {
        UUID projectId = UUID.randomUUID();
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
                .expectError(NotFoundException.class)
                .verify();

        verify(projectRepository, never()).findById(projectId);
    }

    private TestCaseProject project(UUID id, String createdBy) {
        return TestCaseProject.builder()
                .id(id)
                .name("project-" + id)
                .createdBy(createdBy)
                .status(TestCaseProject.ProjectStatus.ACTIVE)
                .build();
    }

    private <T> Mono<T> withIdentity(
            RequestIdentity identity,
            Mono<T> operation
    ) {
        return operation.contextWrite(context ->
                context.put(RequestIdentity.CONTEXT_KEY, identity));
    }
}
