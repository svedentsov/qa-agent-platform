package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.agentops.application.service.AgentOpsProjectScopeAuthorizer;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProjectAuthorizationDependencyContractTest {
    @Test
    void exposesOnlyTheProductionConstructorWithoutAnUnauditedShortcut() throws Exception {
        assertThat(ProjectAccessPolicy.class.getConstructors()).hasSize(1);
        assertThat(ProjectAccessPolicy.class.getConstructor(SecurityContextAccessor.class,
                TestCaseProjectRepository.class, PermissionDecisionService.class)).isNotNull();
        assertThat(PushProjectScopeAuthorizer.class.getConstructors()).hasSize(1);
        assertThat(PushProjectScopeAuthorizer.class.getConstructor(ProjectAccessPolicy.class)).isNotNull();
        assertThat(AgentOpsProjectScopeAuthorizer.class.getConstructors()).hasSize(1);
        assertThat(AgentOpsProjectScopeAuthorizer.class.getConstructor(ProjectAccessPolicy.class)).isNotNull();
        assertThat(IssueProjectScopeAuthorizer.class.getConstructors()).hasSize(1);
        assertThat(IssueProjectScopeAuthorizer.class.getConstructor(
                IssueRepository.class, ProjectAccessPolicy.class)).isNotNull();
    }

    @Test
    void refusesAMissingDecisionJournal() {
        assertThatThrownBy(() -> new ProjectAccessPolicy(mock(SecurityContextAccessor.class),
                mock(TestCaseProjectRepository.class), null))
                .isInstanceOf(NullPointerException.class).hasMessage("permissionDecisions");
    }

    @Test
    void aFailedDenialJournalNeverTurnsIntoSuccessfulAccess() {
        var identity = RequestIdentity.authenticated("outsider", UUID.randomUUID().toString(),
                List.of("ROLE_USER"), List.of(), List.of(), List.of());
        var identities = mock(SecurityContextAccessor.class);
        var projects = mock(TestCaseProjectRepository.class);
        var decisions = mock(PermissionDecisionService.class);
        UUID projectId = UUID.randomUUID();
        var unavailable = new IllegalStateException("DENIAL_JOURNAL_UNAVAILABLE");
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(identity));
        when(projects.findById(projectId)).thenReturn(Mono.just(TestCaseProject.builder()
                .id(projectId).createdBy(UUID.randomUUID().toString()).build()));
        when(decisions.recordResourceDenial("PROJECT_CATALOG_SCOPE", "PROJECT", projectId.toString()))
                .thenReturn(Mono.error(unavailable));

        StepVerifier.create(new ProjectAccessPolicy(identities, projects, decisions)
                        .requireProjectAccess(projectId, "PROJECT_CATALOG_SCOPE"))
                .expectErrorMatches(error -> error == unavailable).verify();
        verify(decisions).recordResourceDenial("PROJECT_CATALOG_SCOPE", "PROJECT", projectId.toString());
    }
}
