package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ClusteringProfile;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.List;
import java.util.function.Consumer;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OllamaPushSemanticEmbeddingAdapterTest {

    private static final String CONTENT_HASH = "a".repeat(64);
    private static final String SECOND_CONTENT_HASH = "b".repeat(64);
    private static final String EMBEDDING_DIGEST = "c".repeat(64);
    private static final String CALIBRATION_DIGEST = "d".repeat(64);
    private static final String EMBEDDING_MODEL = "mxbai-embed-large";
    private static final String SECRET_TEXT =
            "private push text must never appear in diagnostics";

    @Test
    void embedsBoundedBatchOnlyWhenCapabilityMatchesPinnedProfile() {
        EmbeddingModel model = mock(EmbeddingModel.class);
        float[] vector = new float[1_024];
        vector[0] = 3.0f;
        vector[1] = 4.0f;
        when(model.embed(List.of(SECRET_TEXT)))
                .thenReturn(List.of(vector));
        OllamaPushSemanticEmbeddingAdapter adapter =
                new OllamaPushSemanticEmbeddingAdapter(
                        model,
                        pinnedProperties(),
                        mock(OllamaPushSemanticEmbeddingRuntimeVerifier.class),
                        EMBEDDING_MODEL
                );

        List<EmbeddedContent> result = adapter.embed(
                runtimeProfile(2),
                List.of(new EmbeddingInput(CONTENT_HASH, SECRET_TEXT))
        );

        assertThat(result).singleElement().satisfies(embedded -> {
            assertThat(embedded.contentHash()).isEqualTo(CONTENT_HASH);
            assertThat(embedded.embedding()).hasSize(1_024);
            assertThat(embedded.embedding()[0]).isEqualTo(0.6f);
            assertThat(embedded.embedding()[1]).isEqualTo(0.8f);
            assertThat(embedded.toString())
                    .contains("embedding=REDACTED")
                    .doesNotContain(SECRET_TEXT);
        });
        verify(model).embed(List.of(SECRET_TEXT));
    }

    @Test
    void rejectsEveryCapabilityPinMismatchBeforeCallingProvider() {
        EmbeddingModel model = mock(EmbeddingModel.class);

        assertCapabilityMismatch(
                model,
                properties -> properties.setEmbeddingVersion(
                        "another-embedding:1.0.0"
                )
        );
        assertCapabilityMismatch(
                model,
                properties -> properties.setEmbeddingModelDigest(
                        "e".repeat(64)
                )
        );
        assertCapabilityMismatch(
                model,
                properties -> properties.setNormalizationVersion(
                        "another-normalization-v1"
                )
        );
        assertCapabilityMismatch(
                model,
                properties -> properties.setDimensions(768)
        );

        verifyNoInteractions(model);
    }

    @Test
    void rejectsEmptyOversizedAndDuplicateContentBatches() {
        EmbeddingModel model = mock(EmbeddingModel.class);
        OllamaPushSemanticEmbeddingAdapter adapter =
                new OllamaPushSemanticEmbeddingAdapter(
                        model,
                        pinnedProperties(),
                        mock(OllamaPushSemanticEmbeddingRuntimeVerifier.class),
                        EMBEDDING_MODEL
                );
        EmbeddingInput first = new EmbeddingInput(
                CONTENT_HASH,
                SECRET_TEXT
        );
        EmbeddingInput second = new EmbeddingInput(
                SECOND_CONTENT_HASH,
                "another private push"
        );

        assertThatThrownBy(() -> adapter.embed(
                runtimeProfile(2),
                List.of()
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("semantic embedding batch is out of bounds");
        assertThatThrownBy(() -> adapter.embed(
                runtimeProfile(1),
                List.of(first, second)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("semantic embedding batch is out of bounds");
        assertThatThrownBy(() -> adapter.embed(
                runtimeProfile(2),
                List.of(first, new EmbeddingInput(
                        CONTENT_HASH,
                        "duplicate hash with different private text"
                ))
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "semantic embedding batch contains duplicate content"
                );

        verifyNoInteractions(model);
    }

    @Test
    void rejectsProviderCoverageMismatchWithoutEchoingContent() {
        EmbeddingModel model = mock(EmbeddingModel.class);
        when(model.embed(List.of(SECRET_TEXT))).thenReturn(List.of());
        OllamaPushSemanticEmbeddingAdapter adapter =
                new OllamaPushSemanticEmbeddingAdapter(
                        model,
                        pinnedProperties(),
                        mock(OllamaPushSemanticEmbeddingRuntimeVerifier.class),
                        EMBEDDING_MODEL
                );

        assertThatThrownBy(() -> adapter.embed(
                runtimeProfile(1),
                List.of(new EmbeddingInput(CONTENT_HASH, SECRET_TEXT))
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("semantic embedding response coverage mismatch")
                .satisfies(error -> assertThat(error.getMessage())
                        .doesNotContain(SECRET_TEXT));
    }

    @Test
    void rejectsWrongVectorDimensionsAndRedactsRepresentations() {
        EmbeddingModel model = mock(EmbeddingModel.class);
        when(model.embed(List.of(SECRET_TEXT)))
                .thenReturn(List.of(new float[]{1.0f, 0.0f}));
        OllamaPushSemanticEmbeddingAdapter adapter =
                new OllamaPushSemanticEmbeddingAdapter(
                        model,
                        pinnedProperties(),
                        mock(OllamaPushSemanticEmbeddingRuntimeVerifier.class),
                        EMBEDDING_MODEL
                );
        EmbeddingInput input = new EmbeddingInput(
                CONTENT_HASH,
                SECRET_TEXT
        );

        assertThat(input.toString())
                .contains("normalizedContent=REDACTED")
                .doesNotContain(SECRET_TEXT);
        assertThatThrownBy(() -> adapter.embed(
                runtimeProfile(1),
                List.of(input)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("semantic embedding dimensions mismatch")
                .satisfies(error -> assertThat(error.getMessage())
                        .doesNotContain(SECRET_TEXT));
    }

    @Test
    void rejectsProviderModelThatDiffersFromPinnedClusteringModel() {
        EmbeddingModel model = mock(EmbeddingModel.class);
        OllamaPushSemanticEmbeddingAdapter adapter =
                new OllamaPushSemanticEmbeddingAdapter(
                        model,
                        pinnedProperties(),
                        mock(OllamaPushSemanticEmbeddingRuntimeVerifier.class),
                        "another-embedding-model"
                );

        assertThatThrownBy(() -> adapter.embed(
                runtimeProfile(1),
                List.of(new EmbeddingInput(CONTENT_HASH, SECRET_TEXT))
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SEMANTIC_EMBEDDING_CAPABILITY_MISMATCH");
        verifyNoInteractions(model);
    }

    private static void assertCapabilityMismatch(
            EmbeddingModel model,
            Consumer<PushSemanticClusteringProperties> mutation
    ) {
        PushSemanticClusteringProperties properties = pinnedProperties();
        mutation.accept(properties);
        OllamaPushSemanticEmbeddingAdapter adapter =
                new OllamaPushSemanticEmbeddingAdapter(
                        model,
                        properties,
                        mock(OllamaPushSemanticEmbeddingRuntimeVerifier.class),
                        EMBEDDING_MODEL
                );

        assertThatThrownBy(() -> adapter.embed(
                runtimeProfile(1),
                List.of(new EmbeddingInput(CONTENT_HASH, SECRET_TEXT))
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SEMANTIC_EMBEDDING_CAPABILITY_MISMATCH")
                .satisfies(error -> assertThat(error.getMessage())
                        .doesNotContain(SECRET_TEXT));
    }

    private static PushSemanticClusteringProperties pinnedProperties() {
        PushSemanticClusteringProperties properties =
                new PushSemanticClusteringProperties();
        properties.setEmbeddingVersion("mxbai-embed-large:1.0.0");
        properties.setEmbeddingModelDigest(EMBEDDING_DIGEST);
        properties.setNormalizationVersion("l2-normalization-v1");
        properties.setDimensions(1_024);
        return properties;
    }

    private static RuntimeProfile runtimeProfile(int embeddingBatchSize) {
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
                EMBEDDING_DIGEST,
                "l2-normalization-v1",
                CALIBRATION_DIGEST,
                1_024,
                embeddingBatchSize,
                2_048
        );
    }

    private static float[] unitVector() {
        float[] vector = new float[1_024];
        vector[0] = 1.0f;
        return vector;
    }
}
