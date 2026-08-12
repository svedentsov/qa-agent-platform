package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService.ApiVersion.V1;

/**
 * Prevents an unsupported audit payload from reaching a V1 controller.
 */
@Component
@ConditionalOnBean(PushAuditTransportVersionService.class)
@Order(3)
public final class PushAuditApiVersionWebFilter implements WebFilter {

    public static final String PROBLEM_TYPE = "urn:qa-agent-platform:push-quality:upgrade-required";
    private static final String UUID_PATH =
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{12}";
    private static final String V1_RUN_SURFACE =
        "(?:"
            + ""
            + "|/(?:preview|source|start|cancel|retry|rescore|"
            + "score-explanation|dashboard)"
            + "|/export(?:/summary)?"
            + "|/exports(?:/" + UUID_PATH + "(?:/download)?)?"
            + "|/rows(?:/" + UUID_PATH
            + "(?:/corrected-runs"
            + "|/evaluations(?:/" + UUID_PATH
            + "(?:/(?:retry|review)"
            + "|/semantic-attempts/" + UUID_PATH + "/exchange"
            + ")?"
            + ")?"
            + ")?"
            + ")?"
            + ")";
    private static final Pattern V1_RUN = Pattern.compile(
        "^/api/v1/push-evaluations/"
            + "(" + UUID_PATH + ")"
            + V1_RUN_SURFACE
            + "$"
    );
    private static final Pattern V1_COMPARE = Pattern.compile(
        "^/api/v1/projects/"
            + "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
            + "[0-9a-fA-F]{12}/push-evaluations/compare$"
    );

    private final PushAuditTransportVersionService versions;
    private final ObjectMapper objectMapper;

    public PushAuditApiVersionWebFilter(
        PushAuditTransportVersionService versions,
        ObjectMapper objectMapper
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
        this.objectMapper = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
    }

    @Override
    public Mono<Void> filter(
        ServerWebExchange exchange,
        WebFilterChain chain
    ) {
        Matcher matcher = V1_RUN.matcher(
            exchange.getRequest().getPath().value()
        );
        if (matcher.matches()) {
            return guarded(
                exchange,
                chain,
                versions.requireRun(
                    UUID.fromString(matcher.group(1)),
                    V1
                )
            );
        }
        if (V1_COMPARE.matcher(
            exchange.getRequest().getPath().value()
        ).matches()) {
            UUID baseline = queryUuid(exchange, "baselineRunId");
            UUID candidate = queryUuid(exchange, "candidateRunId");
            if (baseline != null && candidate != null) {
                return guarded(
                    exchange,
                    chain,
                    versions.requireRun(baseline, V1)
                        .then(Mono.defer(() ->
                            versions.requireRun(candidate, V1)
                        ))
                );
            }
        }
        return chain.filter(exchange);
    }

    private Mono<Void> guarded(
        ServerWebExchange exchange,
        WebFilterChain chain,
        Mono<Void> boundary
    ) {
        return boundary
            .then(Mono.defer(() -> chain.filter(exchange)))
            .onErrorResume(
                PushAuditApiVersionWebFilter::upgradeRequired,
                ignored -> writeUpgradeRequired(exchange)
            );
    }

    private Mono<Void> writeUpgradeRequired(ServerWebExchange exchange) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.CONFLICT);
        response.getHeaders().setContentType(
            MediaType.APPLICATION_PROBLEM_JSON
        );
        response.getHeaders().setCacheControl(CacheControl.noStore());
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", URI.create(PROBLEM_TYPE));
        problem.put("title", "API upgrade required");
        problem.put("status", HttpStatus.CONFLICT.value());
        problem.put(
            "detail",
            "This audit cannot be served by the canonical V1 API."
        );
        problem.put("instance", exchange.getRequest().getURI().getPath());
        problem.put("code", "UPGRADE_REQUIRED");
        problem.put("timestamp", Instant.now());
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(problem);
            return response.writeWith(Mono.just(
                response.bufferFactory().wrap(bytes)
            ));
        } catch (JsonProcessingException error) {
            return Mono.error(error);
        }
    }

    private static boolean upgradeRequired(Throwable error) {
        return error instanceof PushQualityFailure failure
            && failure.kind() == PushQualityFailure.FailureKind.CONFLICT
            && "UPGRADE_REQUIRED".equals(failure.getMessage());
    }

    private static UUID queryUuid(
        ServerWebExchange exchange,
        String name
    ) {
        String value = exchange.getRequest().getQueryParams().getFirst(name);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
