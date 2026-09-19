package com.svedentsov.qa.projects.api;

import com.svedentsov.qa.projects.application.ProjectCatalogService;
import com.svedentsov.qa.projects.application.ProjectNameConflictException;
import com.svedentsov.qa.projects.application.ProjectVersionConflictException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** HTTP codec/validation contracts; synthetic project metadata stays in memory. */
class ProjectCatalogHttpContractTest {
    private final ProjectCatalogService service = mock(ProjectCatalogService.class);
    private final UUID projectId = UUID.randomUUID();
    private WebTestClient client;

    @BeforeEach
    void bindController() {
        client = WebTestClient.bindToController(new ProjectCatalogController(service))
                .controllerAdvice(new ProjectApiExceptionHandler())
                .build();
    }

    @Test
    void missingExpectedVersionIsRejectedBeforeCallingApplication() {
        client.patch().uri("/api/v1/projects/{id}", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"description\":null}")
                .exchange().expectStatus().isBadRequest()
                .expectBody().jsonPath("$.code").isEqualTo("PROJECT_VALIDATION_FAILED")
                .jsonPath("$.fields.expectedUpdatedAt").exists();
        verifyNoInteractions(service);
    }

    @Test
    void explicitNullAndOmittedFieldRemainDifferentAcrossHttpBinding() {
        when(service.patch(eq(projectId), any())).thenReturn(Mono.empty());
        client.patch().uri("/api/v1/projects/{id}", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"expectedUpdatedAt\":\"2026-09-19T09:00:00Z\",\"description\":null}")
                .exchange().expectStatus().isOk();
        var request = ArgumentCaptor.forClass(ProjectPatchRequest.class);
        verify(service).patch(eq(projectId), request.capture());
        assertThat(request.getValue().expectedUpdatedAt())
                .isEqualTo(OffsetDateTime.parse("2026-09-19T09:00:00Z"));
        assertThat(request.getValue().hasDescription()).isTrue();
        assertThat(request.getValue().description()).isNull();
        assertThat(request.getValue().hasName()).isFalse();
        assertThat(request.getValue().hasConfluenceUrl()).isFalse();
        assertThat(request.getValue().hasJiraProjectKey()).isFalse();
    }

    @Test
    void staleVersionHasStableConflictCodeAtHttpBoundary() {
        when(service.patch(eq(projectId), any()))
                .thenReturn(Mono.error(new ProjectVersionConflictException()));
        client.patch().uri("/api/v1/projects/{id}", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"expectedUpdatedAt\":\"2026-09-19T09:00:00Z\",\"description\":null}")
                .exchange().expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("PROJECT_VERSION_CONFLICT")
                .jsonPath("$.status").isEqualTo(409);
    }

    @Test
    void normalizedNameConflictHasStableConflictCodeAtHttpBoundary() {
        when(service.patch(eq(projectId), any()))
                .thenReturn(Mono.error(new ProjectNameConflictException()));
        client.patch().uri("/api/v1/projects/{id}", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"expectedUpdatedAt\":\"2026-09-19T09:00:00Z\",\"name\":\"Проект\"}")
                .exchange().expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("PROJECT_NAME_CONFLICT")
                .jsonPath("$.status").isEqualTo(409)
                .jsonPath("$.detail").isEqualTo("Проект с таким названием уже существует");
    }

    @Test
    void inaccessibleResourceDoesNotExposeInternalExceptionMessage() {
        when(service.get(projectId)).thenReturn(Mono.error(new NotFoundException("internal_scope_reason")));
        client.get().uri("/api/v1/projects/{id}", projectId)
                .exchange().expectStatus().isNotFound()
                .expectBody().jsonPath("$.code").isEqualTo("PROJECT_NOT_FOUND")
                .jsonPath("$.detail").isEqualTo("Проект не найден");
    }
}
