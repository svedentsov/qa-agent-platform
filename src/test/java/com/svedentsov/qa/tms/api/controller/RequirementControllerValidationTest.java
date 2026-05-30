package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.agent.api.controller.AgentExceptionHandler;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementMatchingTaskService;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementService;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.MultiValueMap;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequirementControllerValidationTest {

    private static final long ONE_MB = 1024L * 1024L;

    @Mock
    private RequirementService requirementService;

    @Mock
    private RequirementMatchingTaskService taskService;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        FileManagerProperties fileManagerProperties = new FileManagerProperties();
        fileManagerProperties.setUploadDir("uploads");
        fileManagerProperties.setProjectRootDir(".");
        fileManagerProperties.setMaxFileSizeMb(1);
        fileManagerProperties.setAllowedMimeTypes(List.of("text/plain"));

        RequirementController controller = new RequirementController(requirementService, taskService, fileManagerProperties);
        webTestClient = WebTestClient.bindToController(controller)
                .controllerAdvice(new AgentExceptionHandler())
                .build();
    }

    @Test
    void shouldReturnBadRequestForInvalidProjectIdPathVariable() {
        webTestClient.get()
                .uri("/api/v1/tms/requirements/project/not-a-uuid")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldRejectUnsupportedMimeTypeUpload() {
        MultiValueMap<String, ?> form = multipart("11111111-1111-1111-1111-111111111111", "requirements.txt",
                MediaType.IMAGE_PNG, "hello".getBytes(StandardCharsets.UTF_8));

        webTestClient.post()
                .uri("/api/v1/tms/requirements/extract/file")
                .body(org.springframework.web.reactive.function.BodyInserters.fromMultipartData(form))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldRejectEmptyUploadedFile() {
        MultiValueMap<String, ?> form = multipart("22222222-2222-2222-2222-222222222222", "requirements.txt",
                MediaType.TEXT_PLAIN, new byte[0]);

        webTestClient.post()
                .uri("/api/v1/tms/requirements/extract/file")
                .body(org.springframework.web.reactive.function.BodyInserters.fromMultipartData(form))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldRejectTooLargeUploadedFile() {
        byte[] huge = new byte[(int) ONE_MB + 1];
        MultiValueMap<String, ?> form = multipart("33333333-3333-3333-3333-333333333333", "requirements.txt",
                MediaType.TEXT_PLAIN, huge);

        webTestClient.post()
                .uri("/api/v1/tms/requirements/extract/file")
                .body(org.springframework.web.reactive.function.BodyInserters.fromMultipartData(form))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }

    @Test
    void shouldProcessValidFileUpload() {
        AgentResult expected = AgentResult.success(Map.of("result", "ok"));
        when(requirementService.extractRequirements(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        )).thenReturn(Mono.just(expected));

        MultiValueMap<String, ?> form = multipart("44444444-4444-4444-4444-444444444444", "requirements.txt",
                MediaType.TEXT_PLAIN, "Requirement line".getBytes(StandardCharsets.UTF_8));

        webTestClient.post()
                .uri("/api/v1/tms/requirements/extract/file")
                .body(org.springframework.web.reactive.function.BodyInserters.fromMultipartData(form))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("SUCCESS");
        verify(requirementService).extractRequirements(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        );
    }

    private MultiValueMap<String, ?> multipart(String projectId, String filename, MediaType contentType, byte[] content) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("projectId", projectId);
        builder.part("file", fileResource(filename, content))
                .filename(filename)
                .contentType(contentType);
        return builder.build();
    }

    private ByteArrayResource fileResource(String filename, byte[] content) {
        return new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
    }
}
