package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ClusteringProfile;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader.ModelManifest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OllamaPushSemanticEmbeddingRuntimeVerifierTest {

    private static final String EMBEDDING_DIGEST = "c".repeat(64);

    @Test
    void productionConstructorIsExplicitlyInjectable() throws Exception {
        var constructor = OllamaPushSemanticEmbeddingRuntimeVerifier.class
                .getDeclaredConstructor(
                        LocalModelManifestReader.class,
                        PushSemanticClusteringProperties.class
                );

        assertThat(constructor.isAnnotationPresent(Autowired.class)).isTrue();
    }

    @Test
    void acceptsOnlyTheActualPinnedLocalManifest() {
        LocalModelManifestReader manifests = mock(
                LocalModelManifestReader.class
        );
        when(manifests.readLocalModels()).thenReturn(Mono.just(List.of(
                model("mxbai-embed-large:latest", EMBEDDING_DIGEST)
        )));
        PushSemanticClusteringProperties properties = properties();
        OllamaPushSemanticEmbeddingRuntimeVerifier verifier =
                new OllamaPushSemanticEmbeddingRuntimeVerifier(
                        manifests,
                        properties
                );

        StepVerifier.create(verifier.verify(profile(EMBEDDING_DIGEST)))
                .expectComplete()
                .verify(Duration.ofSeconds(1));
    }

    @Test
    void rejectsAConfiguredDigestThatDoesNotMatchTheRuntime() {
        LocalModelManifestReader manifests = mock(
                LocalModelManifestReader.class
        );
        when(manifests.readLocalModels()).thenReturn(Mono.just(List.of(
                model("mxbai-embed-large", "d".repeat(64))
        )));
        OllamaPushSemanticEmbeddingRuntimeVerifier verifier =
                new OllamaPushSemanticEmbeddingRuntimeVerifier(
                        manifests,
                        properties()
                );

        StepVerifier.create(verifier.verify(profile(EMBEDDING_DIGEST)))
                .expectErrorMatches(error ->
                        error instanceof IllegalStateException
                                && "SEMANTIC_EMBEDDING_RUNTIME_MISMATCH"
                                .equals(error.getMessage()))
                .verify(Duration.ofSeconds(1));
    }

    @Test
    void convertsProbeFailuresToABoundedNonSensitiveCode() {
        LocalModelManifestReader manifests = mock(
                LocalModelManifestReader.class
        );
        when(manifests.readLocalModels()).thenReturn(Mono.error(
                new IllegalStateException("transport details")
        ));
        OllamaPushSemanticEmbeddingRuntimeVerifier verifier =
                new OllamaPushSemanticEmbeddingRuntimeVerifier(
                        manifests,
                        properties()
                );

        StepVerifier.create(verifier.verify(profile(EMBEDDING_DIGEST)))
                .expectErrorMatches(error ->
                        error instanceof IllegalStateException
                                && "SEMANTIC_EMBEDDING_RUNTIME_UNAVAILABLE"
                                .equals(error.getMessage())
                                && error.getCause()
                                instanceof IllegalStateException)
                .verify(Duration.ofSeconds(1));
    }

    @Test
    void boundsAProbeThatNeverProducesAManifest() {
        LocalModelManifestReader manifests = mock(
                LocalModelManifestReader.class
        );
        when(manifests.readLocalModels()).thenReturn(Mono.never());
        OllamaPushSemanticEmbeddingRuntimeVerifier verifier =
                new OllamaPushSemanticEmbeddingRuntimeVerifier(
                        manifests,
                        properties(),
                        Duration.ofMillis(25)
                );

        StepVerifier.create(verifier.verify(profile(EMBEDDING_DIGEST)))
                .expectErrorMatches(error ->
                        error instanceof IllegalStateException
                                && "SEMANTIC_EMBEDDING_RUNTIME_UNAVAILABLE"
                                .equals(error.getMessage()))
                .verify(Duration.ofSeconds(1));
    }

    private static ModelManifest model(String name, String digest) {
        return new ModelManifest(
                name,
                name,
                "sha256:" + digest
        );
    }

    private static PushSemanticClusteringProperties properties() {
        PushSemanticClusteringProperties properties =
                new PushSemanticClusteringProperties();
        properties.setEmbeddingModelName("mxbai-embed-large");
        return properties;
    }

    private static RuntimeProfile profile(String digest) {
        return new RuntimeProfile(
                "push-semantic-clustering-v1",
                new ClusteringProfile(
                        ANALYSIS_VERSION,
                        "pgvector-hnsw-cosine-v1",
                        "mxbai-embed-large:1.0.0",
                        "push-near-duplicate-ru-v1",
                        0.82,
                        32
                ),
                digest,
                "push-title-body-nfc-l2-v1",
                1_024,
                64,
                2_048
        );
    }
}
