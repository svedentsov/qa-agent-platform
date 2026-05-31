package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.tms.agent.api.controller.AgentExceptionHandler;
import com.svedentsov.qa.tms.application.service.TestRunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;

@ExtendWith(MockitoExtension.class)
class TestRunControllerValidationTest {

    @Mock
    private TestRunService runService;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        TestRunController controller = new TestRunController(runService);
        webTestClient = WebTestClient.bindToController(controller)
                .controllerAdvice(new AgentExceptionHandler())
                .build();
    }

    @Test
    void shouldRejectExecuteTestWithNullStatus() {
        UUID runId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();

        webTestClient.post()
                .uri("/api/v1/tms/runs/{runId}/test-cases/{testCaseId}/execute", runId, testCaseId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "status": null,
                          "actualResult": "passed",
                          "comments": "manual check"
                        }
                        """)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.agentName").isEqualTo("validation-error");
    }
}
