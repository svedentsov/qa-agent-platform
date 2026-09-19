package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.projects.application.ProjectAction;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.service.ProjectService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectControllerAuthorizationTest {

    private static final String USER = "legacy-user";
    private static final String POLICY = "TMS_PROJECT_SCOPE";

    @Mock
    private ProjectService projectService;
    @Mock
    private ProjectAccessPolicy projectAccessPolicy;

    private ProjectController controller;
    private RequestIdentity identity;

    @BeforeEach
    void setUp() {
        controller = new ProjectController(projectService, projectAccessPolicy);
        identity = RequestIdentity.authenticated(
                USER, "legacy-user-id", List.of(), List.of(), List.of(), List.of());
    }

    @Test
    void createAndQuickCreateRequireCreatePermission() {
        CreateProjectRequest request = new CreateProjectRequest(
                "In-memory project", "description", null, "QA");
        ProjectResponse response = response(UUID.randomUUID());
        when(projectAccessPolicy.requireCreate()).thenReturn(Mono.just(identity));
        when(projectService.createProject(request, USER)).thenReturn(Mono.just(response));
        when(projectService.createProjectWithAutoName(USER)).thenReturn(Mono.just(response));

        StepVerifier.create(controller.createProject(request, USER))
                .assertNext(result -> assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED))
                .verifyComplete();
        StepVerifier.create(controller.createProjectQuick(USER))
                .assertNext(result -> assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED))
                .verifyComplete();

        verify(projectAccessPolicy, org.mockito.Mockito.times(2)).requireCreate();
    }

    @Test
    void deniedCreateDoesNotInvokeLegacyService() {
        CreateProjectRequest request = new CreateProjectRequest("Denied project", null, null, null);
        when(projectAccessPolicy.requireCreate())
                .thenReturn(Mono.error(new AccessDeniedException("forbidden")));

        StepVerifier.create(controller.createProject(request, USER))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(projectService, never()).createProject(any(CreateProjectRequest.class), eq(USER));
    }

    @Test
    void readsRequireViewThenFilterByCanonicalProjectScope() {
        UUID visibleId = UUID.randomUUID();
        UUID hiddenId = UUID.randomUUID();
        ProjectResponse visible = response(visibleId);
        ProjectResponse hidden = response(hiddenId);
        when(projectAccessPolicy.requireView()).thenReturn(Mono.just(identity));
        when(projectAccessPolicy.accessibleProjects()).thenReturn(Flux.just(entity(visibleId)));
        when(projectAccessPolicy.accessibleActiveProjects()).thenReturn(Flux.just(entity(visibleId)));
        when(projectService.getAllProjects()).thenReturn(Flux.just(visible, hidden));
        when(projectService.getActiveProjects()).thenReturn(Flux.just(visible, hidden));
        when(projectAccessPolicy.requireProjectAccess(visibleId, POLICY))
                .thenReturn(Mono.just(identity));
        when(projectService.getProject(visibleId)).thenReturn(Mono.just(visible));

        StepVerifier.create(controller.getAllProjects().collectList())
                .assertNext(projects -> assertThat(projects).containsExactly(visible))
                .verifyComplete();
        StepVerifier.create(controller.getActiveProjects().collectList())
                .assertNext(projects -> assertThat(projects).containsExactly(visible))
                .verifyComplete();
        StepVerifier.create(controller.getProject(visibleId))
                .assertNext(result -> assertThat(result.getBody()).isEqualTo(visible))
                .verifyComplete();

        verify(projectAccessPolicy, org.mockito.Mockito.times(2)).requireView();
        verify(projectAccessPolicy).requireProjectAccess(visibleId, POLICY);
    }

    @Test
    void deniedViewDoesNotQueryLegacyProjectService() {
        when(projectAccessPolicy.requireView())
                .thenReturn(Mono.error(new AccessDeniedException("forbidden")));

        StepVerifier.create(controller.getAllProjects())
                .expectError(AccessDeniedException.class)
                .verify();

        verify(projectService, never()).getAllProjects();
        verify(projectAccessPolicy, never()).accessibleProjects();
    }

    @Test
    void lifecycleCommandsUseTheirDedicatedProjectActions() {
        UUID projectId = UUID.randomUUID();
        CreateProjectRequest request = new CreateProjectRequest("Updated project", null, null, null);
        ProjectResponse response = response(projectId);
        when(projectAccessPolicy.requireProjectAction(projectId, POLICY, ProjectAction.ARCHIVE))
                .thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireProjectAction(projectId, POLICY, ProjectAction.RESTORE))
                .thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireProjectAction(projectId, POLICY, ProjectAction.EDIT))
                .thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireProjectAction(projectId, POLICY, ProjectAction.DELETE))
                .thenReturn(Mono.just(identity));
        when(projectService.archiveProject(projectId)).thenReturn(Mono.empty());
        when(projectService.unarchiveProject(projectId)).thenReturn(Mono.empty());
        when(projectService.updateProject(projectId, request, USER)).thenReturn(Mono.just(response));
        when(projectService.deleteProject(projectId)).thenReturn(Mono.empty());

        StepVerifier.create(controller.archiveProject(projectId))
                .assertNext(result -> assertThat(result.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT))
                .verifyComplete();
        StepVerifier.create(controller.unarchiveProject(projectId))
                .assertNext(result -> assertThat(result.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT))
                .verifyComplete();
        StepVerifier.create(controller.updateProject(projectId, request, USER))
                .assertNext(result -> assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK))
                .verifyComplete();
        StepVerifier.create(controller.deleteProject(projectId)).verifyComplete();

        verify(projectAccessPolicy).requireProjectAction(projectId, POLICY, ProjectAction.ARCHIVE);
        verify(projectAccessPolicy).requireProjectAction(projectId, POLICY, ProjectAction.RESTORE);
        verify(projectAccessPolicy).requireProjectAction(projectId, POLICY, ProjectAction.EDIT);
        verify(projectAccessPolicy).requireProjectAction(projectId, POLICY, ProjectAction.DELETE);
    }

    @Test
    void reorderRequiresEditScopeForEveryProjectBeforeAnyMutation() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> requested = List.of(first, second);
        when(projectAccessPolicy.requireProjectAction(first, POLICY, ProjectAction.EDIT))
                .thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireProjectAction(second, POLICY, ProjectAction.EDIT))
                .thenReturn(Mono.just(identity));
        when(projectService.reorderProjects(requested)).thenReturn(Mono.empty());

        StepVerifier.create(controller.reorderProjects(requested))
                .assertNext(result -> assertThat(result.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT))
                .verifyComplete();

        var calls = inOrder(projectAccessPolicy, projectService);
        calls.verify(projectAccessPolicy).requireProjectAction(first, POLICY, ProjectAction.EDIT);
        calls.verify(projectAccessPolicy).requireProjectAction(second, POLICY, ProjectAction.EDIT);
        calls.verify(projectService).reorderProjects(requested);
    }

    @Test
    void reorderDoesNotMutateWhenOneProjectIsOutsideEditScope() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> requested = List.of(first, second);
        when(projectAccessPolicy.requireProjectAction(first, POLICY, ProjectAction.EDIT))
                .thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireProjectAction(second, POLICY, ProjectAction.EDIT))
                .thenReturn(Mono.error(new AccessDeniedException("forbidden")));

        StepVerifier.create(controller.reorderProjects(requested))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(projectService, never()).reorderProjects(any());
    }

    private static ProjectResponse response(UUID id) {
        OffsetDateTime now = OffsetDateTime.parse("2026-09-20T00:00:00Z");
        return new ProjectResponse(
                id, "Project " + id, "description", "https://confluence.example/project", "QA",
                TestCaseProject.ProjectStatus.ACTIVE, 0, USER, now, now, 0, 0, 0);
    }

    private static TestCaseProject entity(UUID id) {
        TestCaseProject project = new TestCaseProject();
        project.setId(id);
        project.setName("Project " + id);
        project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
        return project;
    }
}
