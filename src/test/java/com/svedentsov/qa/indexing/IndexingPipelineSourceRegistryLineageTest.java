package com.svedentsov.qa.indexing;

import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.cognitive.KnowledgeGraphExtractorAgent;
import com.svedentsov.qa.indexing.model.KnowledgeSourceVersion;
import com.svedentsov.qa.ingestion.TextSplitterService;
import com.svedentsov.qa.ingestion.cleaning.DataCleaningService;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.rag.fast.FastRagFactIndexService;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IndexingPipelineSourceRegistryLineageTest {

    @Mock private VectorStore vectorStore;
    @Mock private TextSplitterService textSplitterService;
    @Mock private VectorCacheService vectorCacheService;
    @Mock private DataCleaningService dataCleaningService;
    @Mock private PiiRedactionService piiRedactionService;
    @Mock private VectorStoreRepository vectorStoreRepository;
    @Mock private KnowledgeGraphExtractorAgent knowledgeGraphExtractor;
    @Mock private GraphStorageService graphStorageService;
    @Mock private KnowledgeVersionRepository knowledgeVersionRepository;
    @Mock private FastRagFactIndexService fastRagFactIndexService;
    @Mock private MeterRegistry meterRegistry;
    @Mock private BackgroundAuthorizationService backgroundAuthorizationService;

    private IndexingPipelineService service;

    @BeforeEach
    void setUp() {
        service = new IndexingPipelineService(
                vectorStore,
                textSplitterService,
                vectorCacheService,
                dataCleaningService,
                piiRedactionService,
                vectorStoreRepository,
                knowledgeGraphExtractor,
                graphStorageService,
                knowledgeVersionRepository,
                fastRagFactIndexService,
                meterRegistry,
                new OrchestrationBackgroundProcessSupervisor(),
                backgroundAuthorizationService
        );
    }

    @Test
    void stableDocumentReplacementPreservesRegistryUuidInsteadOfNumericAuditVersion() {
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        String documentId = "kb::" + pageId;
        String contentHash = "a".repeat(64);
        Map<String, Object> lineage = Map.of(
                "source_id", sourceId.toString(),
                "version_id", versionId.toString(),
                "content_hash", contentHash,
                "page_id", pageId.toString()
        );
        KnowledgeSourceVersion audit = KnowledgeSourceVersion.builder()
                .id(584)
                .documentId(documentId)
                .sourceName("legacy.txt")
                .sourceMetadata(lineage)
                .build();
        when(knowledgeVersionRepository.save(any())).thenReturn(Mono.just(audit));
        when(vectorStoreRepository.deleteByDocumentIds(List.of(documentId))).thenReturn(Mono.just(4L));
        when(piiRedactionService.redact("new canonical answer")).thenReturn("new canonical answer");
        when(dataCleaningService.cleanDocumentText("new canonical answer"))
                .thenReturn("new canonical answer");
        when(textSplitterService.splitHierarchical(any(Document.class))).thenAnswer(invocation -> {
            Document source = invocation.getArgument(0);
            return new TextSplitterService.SplitResult(List.of(), List.of(source));
        });
        when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        service.process(new IndexingRequest(
                documentId, "legacy.txt", "new canonical answer", lineage
        )).block();

        verify(vectorStoreRepository).deleteByDocumentIds(List.of(documentId));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Document>> chunks = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(chunks.capture());
        assertThat(chunks.getValue()).hasSize(1);
        assertThat(chunks.getValue().getFirst().getMetadata())
                .containsEntry("source_id", sourceId.toString())
                .containsEntry("version_id", versionId.toString())
                .containsEntry("content_hash", contentHash)
                .containsEntry("index_version_id", 584);
        verify(fastRagFactIndexService).replaceFacts(
                any(IndexingRequest.class),
                eq(versionId.toString()),
                eq("new canonical answer"),
                any()
        );
    }
}
