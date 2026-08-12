package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService.ApiVersion.V1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushAuditApiVersionWebFilterTest {

    private static final UUID RUN_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROJECT_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000002"
    );
    private static final UUID BASELINE_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000003"
    );

    @Test
    void everyFrozenV1RunSurfaceFailsBeforeItsControllerPayload() {
        PushAuditTransportVersionService versions =
                mock(PushAuditTransportVersionService.class);
        WebFilterChain chain = mock(WebFilterChain.class);
        when(versions.requireRun(RUN_ID, V1)).thenReturn(Mono.error(
                new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,
                        "UPGRADE_REQUIRED"
                )
        ));
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PushAuditApiVersionWebFilter filter =
                new PushAuditApiVersionWebFilter(versions, mapper);
        List<String> suffixes = List.of(
                "",
                "/preview",
                "/source",
                "/cancel",
                "/retry",
                "/rescore",
                "/start",
                "/rows",
                "/rows/8c000000-0000-0000-0000-000000000001",
                "/rows/8c000000-0000-0000-0000-000000000001"
                        + "/corrected-runs",
                "/rows/8c000000-0000-0000-0000-000000000001"
                        + "/evaluations",
                "/rows/8c000000-0000-0000-0000-000000000001"
                        + "/evaluations/8e000000-0000-0000-0000-000000000001",
                "/rows/8c000000-0000-0000-0000-000000000001"
                        + "/evaluations/8e000000-0000-0000-0000-000000000001"
                        + "/retry",
                "/rows/8c000000-0000-0000-0000-000000000001"
                        + "/evaluations/8e000000-0000-0000-0000-000000000001"
                        + "/review",
                "/rows/8c000000-0000-0000-0000-000000000001"
                        + "/evaluations/8e000000-0000-0000-0000-000000000001"
                        + "/semantic-attempts/8f000000-0000-0000-0000-000000000001"
                        + "/exchange",
                "/score-explanation",
                "/export",
                "/export/summary",
                "/exports",
                "/exports/8d000000-0000-0000-0000-000000000001",
                "/exports/8d000000-0000-0000-0000-000000000001/download",
                "/dashboard"
        );

        for (String suffix : suffixes) {
            String path = "/api/v1/push-evaluations/" + RUN_ID + suffix;
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get(path).build()
            );

            filter.filter(exchange, chain).block();

            assertThat(exchange.getResponse().getStatusCode())
                    .isEqualTo(HttpStatus.CONFLICT);
            assertThat(exchange.getResponse().getHeaders().getContentType())
                    .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
            assertThat(exchange.getResponse().getHeaders().getFirst(
                    HttpHeaders.LINK
            )).isNull();
            assertThat(exchange.getResponse().getHeaders().getCacheControl())
                    .isEqualTo("no-store");
            JsonNode body = body(exchange, mapper);
            assertThat(body.path("code").asText()).isEqualTo(
                    "UPGRADE_REQUIRED"
            );
            assertThat(body.path("type").asText()).isEqualTo(
                    PushAuditApiVersionWebFilter.PROBLEM_TYPE
            );
            assertThat(body.path("status").asInt()).isEqualTo(409);
        }

        verify(chain, never()).filter(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void retiredAndUnknownRunSurfacesFallThroughToCanonicalRouting() {
        PushAuditTransportVersionService versions =
                mock(PushAuditTransportVersionService.class);
        WebFilterChain chain = mock(WebFilterChain.class);
        when(chain.filter(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Mono.empty());
        PushAuditApiVersionWebFilter filter =
                new PushAuditApiVersionWebFilter(
                        versions,
                        new ObjectMapper().findAndRegisterModules()
                );
        List<String> suffixes = List.of(
                "/export/structured-remediations",
                "/improvement-plan",
                "/unknown"
        );

        for (String suffix : suffixes) {
            String path = "/api/v1/push-evaluations/" + RUN_ID + suffix;
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get(path).build()
            );

            filter.filter(exchange, chain).block();

            assertThat(exchange.getResponse().getStatusCode()).isNull();
        }

        verify(chain, times(suffixes.size())).filter(
                org.mockito.ArgumentMatchers.any()
        );
        verify(versions, never()).requireRun(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void compareFailsWithTypedUpgradeWithoutLegacyAlternateLink() {
        PushAuditTransportVersionService versions =
                mock(PushAuditTransportVersionService.class);
        WebFilterChain chain = mock(WebFilterChain.class);
        when(versions.requireRun(BASELINE_ID, V1)).thenReturn(Mono.empty());
        when(versions.requireRun(RUN_ID, V1)).thenReturn(Mono.error(
                new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,
                        "UPGRADE_REQUIRED"
                )
        ));
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PushAuditApiVersionWebFilter filter =
                new PushAuditApiVersionWebFilter(versions, mapper);
        String path = "/api/v1/projects/" + PROJECT_ID
                + "/push-evaluations/compare";
        String query = "baselineRunId=" + BASELINE_ID
                + "&candidateRunId=" + RUN_ID;
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(path + "?" + query).build()
        );

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(exchange.getResponse().getHeaders().getFirst(
                HttpHeaders.LINK
        )).isNull();
        assertThat(body(exchange, mapper).path("code").asText())
                .isEqualTo("UPGRADE_REQUIRED");
        verify(chain, never()).filter(org.mockito.ArgumentMatchers.any());
    }

    private static JsonNode body(
            MockServerWebExchange exchange,
            ObjectMapper mapper
    ) {
        return DataBufferUtils.join(exchange.getResponse().getBody())
                .map(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    DataBufferUtils.release(buffer);
                    try {
                        return mapper.readTree(new String(
                                bytes,
                                StandardCharsets.UTF_8
                        ));
                    } catch (Exception error) {
                        throw new IllegalStateException(error);
                    }
                })
                .block();
    }
}
