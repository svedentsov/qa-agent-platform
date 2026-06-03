package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.tms.agent.api.controller.AgentExceptionHandler;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.application.service.TraceabilityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;

@ExtendWith(MockitoExtension.class)
class TraceabilityControllerValidationTest {

    @Mock
    private TraceabilityService traceabilityService;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        TraceabilityController controller = new TraceabilityController(traceabilityService, securityContextAccessor);
        webTestClient = WebTestClient.bindToController(controller)
                .controllerAdvice(new AgentExceptionHandler())
                .build();
    }

    @Test
    void shouldRejectUpdateLinkConfidenceWithoutConfidence() {
        UUID linkId = UUID.randomUUID();

        webTestClient.patch()
                .uri("/api/v1/tms/traceability/links/{linkId}/confidence", linkId)
                .contentType(MediaType.TEXT_PLAIN)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }
}
