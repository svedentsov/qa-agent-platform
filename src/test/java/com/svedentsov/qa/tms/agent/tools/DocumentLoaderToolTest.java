package com.svedentsov.qa.tms.agent.tools;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentLoaderToolTest {

    @Mock
    private TraceabilityLinkRepository traceabilityLinkRepository;

    @Mock
    private DocumentRegistryRepository documentRegistryRepository;

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private ContentExtractionService contentExtractionService;

    private DocumentLoaderTool tool;

    @BeforeEach
    void setUp() {
        tool = new DocumentLoaderTool(
                traceabilityLinkRepository,
                documentRegistryRepository,
                fileMetadataRepository,
                knowledgePageRepository,
                contentExtractionService
        );
    }

    @Test
    void shouldExtractLinkedFileContentWithContentExtractionService() {
        UUID testCaseId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        String mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        String filePath = "uploads/spec.docx";

        TraceabilityLink link = TraceabilityLink.builder()
                .sourceEntityType(TraceabilityLink.EntityType.TEST_CASE)
                .sourceEntityId(testCaseId)
                .targetEntityType(TraceabilityLink.EntityType.DOCUMENT)
                .targetEntityId(documentId)
                .build();
        DocumentRegistry registry = DocumentRegistry.builder()
                .id(documentId)
                .externalId(fileId.toString())
                .title("spec.docx")
                .documentType(DocumentRegistry.DocumentType.FILE)
                .sourceSystem(DocumentRegistry.SourceSystem.FILE)
                .build();
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .fileName("spec.docx")
                .filePath(filePath)
                .mimeType(mimeType)
                .build();

        when(traceabilityLinkRepository.findOutgoingLinks(TraceabilityLink.EntityType.TEST_CASE, testCaseId))
                .thenReturn(Flux.just(link));
        when(documentRegistryRepository.findById(documentId)).thenReturn(Mono.just(registry));
        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(metadata));
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.empty());
        when(contentExtractionService.extractContent(any(Path.class), eq(mimeType)))
                .thenReturn("# Extracted markdown\n\nTASK_QUOTATION_CALC");

        StepVerifier.create(tool.execute(testCaseId, "quotation test"))
                .assertNext(documents -> {
                    assertThat(documents).hasSize(1);
                    assertThat(documents.getFirst().getText()).contains("TASK_QUOTATION_CALC");
                    assertThat(documents.getFirst().getMetadata()).containsEntry("content_length", documents.getFirst().getText().length());
                })
                .verifyComplete();

        verify(contentExtractionService).extractContent(Path.of(filePath), mimeType);
    }
}
