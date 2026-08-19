package com.svedentsov.qa.shared.exception;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.metrics.MetricService;
import com.svedentsov.qa.shared.task.BusySessionException;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.UUID;

class GlobalExceptionHandlerErrorContractTest {

    @Test
    void jsonSerializationFailureIsNotMistakenForClientDisconnect() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules()
                .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(MetricService.class), objectMapper);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/push-evaluators").build()
        );
        JsonProcessingException serializationFailure = new JsonProcessingException("catalog serialization failed") {
        };

        StepVerifier.create(handler.handle(
                        exchange,
                        new IllegalStateException("response encoding failed", serializationFailure)))
                .verifyComplete();

        var body = objectMapper.readTree(exchange.getResponse().getBodyAsString().block());
        assertThat(exchange.getResponse().getStatusCode().value()).isEqualTo(500);
        assertThat(body.path("code").asText()).isEqualTo("INTERNAL_FAILURE");
        assertThat(body.path("diagnosticReference").asText()).startsWith("http-error-");
        assertThat(body.toString()).doesNotContain("catalog serialization failed", "response encoding failed");
    }

    @Test
    void busySessionReturnsStableConflictWithoutTaskIdentifiers() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules()
                .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(MetricService.class), objectMapper);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/orchestrator/stream").build()
        );
        UUID sessionId = UUID.randomUUID();
        UUID activeTaskId = UUID.randomUUID();

        StepVerifier.create(handler.handle(
                        exchange,
                        new BusySessionException(sessionId, activeTaskId, "REJECT")))
                .verifyComplete();

        var body = objectMapper.readTree(exchange.getResponse().getBodyAsString().block());
        assertThat(exchange.getResponse().getStatusCode().value()).isEqualTo(409);
        assertThat(body.path("code").asText()).isEqualTo("CONFLICT");
        assertThat(body.toString()).doesNotContain(sessionId.toString(), activeTaskId.toString());
    }

    @Test
    void unexpectedFailureReturnsStableRedactedProblemContract() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules()
                .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(MetricService.class), objectMapper);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/orchestrator/agent-runtime/diagnostics").build()
        );

        StepVerifier.create(handler.handle(exchange, new RuntimeException(
                        "token=secret-value path=C:\\private\\tenant-a"
                )))
                .verifyComplete();

        var body = objectMapper.readTree(exchange.getResponse().getBodyAsString().block());
        assertThat(body.path("code").asText()).isEqualTo("INTERNAL_FAILURE");
        assertThat(body.path("category").asText()).isEqualTo("internal");
        assertThat(body.path("retryable").asBoolean()).isFalse();
        assertThat(body.path("diagnosticReference").asText()).startsWith("http-error-");
        assertThat(body.toString()).doesNotContain("secret-value", "private", "tenant-a");
    }

    @Test
    void pushQualityFailureReturnsStableRfc7807CodeAndCorrelationId()
            throws Exception {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules()
                .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(
                mock(MetricService.class), objectMapper
        );
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post(
                                "/api/v1/projects/p/evaluator-quality"
                        )
                        .header("X-Correlation-Id", "eqd-contract-42")
                        .build()
        );
        PushQualityFailure failure = new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "INVALID_EVALUATOR_QUALITY_POLICY: sensitive-push-content"
        );

        StepVerifier.create(handler.handle(
                        exchange,
                        new ResponseStatusException(
                                HttpStatus.UNPROCESSABLE_ENTITY,
                                failure.code(),
                                failure
                        )
                ))
                .verifyComplete();

        var body = objectMapper.readTree(
                exchange.getResponse().getBodyAsString().block()
        );
        assertThat(exchange.getResponse().getStatusCode().value())
                .isEqualTo(422);
        assertThat(exchange.getResponse().getHeaders().getContentType())
                .hasToString("application/problem+json");
        assertThat(body.path("code").asText())
                .isEqualTo("INVALID_EVALUATOR_QUALITY_POLICY");
        assertThat(body.path("correlationId").asText())
                .isEqualTo("eqd-contract-42");
        assertThat(body.toString()).doesNotContain("sensitive-push-content");
    }
}
