package com.svedentsov.qa.shared.exception;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class GlobalExceptionHandlerPayloadTooLargeTest {

    @Test
    void returnsStableUserSafeProblemDetailWithHttp413() throws Exception {
        MetricService metricService = mock(MetricService.class);
        ObjectMapper objectMapper = new ObjectMapper()
                .findAndRegisterModules()
                .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(metricService, objectMapper);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/files").build()
        );

        StepVerifier.create(handler.handle(exchange, new PayloadTooLargeException(10 * 1024 * 1024L)))
                .verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(exchange.getResponse().getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        JsonNode body = objectMapper.readTree(exchange.getResponse().getBodyAsString().block());
        assertThat(body.path("status").asInt()).isEqualTo(413);
        assertThat(body.path("code").asText()).isEqualTo(PayloadTooLargeException.CODE);
        assertThat(body.path("title").asText()).isEqualTo("Файл слишком большой");
        assertThat(body.path("detail").asText())
                .isEqualTo("Размер файла превышает допустимый лимит.")
                .doesNotContain("uploads", "file:", "\\");
        assertThat(body.path("maxBytes").asLong()).isEqualTo(10 * 1024 * 1024L);
        verify(metricService).incrementApiError(413);
    }
}
