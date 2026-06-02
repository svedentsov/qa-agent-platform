package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileManagerServiceTest {

    private static final String USERNAME = "default-user";
    private static final String MIME_TYPE = MediaType.TEXT_PLAIN_VALUE;

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private IndexingPipelineService indexingPipelineService;

    @Mock
    private DatabaseClient databaseClient;

    @Mock
    private ContentExtractionService contentExtractionService;

    @Mock
    private KnowledgeBaseService knowledgeBaseService;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private KnowledgePageTreeNodeRepository treeNodeRepository;

    @TempDir
    private Path tempDir;

    private FileManagerService service;

    @BeforeEach
    void setUp() {
        FileManagerProperties properties = new FileManagerProperties();
        properties.setUploadDir(tempDir.toString());
        properties.setAllowedMimeTypes(List.of(MIME_TYPE));

        service = new FileManagerService(
                fileMetadataRepository,
                properties,
                indexingPipelineService,
                databaseClient,
                contentExtractionService,
                knowledgeBaseService,
                knowledgePageRepository,
                treeNodeRepository
        );
        service.init();
    }

    @Test
    void uploadFileIndexesOnlyViaKnowledgePageForNewFiles() {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        FilePart filePart = filePart("guide.txt");

        when(fileMetadataRepository.findByUserNameAndFileName(USERNAME, "guide.txt")).thenReturn(Mono.empty());
        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE))).thenReturn("extracted text");
        when(fileMetadataRepository.save(any(FileMetadata.class))).thenAnswer(invocation -> {
            FileMetadata metadata = invocation.getArgument(0);
            metadata.setId(fileId);
            return Mono.just(metadata);
        });
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.empty());
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenAnswer(invocation -> {
            KnowledgePage page = invocation.getArgument(0);
            page.setId(pageId);
            return Mono.just(page);
        });

        StepVerifier.create(service.uploadFile(filePart))
                .assertNext(metadata -> {
                    assertThat(metadata.getId()).isEqualTo(fileId);
                    assertThat(metadata.getFileName()).isEqualTo("guide.txt");
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgePage> pageCaptor = ArgumentCaptor.forClass(KnowledgePage.class);
        verify(knowledgeBaseService).savePage(pageCaptor.capture());
        assertThat(pageCaptor.getValue().getSourceFileId()).isEqualTo(fileId);
        assertThat(pageCaptor.getValue().getContent()).isEqualTo("extracted text");
        verifyNoInteractions(indexingPipelineService);
    }

    @Test
    void uploadFileCleansLegacyFileIndexWhenUpdatingExistingFile() {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        Path existingPath = tempDir.resolve("existing-guide.txt");
        FilePart filePart = filePart("guide.txt");
        FileMetadata existingMetadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("guide.txt")
                .filePath(existingPath.toString())
                .mimeType(MIME_TYPE)
                .fileSize(10L)
                .build();
        KnowledgePage existingPage = KnowledgePage.builder()
                .id(pageId)
                .sourceFileId(fileId)
                .build();

        when(fileMetadataRepository.findByUserNameAndFileName(USERNAME, "guide.txt")).thenReturn(Mono.just(existingMetadata));
        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE))).thenReturn("updated text");
        when(fileMetadataRepository.save(any(FileMetadata.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(indexingPipelineService.delete(List.of(fileId.toString()))).thenReturn(Mono.just(4L));
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.just(existingPage));
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.uploadFile(filePart))
                .expectNext(existingMetadata)
                .verifyComplete();

        verify(indexingPipelineService).delete(List.of(fileId.toString()));
        verify(indexingPipelineService, never()).process(any());
        assertThat(existingPage.getContent()).isEqualTo("updated text");
        assertThat(existingPage.getTitle()).isEqualTo("guide.txt");
    }

    private FilePart filePart(String filename) {
        FilePart filePart = mock(FilePart.class);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);

        when(filePart.filename()).thenReturn(filename);
        when(filePart.headers()).thenReturn(headers);
        when(filePart.transferTo(any(Path.class))).thenAnswer(invocation -> {
            Files.writeString(invocation.getArgument(0), "raw text");
            return Mono.empty();
        });

        return filePart;
    }
}
