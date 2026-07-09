package com.svedentsov.qa.agent.ci.tool;

import com.svedentsov.qa.agent.config.CiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class CiApiClient {

    private static final String LOCAL_OUTBOX_SOURCE = "local-outbox";

    private final WebClient.Builder webClientBuilder;
    private final CiProperties ciProperties;

    public Mono<String> triggerJob(String jobName, Map<String, Object> parameters) {
        if (usesLocalTrigger()) {
            return Mono.just(localOutboxJob(jobName, parameters));
        }

        WebClient client = webClientBuilder
                .baseUrl(ciProperties.baseUrl())
                .defaultHeaders(headers -> headers.setBasicAuth(ciProperties.username(), ciProperties.apiToken()))
                .build();

        String uri = String.format("/job/%s/buildWithParameters", jobName);

        log.info("Sending request to CI system: POST {}", uri);
        return client.post()
                .uri(uri, uriBuilder -> {
                    safeParameters(parameters).forEach(uriBuilder::queryParam);
                    return uriBuilder.build();
                })
                .retrieve()
                .toBodilessEntity()
                .map(response -> "CI job queued: source=ci-api, jobName=%s, status=%s"
                        .formatted(jobName, response.getStatusCode()));
    }

    public String resolveJobSource() {
        return usesLocalTrigger() ? LOCAL_OUTBOX_SOURCE : "ci-api";
    }

    private boolean usesLocalTrigger() {
        return ciProperties == null
                || ciProperties.baseUrl() == null
                || ciProperties.baseUrl().isBlank()
                || ciProperties.baseUrl().contains("your-jenkins-instance")
                || ciProperties.apiToken() == null
                || ciProperties.apiToken().isBlank();
    }

    private String localOutboxJob(String jobName, Map<String, Object> parameters) {
        String safeJobName = jobName == null || jobName.isBlank() ? "deploy-rollback" : jobName.trim();
        Map<String, Object> safeParameters = safeParameters(parameters);
        int suffix = Math.floorMod(Objects.hash(safeJobName, safeParameters), 900000) + 100000;
        return "Local CI job queued: source=%s, jobName=%s, runId=local-ci-%s, parameters=%s"
                .formatted(LOCAL_OUTBOX_SOURCE, safeJobName, Integer.toHexString(suffix), safeParameters);
    }

    private Map<String, Object> safeParameters(Map<String, Object> parameters) {
        return parameters == null ? Map.of() : parameters;
    }
}
