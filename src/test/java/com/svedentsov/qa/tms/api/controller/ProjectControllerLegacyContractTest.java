package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.agent.api.controller.AgentExceptionHandler;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.service.ProjectService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.infrastructure.security.CurrentUserResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Characterizes the public legacy project contract before its consumers move
 * to the neutral project API. All synthetic metadata exists only in memory.
 */
class ProjectControllerLegacyContractTest {

    private static final String ACTOR_ID = "40000000-0000-0000-0000-000000000097";

    private final ProjectService projectService = mock(ProjectService.class);
    private final ProjectAccessPolicy projectAccessPolicy = mock(ProjectAccessPolicy.class);
    private final UUID projectId = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private WebTestClient client;

    @BeforeEach
    void bindController() {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                ACTOR_ID, null, List.of());
        RequestIdentity identity = RequestIdentity.authenticated(
                ACTOR_ID, ACTOR_ID, List.of(), List.of(), List.of(), List.of());
        when(projectAccessPolicy.requireView()).thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireCreate()).thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireProjectAccess(any(UUID.class), anyString()))
                .thenReturn(Mono.just(identity));
        when(projectAccessPolicy.requireProjectAction(
                any(UUID.class), anyString(), any()))
                .thenReturn(Mono.just(identity));
        when(projectAccessPolicy.accessibleProjects()).thenReturn(Flux.just(scopeProject()));
        when(projectAccessPolicy.accessibleActiveProjects()).thenReturn(Flux.just(scopeProject()));
        client = WebTestClient.bindToController(
                        new ProjectController(projectService, projectAccessPolicy))
                .controllerAdvice(new AgentExceptionHandler())
                .argumentResolvers(configurer -> configurer.addCustomResolver(
                        new CurrentUserResolver()))
                .webFilter((exchange, chain) -> chain.filter(exchange.mutate()
                        .principal(Mono.just(authentication))
                        .build()))
                .build();
    }

    private TestCaseProject scopeProject() {
        TestCaseProject project = new TestCaseProject();
        project.setId(projectId);
        project.setName("Каталог");
        project.setCreatedBy(ACTOR_ID);
        project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
        return project;
    }

    @Test
    void listRetainsTheLegacyArrayResponseAndDelegation() {
        when(projectService.getAllProjects()).thenReturn(Flux.just(projectResponse()));

        client.get().uri("/api/v1/tms/projects")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(projectId.toString())
                .jsonPath("$[0].name").isEqualTo("Каталог")
                .jsonPath("$[0].description").isEqualTo("Описание")
                .jsonPath("$[0].confluenceUrl").isEqualTo("https://example.test/wiki")
                .jsonPath("$[0].jiraProjectKey").isEqualTo("CAT");

        verify(projectService).getAllProjects();
    }

    @Test
    void getRetainsTheLegacyResponseEnvelopeAndDelegation() {
        when(projectService.getProject(projectId)).thenReturn(Mono.just(projectResponse()));

        client.get().uri("/api/v1/tms/projects/{id}", projectId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(projectId.toString())
                .jsonPath("$.status").isEqualTo("ACTIVE");

        verify(projectService).getProject(projectId);
    }

    @Test
    void createUsesTrustedActorAndReturnsCreatedProject() {
        when(projectService.createProject(any(CreateProjectRequest.class), eq(ACTOR_ID)))
                .thenReturn(Mono.just(projectResponse()));

        client.post().uri("/api/v1/tms/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"name":"Каталог","description":"Описание","confluenceUrl":"https://example.test/wiki","jiraProjectKey":"CAT"}
                        """)
                .exchange()
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.id").isEqualTo(projectId.toString());

        verify(projectService).createProject(new CreateProjectRequest(
                "Каталог", "Описание", "https://example.test/wiki", "CAT"), ACTOR_ID);
    }

    @Test
    void updateUsesTrustedActorAndRetainsAllLegacyFields() {
        when(projectService.updateProject(eq(projectId), any(CreateProjectRequest.class), eq(ACTOR_ID)))
                .thenReturn(Mono.just(projectResponse()));

        client.put().uri("/api/v1/tms/projects/{id}", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"name":"Переименованный каталог","description":"Описание","confluenceUrl":"https://example.test/wiki","jiraProjectKey":"CAT"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.id").isEqualTo(projectId.toString());

        verify(projectService).updateProject(projectId, new CreateProjectRequest(
                "Переименованный каталог", "Описание", "https://example.test/wiki", "CAT"),
                ACTOR_ID);
    }

    @Test
    void archiveDelegatesAndReturnsNoContent() {
        when(projectService.archiveProject(projectId)).thenReturn(Mono.empty());

        client.post().uri("/api/v1/tms/projects/{id}/archive", projectId)
                .exchange().expectStatus().isNoContent();

        verify(projectService).archiveProject(projectId);
    }

    @Test
    void unarchiveDelegatesAndReturnsNoContent() {
        when(projectService.unarchiveProject(projectId)).thenReturn(Mono.empty());

        client.post().uri("/api/v1/tms/projects/{id}/unarchive", projectId)
                .exchange().expectStatus().isNoContent();

        verify(projectService).unarchiveProject(projectId);
    }

    @Test
    void deleteDelegatesAndReturnsNoContent() {
        when(projectService.deleteProject(projectId)).thenReturn(Mono.empty());

        client.delete().uri("/api/v1/tms/projects/{id}", projectId)
                .exchange().expectStatus().isNoContent();

        verify(projectService).deleteProject(projectId);
    }

    @Test
    void reorderRetainsTheLegacyListBodyAndNoContentResponse() {
        List<UUID> order = List.of(projectId, UUID.fromString(
                "20000000-0000-0000-0000-000000000002"));
        when(projectService.reorderProjects(order)).thenReturn(Mono.empty());

        client.put().uri("/api/v1/tms/projects/reorder")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(order)
                .exchange().expectStatus().isNoContent();

        verify(projectService).reorderProjects(order);
    }

    private ProjectResponse projectResponse() {
        return new ProjectResponse(
                projectId,
                "Каталог",
                "Описание",
                "https://example.test/wiki",
                "CAT",
                TestCaseProject.ProjectStatus.ACTIVE,
                0,
                ACTOR_ID,
                OffsetDateTime.parse("2026-09-20T10:00:00Z"),
                OffsetDateTime.parse("2026-09-20T10:00:00Z"),
                0,
                0,
                0);
    }
}
