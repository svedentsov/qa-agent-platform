package com.example.ragollama.agent.ci.tool;

import com.example.ragollama.agent.config.CiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class CiApiClient {

    private final WebClient.Builder webClientBuilder;
    private final CiProperties ciProperties;

    public Mono<String> triggerJob(String jobName, Map<String, Object> parameters) {
        WebClient client = webClientBuilder
                .baseUrl(ciProperties.baseUrl())
                .defaultHeaders(headers -> headers.setBasicAuth(ciProperties.username(), ciProperties.apiToken()))
                .build();

        String uri = String.format("/job/%s/buildWithParameters", jobName);

        log.info("Отправка запроса в CI-систему: POST {}", uri);
        return client.post()
                .uri(uri, uriBuilder -> {
                    parameters.forEach(uriBuilder::queryParam);
                    return uriBuilder.build();
                })
                .retrieve()
                .toBodilessEntity()
                .map(response -> "Задача запущена. Статус: " + response.getStatusCode());
    }
}
