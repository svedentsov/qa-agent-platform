package com.svedentsov.qa.indexing;

import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.cognitive.KnowledgeGraphExtractorAgent;
import com.svedentsov.qa.indexing.model.KnowledgeSourceVersion;
import com.svedentsov.qa.ingestion.TextSplitterService;
import com.svedentsov.qa.ingestion.cleaning.DataCleaningService;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IndexingPipelineServiceTest {

    @Mock
    private VectorStore vectorStore;

    @Mock
    private TextSplitterService textSplitterService;

    @Mock
    private VectorCacheService vectorCacheService;

    @Mock
    private DataCleaningService dataCleaningService;

    @Mock
    private PiiRedactionService piiRedactionService;

    @Mock
    private VectorStoreRepository vectorStoreRepository;

    @Mock
    private KnowledgeGraphExtractorAgent knowledgeGraphExtractor;

    @Mock
    private GraphStorageService graphStorageService;

    @Mock
    private KnowledgeVersionRepository knowledgeVersionRepository;

    @Test
    void processDeletesExistingChunksBeforeAddingNewChunksForSameDocument() {
        IndexingPipelineService service = new IndexingPipelineService(
                vectorStore,
                textSplitterService,
                vectorCacheService,
                dataCleaningService,
                piiRedactionService,
                vectorStoreRepository,
                knowledgeGraphExtractor,
                graphStorageService,
                knowledgeVersionRepository
        );
        Document childChunk = new Document("child-1", "child text", Map.of("documentId", "doc-1"));

        when(knowledgeVersionRepository.save(any(KnowledgeSourceVersion.class))).thenAnswer(invocation -> {
            KnowledgeSourceVersion version = invocation.getArgument(0);
            version.setId(101);
            return Mono.just(version);
        });
        when(vectorStoreRepository.deleteByDocumentIds(List.of("doc-1"))).thenReturn(Mono.just(3L));
        when(piiRedactionService.redact("raw text")).thenReturn("redacted text");
        when(dataCleaningService.cleanDocumentText("redacted text")).thenReturn("clean text");
        when(textSplitterService.splitHierarchical(any(Document.class)))
                .thenReturn(new TextSplitterService.SplitResult(List.of(), List.of(childChunk)));

        StepVerifier.create(service.process(new IndexingRequest(
                        "doc-1",
                        "source.md",
                        "raw text",
                        Map.of("doc_type", "knowledge_page")
                )))
                .verifyComplete();

        InOrder inOrder = inOrder(vectorStoreRepository, vectorStore);
        inOrder.verify(vectorStoreRepository).deleteByDocumentIds(List.of("doc-1"));
        inOrder.verify(vectorStore).add(anyList());

        ArgumentCaptor<Document> documentCaptor = ArgumentCaptor.forClass(Document.class);
        verify(textSplitterService).splitHierarchical(documentCaptor.capture());
        assertThat(documentCaptor.getValue().getMetadata())
                .containsEntry("documentId", "doc-1")
                .containsEntry("source", "source.md")
                .containsEntry("version_id", 101);
        verify(vectorCacheService, atLeastOnce()).evictAll();
    }
}
