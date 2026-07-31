package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ClusteringProfile;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader.ModelManifest;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.util.List;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OllamaPushSemanticEmbeddingRuntimeVerifierTest {

    private static final String EMBEDDING_DIGEST = "c".repeat(64);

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

        StepVerifier.create(
                        verifier.verify(profile(EMBEDDING_DIGEST))
                                .subscribeOn(Schedulers.parallel())
                )
                .verifyComplete();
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
                .verify();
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
                .verify();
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
                "e".repeat(64),
                1_024,
                64,
                2_048
        );
    }
}
