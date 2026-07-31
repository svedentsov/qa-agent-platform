package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application
        .PushSemanticRuntimeCapabilityPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads only version, tag and model metadata. No prompt or content is accepted.
 */
@Component
public final class HttpPushSemanticRuntimeCapabilityAdapter
        implements PushSemanticRuntimeCapabilityPort {

    private final WebClient client;

    @Autowired
    public HttpPushSemanticRuntimeCapabilityAdapter(
            @Value("${spring.ai.ollama.base-url}") String baseUrl
    ) {
        this(WebClient.builder().baseUrl(baseUrl).build());
    }

    HttpPushSemanticRuntimeCapabilityAdapter(WebClient client) {
        this.client = client;
    }

    @Override
    public Mono<RuntimeFacts> inspect(String modelName) {
        if (modelName == null || modelName.isBlank()) {
            return Mono.error(new IllegalArgumentException(
                    "modelName must not be blank"
            ));
        }
        String requestedModel = modelName.trim();
        Mono<JsonNode> version = client.get()
                .uri("/api/version")
                .retrieve()
                .bodyToMono(JsonNode.class);
        Mono<JsonNode> tags = client.get()
                .uri("/api/tags")
                .retrieve()
                .bodyToMono(JsonNode.class);
        Mono<JsonNode> show = client.post()
                .uri("/api/show")
                .bodyValue(Map.of(
                        "model", requestedModel,
                        "verbose", false
                ))
                .retrieve()
                .bodyToMono(JsonNode.class);

        return Mono.zip(version, tags, show)
                .map(tuple -> facts(
                        requestedModel,
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3()
                ))
                .onErrorMap(error -> new IllegalStateException(
                        "Ollama capability probe failed",
                        error
                ));
    }

    private static RuntimeFacts facts(
            String requestedModel,
            JsonNode version,
            JsonNode tags,
            JsonNode show
    ) {
        JsonNode model = findModel(tags.path("models"), requestedModel);
        JsonNode details = show.path("details").isObject()
                ? show.path("details")
                : model.path("details");
        return new RuntimeFacts(
                text(version, "version"),
                modelName(model),
                canonicalDigest(text(model, "digest")),
                text(details, "family"),
                text(details, "parameter_size"),
                text(details, "quantization_level"),
                nativeContext(show.path("model_info")),
                capabilities(show.path("capabilities"))
        );
    }

    private static JsonNode findModel(
            JsonNode models,
            String requestedModel
    ) {
        if (!models.isArray()) {
            throw new IllegalArgumentException(
                    "Ollama tag response is invalid"
            );
        }
        for (JsonNode model : models) {
            if (requestedModel.equals(model.path("name").asText())
                    || requestedModel.equals(
                    model.path("model").asText()
            )) {
                return model;
            }
        }
        throw new IllegalArgumentException(
                "Pinned Ollama model is unavailable"
        );
    }

    private static String modelName(JsonNode model) {
        String name = model.path("name").asText();
        return name.isBlank() ? text(model, "model") : name;
    }

    private static int nativeContext(JsonNode modelInfo) {
        if (!modelInfo.isObject()) {
            throw new IllegalArgumentException(
                    "Ollama model info is invalid"
            );
        }
        for (var property : modelInfo.properties()) {
            if (property.getKey().toLowerCase(Locale.ROOT)
                    .endsWith(".context_length")
                    && property.getValue().canConvertToInt()
                    && property.getValue().asInt() > 0) {
                return property.getValue().asInt();
            }
        }
        throw new IllegalArgumentException(
                "Ollama native context is unavailable"
        );
    }

    private static Set<String> capabilities(JsonNode values) {
        if (!values.isArray()) {
            throw new IllegalArgumentException(
                    "Ollama capabilities are invalid"
            );
        }
        LinkedHashSet<String> capabilities = new LinkedHashSet<>();
        for (JsonNode value : values) {
            if (!value.isTextual() || value.asText().isBlank()) {
                throw new IllegalArgumentException(
                        "Ollama capability is invalid"
                );
            }
            capabilities.add(
                    value.asText().trim().toLowerCase(Locale.ROOT)
            );
        }
        return Set.copyOf(capabilities);
    }

    private static String text(JsonNode object, String field) {
        JsonNode value = object.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException(
                    "Ollama field is invalid: " + field
            );
        }
        return value.asText().trim();
    }

    private static String canonicalDigest(String digest) {
        return digest.matches("[0-9a-f]{64}")
                ? "sha256:" + digest
                : digest;
    }
}
