package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.observability.RagFastRouteMetrics;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RagRouteDecisionServiceTest {

    private final RagRouteDecisionService service = new RagRouteDecisionService();

    @Test
    void disablesCacheAndReportsModelOverrideReasonWhenModelIsExplicit() {
        RagQueryRequest request = request("question", List.of(), List.of(), "custom-model");

        assertThat(service.shouldUseCache(request)).isFalse();
        assertThat(service.hasModelOverride(request)).isTrue();
        assertThat(service.cacheMissReason(request)).isEqualTo(RagFastRouteMetrics.REASON_MODEL_OVERRIDE);
    }

    @Test
    void disablesCacheForExplicitSourcesToAvoidStaleIndexedFileAnswers() {
        RagQueryRequest request = request("What cache test code is configured?", List.of(UUID.randomUUID()), List.of(), null);

        assertThat(service.shouldUseCache(request)).isFalse();
    }

    @Test
    void buildsStableNamespaceFromSortedSourceIdsAndDefaults() {
        UUID fileB = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
        UUID fileA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        UUID pageB = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
        UUID pageA = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
        RagQueryRequest request = request("question", List.of(fileB, fileA), List.of(pageB, pageA), null);

        assertThat(service.cacheNamespace(request)).isEqualTo(
                "rag-v2"
                        + "|topK=4"
                        + "|threshold=0.7"
                        + "|files=00000000-0000-0000-0000-0000000000a1,00000000-0000-0000-0000-0000000000b2"
                        + "|knowledge=00000000-0000-0000-0000-0000000000c3,00000000-0000-0000-0000-0000000000d4"
        );
    }

    @Test
    void mapsFastAnswerPromptMarkersToRouteNames() {
        assertThat(service.routeForFastAnswer(answer(FastRagAnswerService.FAST_FACT_PROMPT_MARKER)))
                .isEqualTo(RagFastRouteMetrics.ROUTE_FAST_FACT_INDEX);
        assertThat(service.routeForFastAnswer(answer(FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER)))
                .isEqualTo(RagFastRouteMetrics.ROUTE_FAST_INDEXED_EXTRACTIVE);
        assertThat(service.routeForFastAnswer(answer(FastRagAnswerService.FAST_PROMPT_MARKER)))
                .isEqualTo(RagFastRouteMetrics.ROUTE_FAST_EXTRACTIVE);
        assertThat(service.routeForFastAnswer(answer("custom")))
                .isEqualTo(RagFastRouteMetrics.ROUTE_FAST_EXTRACTIVE);
        assertThat(service.routeForFastAnswer(null))
                .isEqualTo(RagFastRouteMetrics.ROUTE_FAST_EXTRACTIVE);
    }

    private RagQueryRequest request(String query, List<UUID> fileIds, List<UUID> knowledgePageIds, String modelName) {
        return new RagQueryRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                fileIds,
                knowledgePageIds,
                null,
                modelName
        );
    }

    private RagAnswer answer(String finalPrompt) {
        return new RagAnswer(
                "answer",
                List.of(),
                List.of(),
                finalPrompt,
                null,
                null,
                0,
                1L,
                FastRagAnswerService.FAST_MODEL_NAME
        );
    }
}
