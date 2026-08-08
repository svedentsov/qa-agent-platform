package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader.ModelManifest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;

/**
 * Prompt-free verification of the actual local Ollama embedding manifest.
 */
@Component
public final class OllamaPushSemanticEmbeddingRuntimeVerifier {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(15);

    private final LocalModelManifestReader manifests;
    private final PushSemanticClusteringProperties properties;
    private final Duration probeTimeout;

    @Autowired
    public OllamaPushSemanticEmbeddingRuntimeVerifier(
            LocalModelManifestReader manifests,
            PushSemanticClusteringProperties properties
    ) {
        this(manifests, properties, PROBE_TIMEOUT);
    }

    OllamaPushSemanticEmbeddingRuntimeVerifier(
            LocalModelManifestReader manifests,
            PushSemanticClusteringProperties properties,
            Duration probeTimeout
    ) {
        this.manifests = Objects.requireNonNull(manifests, "manifests");
        this.properties = Objects.requireNonNull(
                properties,
                "properties"
        );
        this.probeTimeout = Objects.requireNonNull(
                probeTimeout,
                "probeTimeout"
        );
        if (probeTimeout.isZero() || probeTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "probeTimeout must be positive"
            );
        }
    }

    public Mono<Void> verify(RuntimeProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return Mono.defer(manifests::readLocalModels)
                .timeout(probeTimeout)
                .onErrorMap(unavailable -> new IllegalStateException(
                        "SEMANTIC_EMBEDDING_RUNTIME_UNAVAILABLE",
                        unavailable
                ))
                .flatMap(models -> {
                    String configuredName =
                            properties.getEmbeddingModelName();
                    ModelManifest model = models == null
                            ? null
                            : models.stream()
                            .filter(candidate -> matches(
                                    configuredName,
                                    candidate
                            ))
                            .findFirst()
                            .orElse(null);
                    if (model == null
                            || !profile.embeddingModelDigest().equals(
                            canonicalDigest(model.digest())
                    )) {
                        return Mono.error(new IllegalStateException(
                                "SEMANTIC_EMBEDDING_RUNTIME_MISMATCH"
                        ));
                    }
                    return Mono.empty();
                });
    }

    private static boolean matches(
            String expected,
            ModelManifest model
    ) {
        if (expected == null || expected.isBlank() || model == null) {
            return false;
        }
        String requested = expected.trim();
        return sameModel(requested, model.name())
                || sameModel(requested, model.alias());
    }

    private static boolean sameModel(String expected, String actual) {
        if (actual == null || actual.isBlank()) {
            return false;
        }
        String normalizedActual = actual.trim();
        return expected.equals(normalizedActual)
                || expected.equals(withoutLatest(normalizedActual))
                || withoutLatest(expected).equals(normalizedActual);
    }

    private static String withoutLatest(String value) {
        return value.endsWith(":latest")
                ? value.substring(0, value.length() - ":latest".length())
                : value;
    }

    private static String canonicalDigest(String value) {
        if (value == null) {
            return "";
        }
        String digest = value.startsWith("sha256:")
                ? value.substring("sha256:".length())
                : value;
        return digest.matches("[0-9a-f]{64}") ? digest : "";
    }
}
