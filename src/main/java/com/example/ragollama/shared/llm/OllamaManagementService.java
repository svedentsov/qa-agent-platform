package com.example.ragollama.shared.llm;

import com.example.ragollama.shared.exception.ProcessingException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class OllamaManagementService {

    private final WebClient webClient;

    public OllamaManagementService(WebClient.Builder builder, @Value("${spring.ai.ollama.base-url}") String baseUrl) {
        this.webClient = builder.baseUrl(baseUrl).build();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OllamaModelList(List<ModelInfo> models) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelInfo(
            String name,
            String model,
            @JsonProperty("modified_at") String modifiedAt,
            long size,
            String digest,
            Details details
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Details(
            @JsonProperty("parent_model") String parentModel,
            String format,
            String family,
            List<String> families,
            @JsonProperty("parameter_size") String parameterSize,
            @JsonProperty("quantization_level") String quantizationLevel
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelDetailsResponse(
            String license,
            String modelfile,
            String parameters,
            String template,
            Map<String, Object> details
    ) {}

    public Mono<List<ModelInfo>> listModels() {
        return webClient.get().uri("/api/tags")
                .retrieve()
                .bodyToMono(OllamaModelList.class)
                .map(OllamaModelList::models)
                .doOnError(e -> log.error("Ошибка при получении списка моделей из Ollama", e));
    }

    public Mono<ModelDetailsResponse> showModel(String name) {
        return webClient.post().uri("/api/show")
                .bodyValue(Map.of("name", name))
                .retrieve()
                .bodyToMono(ModelDetailsResponse.class)
                .doOnError(e -> log.error("Ошибка при получении деталей модели {}", name, e));
    }

    public Mono<Void> deleteModel(String name) {
        return webClient.method(HttpMethod.DELETE)
                .uri("/api/delete")
                .bodyValue(Map.of("name", name))
                .retrieve()
                .toBodilessEntity()
                .then();
    }

    public Flux<String> pullModel(String name) {
        return webClient.post().uri("/api/pull")
                .bodyValue(Map.of("name", name, "stream", true)) // Включаем стриминг
                .retrieve()
                .bodyToFlux(String.class); // Ollama шлет JSON-строки в потоке
    }
}
