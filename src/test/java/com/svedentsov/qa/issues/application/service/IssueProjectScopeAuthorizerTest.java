package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.domain.entity.Issue;
import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.anyString;

class IssueProjectScopeAuthorizerTest {

    private final IssueRepository issueRepository = mock(IssueRepository.class);
    private final TestCaseProjectRepository projectRepository = mock(TestCaseProjectRepository.class);
    private final PermissionDecisionService decisions = mock(PermissionDecisionService.class);
    private final IssueProjectScopeAuthorizer authorizer = new IssueProjectScopeAuthorizer(
            issueRepository,
            new ProjectAccessPolicy(new SecurityContextAccessor(""), projectRepository, decisions)
    );

    @BeforeEach
    void recordDenials() {
        when(decisions.recordResourceDenial(anyString(), anyString(), anyString()))
                .thenReturn(Mono.empty());
    }

    @Test
    void hidesIssueOwnedByAnotherProjectUserBehindOpaqueNotFound() {
        UUID issueId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        String ownerId = UUID.randomUUID().toString();
        RequestIdentity otherUser = user("other-user", UUID.randomUUID().toString(), List.of());
        stubIssueProject(issueId, projectId, ownerId);

        StepVerifier.create(withIdentity(otherUser, authorizer.requireIssueAccess(issueId)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessage("Задача не найдена")
                        .hasMessageNotContaining(issueId.toString())
                        .hasMessageNotContaining(projectId.toString()))
                .verify();
        verify(decisions).recordResourceDenial("ISSUE_PROJECT_SCOPE", "PROJECT", projectId.toString());
    }

    @Test
    void permitsProjectOwnerByStableUserId() {
        UUID issueId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        String ownerId = UUID.randomUUID().toString();
        RequestIdentity owner = user("project-owner", ownerId, List.of());
        stubIssueProject(issueId, projectId, ownerId);

        StepVerifier.create(withIdentity(owner, authorizer.requireIssueAccess(issueId)))
                .verifyComplete();
    }

    @Test
    void permitsTrustedExplicitProjectScope() {
        UUID issueId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        RequestIdentity scopedUser = user(
                "project-member",
                UUID.randomUUID().toString(),
                List.of(projectId.toString())
        );
        stubIssueProject(issueId, projectId, UUID.randomUUID().toString());

        StepVerifier.create(withIdentity(scopedUser, authorizer.requireIssueAccess(issueId)))
                .verifyComplete();
    }

    @Test
    void permitsAdministratorWithoutProjectMembership() {
        UUID issueId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        RequestIdentity admin = RequestIdentity.authenticated(
                "admin",
                UUID.randomUUID().toString(),
                List.of("ROLE_ADMIN"),
                List.of(),
                List.of(),
                List.of()
        );
        stubIssueProject(issueId, projectId, UUID.randomUUID().toString());

        StepVerifier.create(withIdentity(admin, authorizer.requireIssueAccess(issueId)))
                .verifyComplete();
    }

    @Test
    void missingAndUntrustedIdentitiesFailClosed() {
        UUID issueId = UUID.randomUUID();
        when(issueRepository.findById(issueId)).thenReturn(Mono.empty());

        StepVerifier.create(authorizer.requireIssueAccess(issueId))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessage("Задача не найдена"))
                .verify();

        UUID projectId = UUID.randomUUID();
        stubIssueProject(issueId, projectId, UUID.randomUUID().toString());
        RequestIdentity clientAsserted = new RequestIdentity(
                "spoofed-admin",
                "spoofed-id",
                List.of("ROLE_ADMIN"),
                List.of(),
                List.of(projectId.toString()),
                List.of(),
                RequestIdentity.TrustLevel.CLIENT_ASSERTED
        );

        StepVerifier.create(withIdentity(clientAsserted, authorizer.requireIssueAccess(issueId)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessage("Задача не найдена"))
                .verify();
    }

    private void stubIssueProject(UUID issueId, UUID projectId, String createdBy) {
        Issue issue = Issue.builder()
                .id(issueId)
                .projectId(projectId)
                .build();
        TestCaseProject project = TestCaseProject.builder()
                .id(projectId)
                .name("scope fixture")
                .createdBy(createdBy)
                .build();
        when(issueRepository.findById(issueId)).thenReturn(Mono.just(issue));
        when(projectRepository.findById(projectId)).thenReturn(Mono.just(project));
    }

    private RequestIdentity user(String username, String userId, List<String> projectIds) {
        return RequestIdentity.authenticated(
                username,
                userId,
                List.of("ROLE_USER"),
                List.of(IamPermissionCatalog.PROJECT_VIEW),
                projectIds,
                List.of()
        );
    }

    private <T> Mono<T> withIdentity(RequestIdentity identity, Mono<T> operation) {
        return operation.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }
}
