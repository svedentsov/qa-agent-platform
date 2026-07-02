package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.orchestration.runtime.AgentSafePathValidator;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileManagerServiceTest {

    private static final String USERNAME = "qa-user";
    private static final String MIME_TYPE = MediaType.TEXT_PLAIN_VALUE;

    @Mock
    private FileMetadataRepository fileMetadataRepository;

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

    @Mock
    private SecurityContextAccessor securityContextAccessor;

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
                databaseClient,
                contentExtractionService,
                knowledgeBaseService,
                knowledgePageRepository,
                treeNodeRepository,
                securityContextAccessor,
                new AgentSafePathValidator()
        );
        service.init();
        lenient().when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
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
    }

    @Test
    void getFileContentFallsBackToKnowledgePageBeforeExtractionWhenStoredFileIsMissing() {
        UUID fileId = UUID.randomUUID();
        Path missingPath = tempDir.resolve("missing-guide.docx");
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("missing-guide.docx")
                .filePath(missingPath.toString())
                .mimeType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                .fileSize(42L)
                .build();
        KnowledgePage cachedPage = KnowledgePage.builder()
                .sourceFileId(fileId)
                .content("cached extracted content")
                .build();

        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(metadata));
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.just(cachedPage));

        StepVerifier.create(service.getFileContent(fileId))
                .expectNext("cached extracted content")
                .verifyComplete();

        verify(contentExtractionService, never()).extractContent(any(Path.class), eq(metadata.getMimeType()));
    }

    @Test
    void reindexFileSynchronizesKnowledgePageAndTriggersManualPageReindex() throws Exception {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        Path existingPath = tempDir.resolve("manual-reindex.txt");
        Files.writeString(existingPath, "raw manual reindex text");
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("manual-reindex.txt")
                .filePath(existingPath.toString())
                .mimeType(MIME_TYPE)
                .fileSize(12L)
                .build();

        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(metadata));
        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE))).thenReturn("manual reindex text");
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.empty());
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenAnswer(invocation -> {
            KnowledgePage page = invocation.getArgument(0);
            page.setId(pageId);
            return Mono.just(page);
        });
        when(knowledgeBaseService.reindexPages(List.of(pageId))).thenReturn(Flux.just(KnowledgePage.builder()
                .id(pageId)
                .status("INDEXING")
                .build()));

        StepVerifier.create(service.reindexFile(fileId))
                .verifyComplete();

        verify(knowledgeBaseService).savePage(any(KnowledgePage.class));
        verify(knowledgeBaseService).reindexPages(List.of(pageId));
    }

    @Test
    void uploadFileUpdatesKnowledgePageWithoutFileLevelVectorCleanup() {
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
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.just(existingPage));
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.uploadFile(filePart))
                .expectNext(existingMetadata)
                .verifyComplete();

        assertThat(existingPage.getContent()).isEqualTo("updated text");
        assertThat(existingPage.getTitle()).isEqualTo("guide.txt");
        assertThat(existingPage.getSourceFileId()).isEqualTo(fileId);
    }

    @Test
    void uploadFileRejectsPathTraversalFilename() {
        FilePart filePart = mock(FilePart.class);
        when(filePart.filename()).thenReturn("../guide.txt");

        assertThatThrownBy(() -> service.uploadFile(filePart))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Небезопасное имя файла");
    }

    @Test
    void updateExistingFileRejectsStoredPathOutsideUploadRoot() {
        UUID fileId = UUID.randomUUID();
        Path outsidePath = tempDir.getParent().resolve("outside-guide.txt").normalize();
        FilePart filePart = mock(FilePart.class);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        when(filePart.filename()).thenReturn("guide.txt");
        when(filePart.headers()).thenReturn(headers);
        FileMetadata existingMetadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("guide.txt")
                .filePath(outsidePath.toString())
                .mimeType(MIME_TYPE)
                .build();

        when(fileMetadataRepository.findByUserNameAndFileName(USERNAME, "guide.txt")).thenReturn(Mono.just(existingMetadata));

        StepVerifier.create(service.uploadFile(filePart))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("за пределы каталога загрузок"))
                .verify();
    }

    @Test
    void updateFileSpaceMovesMetadataPagesAndDropsOldTreeNodes() {
        UUID fileId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        UUID importedPageId = UUID.randomUUID();
        UUID fragmentPageId = UUID.randomUUID();
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("space-guide.txt")
                .mimeType(MIME_TYPE)
                .build();
        KnowledgePage importedPage = KnowledgePage.builder()
                .id(importedPageId)
                .sourceFileId(fileId)
                .build();
        KnowledgePage fragmentPage = KnowledgePage.builder()
                .id(fragmentPageId)
                .sourceFileId(fileId)
                .build();

        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(metadata));
        when(fileMetadataRepository.save(any(FileMetadata.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(knowledgePageRepository.findAllBySourceFileId(fileId)).thenReturn(Flux.just(importedPage, fragmentPage));
        when(knowledgePageRepository.save(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(treeNodeRepository.deleteByItemTypeAndItemId("FILE", fileId)).thenReturn(Mono.just(1));
        when(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", importedPageId)).thenReturn(Mono.just(1));
        when(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", fragmentPageId)).thenReturn(Mono.just(1));

        StepVerifier.create(service.updateFileSpace(fileId, spaceId))
                .assertNext(updated -> assertThat(updated.getSpaceId()).isEqualTo(spaceId))
                .verifyComplete();

        assertThat(importedPage.getSpaceId()).isEqualTo(spaceId);
        assertThat(fragmentPage.getSpaceId()).isEqualTo(spaceId);
        verify(treeNodeRepository).deleteByItemTypeAndItemId("FILE", fileId);
        verify(treeNodeRepository).deleteByItemTypeAndItemId("PAGE", importedPageId);
        verify(treeNodeRepository).deleteByItemTypeAndItemId("PAGE", fragmentPageId);
    }

    @Test
    void updateFileMimeTypeUpdatesMetadata() {
        UUID fileId = UUID.randomUUID();
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("guide.txt")
                .mimeType("application/octet-stream")
                .build();

        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(metadata));
        when(fileMetadataRepository.save(any(FileMetadata.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.updateFileMimeType(fileId, MIME_TYPE))
                .assertNext(updated -> assertThat(updated.getMimeType()).isEqualTo(MIME_TYPE))
                .verifyComplete();
    }

    @Test
    void deleteFilesDeletesAllKnowledgePagesForFile() throws Exception {
        UUID fileId = UUID.randomUUID();
        UUID importedPageId = UUID.randomUUID();
        UUID fragmentPageId = UUID.randomUUID();
        Path existingPath = tempDir.resolve("delete-me.txt");
        Files.writeString(existingPath, "file body");
        List<UUID> fileIds = List.of(fileId);

        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("delete-me.txt")
                .filePath(existingPath.toString())
                .mimeType(MIME_TYPE)
                .fileSize(9L)
                .build();
        KnowledgePage importedPage = KnowledgePage.builder()
                .id(importedPageId)
                .sourceFileId(fileId)
                .build();
        KnowledgePage fragmentPage = KnowledgePage.builder()
                .id(fragmentPageId)
                .sourceFileId(fileId)
                .build();

        when(fileMetadataRepository.findAllById(fileIds)).thenReturn(Flux.just(metadata));
        when(knowledgePageRepository.findAllBySourceFileId(fileId)).thenReturn(Flux.just(importedPage, fragmentPage));
        when(knowledgeBaseService.deletePage(importedPageId)).thenReturn(Mono.empty());
        when(knowledgeBaseService.deletePage(fragmentPageId)).thenReturn(Mono.empty());
        when(fileMetadataRepository.deleteAllByIdIn(fileIds)).thenReturn(Mono.empty());
        when(treeNodeRepository.deleteByItemTypeAndItemId("FILE", fileId)).thenReturn(Mono.just(1));

        StepVerifier.create(service.deleteFiles(fileIds))
                .verifyComplete();

        assertThat(Files.exists(existingPath)).isFalse();
        verify(knowledgeBaseService).deletePage(importedPageId);
        verify(knowledgeBaseService).deletePage(fragmentPageId);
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
