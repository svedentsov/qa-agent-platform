package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class GraphContextExpanderServiceTest {

    @Test
    void preservesSearchDocumentsThatDoNotHaveChunkIdMetadata() {
        GraphQueryService graphQueryService = mock(GraphQueryService.class);
        GraphContextExpanderService service = new GraphContextExpanderService(
                graphQueryService,
                new ObjectMapper()
        );
        Document first = new Document("fts-id-1", "first result", Map.of("source", "first.txt"));
        Document second = new Document("vector-id-2", "second result", Map.of("source", "second.txt"));

        StepVerifier.create(service.expand(List.of(first, second)))
                .assertNext(result -> assertThat(result).containsExactly(first, second))
                .verifyComplete();

        verifyNoInteractions(graphQueryService);
    }

    @Test
    void deduplicatesByChunkIdWithoutDiscardingDocumentsThatUseOnlyDocumentId() {
        GraphQueryService graphQueryService = mock(GraphQueryService.class);
        GraphContextExpanderService service = new GraphContextExpanderService(
                graphQueryService,
                new ObjectMapper()
        );
        Document first = new Document("id-1", "first", Map.of("chunkId", "shared"));
        Document duplicate = new Document("id-2", "duplicate", Map.of("chunkId", "shared"));
        Document idOnly = new Document("id-3", "id only", Map.of("source", "third.txt"));

        StepVerifier.create(service.expand(List.of(first, duplicate, idOnly)))
                .assertNext(result -> assertThat(result).containsExactly(first, idOnly))
                .verifyComplete();

        verifyNoInteractions(graphQueryService);
    }
}
