package com.svedentsov.qa.shared.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.svedentsov.qa.shared.exception.OllamaUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class OllamaManagementService implements LocalModelManifestReader {

    private final WebClient webClient;

    public OllamaManagementService(
            WebClient.Builder builder,
            @Value("${app.ollama.management-base-url:${spring.ai.ollama.base-url}}") String baseUrl) {
        this.webClient = builder.clone().baseUrl(baseUrl).build();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OllamaModelList(List<ModelInfo> models) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelInfo(
            String name,
            String model,
            @JsonProperty("modified_at") String modifiedAt,
            long size,
            String digest,
            Details details
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Details(
            @JsonProperty("parent_model") String parentModel,
            String format,
            String family,
            List<String> families,
            @JsonProperty("parameter_size") String parameterSize,
            @JsonProperty("quantization_level") String quantizationLevel
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelDetailsResponse(
            String license,
            String modelfile,
            String parameters,
            String template,
            Map<String, Object> details
    ) {
    }

    public Mono<List<ModelInfo>> listModels() {
        return webClient.get().uri("/api/tags")
                .retrieve()
                .bodyToMono(OllamaModelList.class)
                .map(OllamaModelList::models)
                .onErrorMap(WebClientRequestException.class, e -> {
                    log.error("Ollama сервис недоступен: {}", e.getMessage());
                    return new OllamaUnavailableException("Ollama сервис недоступен. Проверьте, что Ollama запущен на localhost:11434", e);
                });
    }

    @Override
    public Mono<List<ModelManifest>> readLocalModels() {
        return listModels().map(models -> models == null
                ? List.of()
                : models.stream()
                .map(model -> new ModelManifest(
                        model.name(),
                        model.model(),
                        model.digest()
                ))
                .toList());
    }

    public Mono<ModelDetailsResponse> showModel(String name) {
        return webClient.post().uri("/api/show")
                .bodyValue(Map.of("name", name))
                .retrieve()
                .bodyToMono(ModelDetailsResponse.class)
                .onErrorMap(WebClientRequestException.class, e -> {
                    log.error("Ollama сервис недоступен при получении деталей модели {}: {}", name, e.getMessage());
                    return new OllamaUnavailableException("Ollama сервис недоступен. Проверьте, что Ollama запущен на localhost:11434", e);
                });
    }

    public Mono<Void> deleteModel(String name) {
        return webClient.method(HttpMethod.DELETE)
                .uri("/api/delete")
                .bodyValue(Map.of("name", name))
                .retrieve()
                .toBodilessEntity()
                .then()
                .onErrorMap(WebClientRequestException.class, e -> {
                    log.error("Ollama сервис недоступен при удалении модели {}: {}", name, e.getMessage());
                    return new OllamaUnavailableException("Ollama сервис недоступен. Проверьте, что Ollama запущен на localhost:11434", e);
                });
    }

    public Flux<String> pullModel(String name) {
        return webClient.post().uri("/api/pull")
                .bodyValue(Map.of("name", name, "stream", true)) // Включаем стриминг
                .retrieve()
                .bodyToFlux(String.class) // Ollama шлет JSON-строки в потоке
                .onErrorMap(WebClientRequestException.class, e -> {
                    log.error("Ollama сервис недоступен при скачивании модели {}: {}", name, e.getMessage());
                    return new OllamaUnavailableException("Ollama сервис недоступен. Проверьте, что Ollama запущен на localhost:11434", e);
                });
    }
}
