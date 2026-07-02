package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRagObservationDetailsTest {

    @Test
    void exportsAnswerSourcesAndOptionalMetrics() {
        RagAnswer answer = new RagAnswer(
                "Ответ",
                List.of(new SourceCitation(
                        "Checkout KB",
                        "Retry PSP timeout once.",
                        Map.of("docType", "knowledge_page"),
                        "chunk-1",
                        0.91f
                )),
                List.of(),
                "FAST_RAG",
                null,
                null,
                0,
                12L,
                "fast-rag"
        );

        Map<String, Object> details = new AgentRuntimeRagObservationDetails(answer).toMap();

        assertThat(details)
                .containsEntry("sourceCount", 1)
                .containsEntry("finalPrompt", "FAST_RAG")
                .containsEntry("modelName", "fast-rag")
                .containsEntry("totalTokens", 0)
                .containsEntry("durationMs", 12L);
        List<?> sources = (List<?>) details.get("sources");
        assertThat(sources).hasSize(1);
        Map<?, ?> source = (Map<?, ?>) sources.getFirst();
        assertThat(source.get("sourceName")).isEqualTo("Checkout KB");
        assertThat(source.get("textSnippet")).isEqualTo("Retry PSP timeout once.");
        assertThat(source.get("chunkId")).isEqualTo("chunk-1");
        assertThat(source.get("similarityScore")).isEqualTo(0.91f);
        assertThat(source.get("metadata")).isEqualTo(Map.of("docType", "knowledge_page"));
    }

    @Test
    void exportsEmptySourcesAndOmitsNullOptionalMetrics() {
        RagAnswer answer = new RagAnswer("Ответ", null, List.of(), null);

        Map<String, Object> details = new AgentRuntimeRagObservationDetails(answer).toMap();

        assertThat(details)
                .containsEntry("sourceCount", 0)
                .containsEntry("sources", List.of())
                .doesNotContainKeys("finalPrompt", "modelName", "totalTokens", "durationMs");
    }

    @Test
    void omitsBlankSourceTextButKeepsPresentMetricValues() {
        RagAnswer answer = new RagAnswer(
                "answer",
                List.of(new SourceCitation(" ", "\t", Map.of(), " ", 0.0f)),
                List.of(),
                null
        );

        Map<String, Object> details = new AgentRuntimeRagObservationDetails(answer).toMap();

        List<?> sources = (List<?>) details.get("sources");
        Map<?, ?> source = (Map<?, ?>) sources.getFirst();
        assertThat(source.get("similarityScore")).isEqualTo(0.0f);
        assertThat(source.containsKey("sourceName")).isFalse();
        assertThat(source.containsKey("textSnippet")).isFalse();
        assertThat(source.containsKey("chunkId")).isFalse();
        assertThat(source.containsKey("metadata")).isFalse();
    }

    @Test
    void redactsPromptSourceTextAndMetadataBeforeExportingDetails() {
        String secret = "TOKEN_SECRET_RAG_OBSERVATION_20260630";
        RagAnswer answer = new RagAnswer(
                "answer",
                List.of(new SourceCitation(
                        "Checkout KB token=" + secret,
                        "Retry with authorization=Bearer " + secret,
                        Map.of("apiKey", secret, "docType", "knowledge token=" + secret),
                        "chunk token=" + secret,
                        0.75f
                )),
                List.of(),
                "finalPrompt token=" + secret,
                null,
                null,
                10,
                25L,
                "model token=" + secret
        );

        Map<String, Object> details = new AgentRuntimeRagObservationDetails(answer).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("sourceCount", 1)
                .containsEntry("totalTokens", 10)
                .containsEntry("durationMs", 25L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedCitationMetadataAndExportsImmutableDetails() {
        Map<String, Object> ranking = new LinkedHashMap<>();
        ranking.put("tier", "gold");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("ranking", ranking);
        RagAnswer answer = new RagAnswer(
                "Ответ",
                List.of(new SourceCitation(
                        "Checkout KB",
                        "Retry PSP timeout once.",
                        metadata,
                        "chunk-1",
                        0.91f
                )),
                List.of(),
                "FAST_RAG"
        );

        AgentRuntimeRagObservationDetails observationDetails = new AgentRuntimeRagObservationDetails(answer);
        ranking.put("tier", "silver");
        Map<String, Object> exported = observationDetails.toMap();
        List<Map<String, Object>> sources = (List<Map<String, Object>>) exported.get("sources");
        Map<String, Object> source = sources.getFirst();
        Map<String, Object> exportedMetadata = (Map<String, Object>) source.get("metadata");
        Map<String, Object> exportedRanking = (Map<String, Object>) exportedMetadata.get("ranking");

        assertThat(exportedRanking).containsEntry("tier", "gold");
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> source.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedRanking.put("tier", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
