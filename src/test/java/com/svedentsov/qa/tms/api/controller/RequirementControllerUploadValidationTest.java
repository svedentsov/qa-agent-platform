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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import reactor.core.publisher.Mono;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequirementControllerUploadValidationTest {

    @Mock
    private RequirementService requirementService;

    @Mock
    private RequirementMatchingTaskService taskService;

    @Mock
    private FileManagerProperties fileManagerProperties;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        lenient().when(fileManagerProperties.getAllowedMimeTypes()).thenReturn(List.of("text/plain", "application/pdf"));
        lenient().when(fileManagerProperties.getMaxFileSizeMb()).thenReturn(1);

        RequirementController controller = new RequirementController(requirementService, taskService, fileManagerProperties);
        webTestClient = WebTestClient.bindToController(controller, new AgentExceptionHandler())
                .configureClient()
                .baseUrl("/api/v1/tms/requirements")
                .build();
    }

    @Test
    void shouldRejectFileUploadWithInvalidProjectId() {
        MultiValueMap<String, HttpEntity<?>> multipart = buildMultipartPayload(
                "not-a-uuid",
                null,
                "text/plain"
        );

        webTestClient.post()
                .uri("/extract/file")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(multipart))
                .exchange()
                .expectStatus().isBadRequest();

        verify(requirementService, never()).extractRequirements(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void shouldRejectFileUploadWithInvalidSourceId() {
        MultiValueMap<String, HttpEntity<?>> multipart = buildMultipartPayload(
                UUID.randomUUID().toString(),
                "not-a-uuid",
                "text/plain"
        );

        webTestClient.post()
                .uri("/extract/file")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(multipart))
                .exchange()
                .expectStatus().isBadRequest();

        verify(requirementService, never()).extractRequirements(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void shouldAcceptBlankSourceIdAsOptionalAndDelegateToService() {
        UUID projectId = UUID.randomUUID();
        AgentResult agentResult = AgentResult.success("requirement-extraction", Map.of(
                "requestId", UUID.randomUUID().toString(),
                "extractedAt", Instant.now().toString()
        ));
        when(requirementService.extractRequirements(
                any(),
                anyString(),
                any(),
                any(Requirement.SourceType.class),
                any(),
                anyString(),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Mono.just(agentResult));

        MultiValueMap<String, HttpEntity<?>> multipart = buildMultipartPayload(
                projectId.toString(),
                "   ",
                "text/plain"
        );

        webTestClient.post()
                .uri("/extract/file")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(multipart))
                .exchange()
                .expectStatus().isOk();

        verify(requirementService).extractRequirements(
                eq(projectId),
                anyString(),
                anyString(),
                eq(Requirement.SourceType.FILE),
                isNull(),
                anyString(),
                isNull(),
                eq("BALANCED"),
                isNull(),
                isNull(),
                isNull()
        );
    }

    private static MultiValueMap<String, HttpEntity<?>> buildMultipartPayload(
            String projectId,
            String sourceId,
            String contentType
    ) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", new ByteArrayResource("some content".getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public String getFilename() {
                        return "requirements.txt";
                    }
                })
                .filename("requirements.txt")
                .contentType(MediaType.parseMediaType(contentType));
        builder.part("projectId", projectId);
        if (sourceId != null) {
            builder.part("sourceId", sourceId);
        }
        return builder.build();
    }
}
