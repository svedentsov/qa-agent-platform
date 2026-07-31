package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticEmbeddingPort;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Local Ollama embedding adapter with fail-closed capability pinning.
 */
@Component
public final class OllamaPushSemanticEmbeddingAdapter
        implements PushSemanticEmbeddingPort {

    private final EmbeddingModel embeddingModel;
    private final PushSemanticClusteringProperties properties;
    private final OllamaPushSemanticEmbeddingRuntimeVerifier runtimeVerifier;
    private final String providerEmbeddingModelName;

    public OllamaPushSemanticEmbeddingAdapter(
            EmbeddingModel embeddingModel,
            PushSemanticClusteringProperties properties,
            OllamaPushSemanticEmbeddingRuntimeVerifier runtimeVerifier,
            @Value("${spring.ai.ollama.embedding.options.model:}")
            String providerEmbeddingModelName
    ) {
        this.embeddingModel = Objects.requireNonNull(
                embeddingModel,
                "embeddingModel"
        );
        this.properties = Objects.requireNonNull(
                properties,
                "properties"
        );
        this.runtimeVerifier = Objects.requireNonNull(
                runtimeVerifier,
                "runtimeVerifier"
        );
        this.providerEmbeddingModelName = Objects.requireNonNull(
                providerEmbeddingModelName,
                "providerEmbeddingModelName"
        ).trim();
    }

    @Override
    public Mono<Void> verifyRuntime(RuntimeProfile profile) {
        return Mono.defer(() -> {
            verifyCapability(profile);
            return runtimeVerifier.verify(profile);
        });
    }

    @Override
    public List<EmbeddedContent> embed(
            RuntimeProfile profile,
            List<EmbeddingInput> inputs
    ) {
        Objects.requireNonNull(profile, "profile");
        inputs = List.copyOf(inputs);
        if (inputs.isEmpty()
                || inputs.size() > profile.embeddingBatchSize()) {
            throw new IllegalArgumentException(
                    "semantic embedding batch is out of bounds"
            );
        }
        verifyCapability(profile);
        Set<String> hashes = new HashSet<>();
        for (EmbeddingInput input : inputs) {
            if (!hashes.add(input.contentHash())) {
                throw new IllegalArgumentException(
                        "semantic embedding batch contains duplicate content"
                );
            }
        }

        List<String> texts = inputs.stream()
                .map(EmbeddingInput::normalizedContent)
                .toList();
        List<float[]> vectors = List.copyOf(embeddingModel.embed(texts));
        if (vectors.size() != inputs.size()) {
            throw new IllegalStateException(
                    "semantic embedding response coverage mismatch"
            );
        }
        List<EmbeddedContent> result = new ArrayList<>(inputs.size());
        for (int index = 0; index < inputs.size(); index++) {
            result.add(new EmbeddedContent(
                    inputs.get(index).contentHash(),
                    l2Normalize(vectors.get(index))
            ));
        }
        return List.copyOf(result);
    }

    private static float[] l2Normalize(float[] vector) {
        if (vector == null
                || vector.length
                != PushSemanticClusteringContracts.EMBEDDING_DIMENSIONS) {
            throw new IllegalArgumentException(
                    "semantic embedding dimensions mismatch"
            );
        }
        double magnitude = 0.0;
        for (float component : vector) {
            if (!Float.isFinite(component)) {
                throw new IllegalArgumentException(
                        "semantic embedding contains non-finite values"
                );
            }
            magnitude = Math.hypot(magnitude, component);
        }
        if (magnitude == 0.0) {
            throw new IllegalArgumentException(
                    "semantic embedding must have a non-zero norm"
            );
        }
        float[] normalized = new float[vector.length];
        for (int index = 0; index < vector.length; index++) {
            normalized[index] = (float) (vector[index] / magnitude);
        }
        return normalized;
    }

    private void verifyCapability(RuntimeProfile profile) {
        var analyzer = profile.analyzerProfile();
        if (!analyzer.embeddingVersion().equals(
                properties.getEmbeddingVersion()
        )
                || !profile.embeddingModelDigest().equals(
                properties.getEmbeddingModelDigest()
        )
                || !profile.normalizationVersion().equals(
                properties.getNormalizationVersion()
        )
                || profile.dimensions() != properties.getDimensions()
                || !sameModel(
                properties.getEmbeddingModelName(),
                providerEmbeddingModelName
        )) {
            throw new IllegalStateException(
                    "SEMANTIC_EMBEDDING_CAPABILITY_MISMATCH"
            );
        }
    }

    private static boolean sameModel(String expected, String actual) {
        if (expected == null || expected.isBlank()
                || actual == null || actual.isBlank()) {
            return false;
        }
        String normalizedExpected = withoutLatest(expected.trim());
        String normalizedActual = withoutLatest(actual.trim());
        return normalizedExpected.equals(normalizedActual);
    }

    private static String withoutLatest(String value) {
        return value.endsWith(":latest")
                ? value.substring(0, value.length() - ":latest".length())
                : value;
    }
}
