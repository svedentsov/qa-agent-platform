package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.assistant.contract.AssistantFileSourceReceipt;
import com.svedentsov.qa.assistant.contract.AssistantFileSourceRegistration;
import com.svedentsov.qa.assistant.contract.AssistantSourceAccessContext;
import com.svedentsov.qa.assistant.contract.AssistantSourceRegistryPort;
import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.storage.LocalArtifactStorage;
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
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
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

    @Mock
    private AssistantSourceRegistryPort sourceRegistry;

    @TempDir
    private Path tempDir;

    private FileManagerService service;
    private FileManagerProperties properties;

    @BeforeEach
    void setUp() {
        properties = new FileManagerProperties();
        properties.setUploadDir(tempDir.toString());
        properties.setAllowedMimeTypes(List.of(MIME_TYPE));
        LocalArtifactStorage artifactStorage = new LocalArtifactStorage(properties, new AssistantSafePathPolicy());
        artifactStorage.initialize();

        service = new FileManagerService(
                fileMetadataRepository,
                properties,
                databaseClient,
                contentExtractionService,
                knowledgeBaseService,
                knowledgePageRepository,
                treeNodeRepository,
                securityContextAccessor,
                artifactStorage,
                sourceRegistry
        );
        service.init();
        lenient().when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
        lenient().when(sourceRegistry.register(any(AssistantFileSourceRegistration.class)))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(Mono.just(mock(AssistantFileSourceReceipt.class))));
        lenient().when(sourceRegistry.retireFile(any(UUID.class), any(AssistantSourceAccessContext.class)))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(Mono.empty()));
    }

    @Test
    void uploadFileIndexesOnlyViaKnowledgePageForNewFiles() {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        FilePart filePart = filePart("guide.txt");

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
                    assertThat(metadata.getFileSize()).isEqualTo(8L);
                    assertThat(Path.of(metadata.getFilePath())).hasContent("raw text");
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgePage> pageCaptor = ArgumentCaptor.forClass(KnowledgePage.class);
        verify(knowledgeBaseService).savePage(pageCaptor.capture());
        assertThat(pageCaptor.getValue().getSourceFileId()).isEqualTo(fileId);
        assertThat(pageCaptor.getValue().getContent()).isEqualTo("extracted text");

        ArgumentCaptor<AssistantFileSourceRegistration> uploadCaptor =
                ArgumentCaptor.forClass(AssistantFileSourceRegistration.class);
        verify(sourceRegistry).register(uploadCaptor.capture());
        AssistantFileSourceRegistration registration = uploadCaptor.getValue();
        assertThat(registration.fileId()).isEqualTo(fileId);
        assertThat(registration.knowledgePageId()).isEqualTo(pageId);
        assertThat(registration.ownerId()).isEqualTo(USERNAME);
        assertThat(registration.storageUri()).startsWith("file:");
        assertThat(registration.contentSizeBytes()).isEqualTo(8L);
        assertThat(registration.contentHash()).matches("^[0-9a-f]{64}$");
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
    void sameNamedUploadsCreateIndependentFileAndSourceIdentities() {
        UUID firstFileId = UUID.randomUUID();
        UUID secondFileId = UUID.randomUUID();
        UUID firstPageId = UUID.randomUUID();
        UUID secondPageId = UUID.randomUUID();
        UUID[] fileIds = {firstFileId, secondFileId};
        UUID[] pageIds = {firstPageId, secondPageId};
        int[] savedFiles = {0};
        int[] savedPages = {0};

        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE)))
                .thenReturn("first extracted text", "second extracted text");
        when(fileMetadataRepository.save(any(FileMetadata.class))).thenAnswer(invocation -> {
            FileMetadata metadata = invocation.getArgument(0);
            metadata.setId(fileIds[savedFiles[0]++]);
            return Mono.just(metadata);
        });
        when(knowledgePageRepository.findBySourceFileId(firstFileId)).thenReturn(Mono.empty());
        when(knowledgePageRepository.findBySourceFileId(secondFileId)).thenReturn(Mono.empty());
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenAnswer(invocation -> {
            KnowledgePage page = invocation.getArgument(0);
            page.setId(pageIds[savedPages[0]++]);
            return Mono.just(page);
        });

        FileMetadata first = service.uploadFile(filePart(
                "same-name.txt",
                "AM_DUPLICATE_V1".getBytes(StandardCharsets.UTF_8)
        )).block();
        FileMetadata second = service.uploadFile(filePart(
                "same-name.txt",
                "AM_DUPLICATE_V2".getBytes(StandardCharsets.UTF_8)
        )).block();

        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        assertThat(first.getId()).isEqualTo(firstFileId);
        assertThat(second.getId()).isEqualTo(secondFileId);
        assertThat(first.getFileName()).isEqualTo(second.getFileName()).isEqualTo("same-name.txt");
        assertThat(first.getFilePath()).isNotEqualTo(second.getFilePath());
        assertThat(Path.of(first.getFilePath())).hasContent("AM_DUPLICATE_V1");
        assertThat(Path.of(second.getFilePath())).hasContent("AM_DUPLICATE_V2");

        ArgumentCaptor<AssistantFileSourceRegistration> registrations =
                ArgumentCaptor.forClass(AssistantFileSourceRegistration.class);
        verify(sourceRegistry, org.mockito.Mockito.times(2)).register(registrations.capture());
        assertThat(registrations.getAllValues())
                .extracting(AssistantFileSourceRegistration::fileId)
                .containsExactly(firstFileId, secondFileId);
        assertThat(registrations.getAllValues())
                .extracting(AssistantFileSourceRegistration::knowledgePageId)
                .containsExactly(firstPageId, secondPageId);
    }

    @Test
    void extractionFailureLeavesExistingSameNamedArtifactUntouchedAndRemovesStagedUpload() throws Exception {
        Path existingPath = tempDir.resolve("extraction-safe.txt");
        Files.writeString(existingPath, "last-good-content", StandardCharsets.UTF_8);

        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE)))
                .thenThrow(new IllegalStateException("broken parser"));

        StepVerifier.create(service.uploadFile(filePart("extraction-safe.txt")))
                .expectErrorMessage("broken parser")
                .verify();

        assertThat(existingPath).hasContent("last-good-content");
        verify(fileMetadataRepository, never()).save(any(FileMetadata.class));
        assertOnlyArtifact(existingPath);
    }

    @Test
    void metadataFailureDeletesNewUploadOrphan() throws Exception {
        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE)))
                .thenReturn("extracted text");
        when(fileMetadataRepository.save(any(FileMetadata.class)))
                .thenReturn(Mono.error(new IllegalStateException("database unavailable")));

        StepVerifier.create(service.uploadFile(filePart("db-failure.txt")))
                .expectErrorMessage("database unavailable")
                .verify();

        try (var artifacts = Files.list(tempDir)) {
            assertThat(artifacts).isEmpty();
        }
        verifyNoInteractions(knowledgeBaseService);
    }

    @Test
    void knowledgePageFailureDeletesNewUploadOrphan() throws Exception {
        UUID fileId = UUID.randomUUID();
        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE)))
                .thenReturn("extracted text");
        when(fileMetadataRepository.save(any(FileMetadata.class))).thenAnswer(invocation -> {
            FileMetadata metadata = invocation.getArgument(0);
            metadata.setId(fileId);
            return Mono.just(metadata);
        });
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.empty());
        when(knowledgeBaseService.savePage(any(KnowledgePage.class)))
                .thenReturn(Mono.error(new IllegalStateException("page persistence unavailable")));

        StepVerifier.create(service.uploadFile(filePart("page-failure.txt")))
                .expectErrorMessage("page persistence unavailable")
                .verify();

        try (var artifacts = Files.list(tempDir)) {
            assertThat(artifacts).isEmpty();
        }
        verifyNoInteractions(sourceRegistry);
    }

    @Test
    void sourceRegistryFailureRollsBackStagedArtifactBoundary() throws Exception {
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE)))
                .thenReturn("extracted text");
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
        when(sourceRegistry.register(any(AssistantFileSourceRegistration.class)))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(
                        Mono.<AssistantFileSourceReceipt>error(
                                new IllegalStateException("source registry unavailable")
                        )
                ));

        StepVerifier.create(service.uploadFile(filePart("registry-failure.txt")))
                .expectErrorMessage("source registry unavailable")
                .verify();

        try (var artifacts = Files.list(tempDir)) {
            assertThat(artifacts).isEmpty();
        }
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
    void oversizedNewUploadLeavesNoArtifactOrMetadata() throws Exception {
        properties.setMaxFileSizeMb(1);
        FilePart filePart = filePart("oversized.txt", new byte[(int) properties.getMaxFileSizeBytes() + 1]);

        StepVerifier.create(service.uploadFile(filePart))
                .expectError(PayloadTooLargeException.class)
                .verify();

        verify(fileMetadataRepository, never()).save(any(FileMetadata.class));
        verifyNoInteractions(knowledgeBaseService);
        try (var artifacts = Files.list(tempDir)) {
            assertThat(artifacts).isEmpty();
        }
    }

    @Test
    void oversizedFileContentUpdatePreservesOldArtifactAndMetadata() throws Exception {
        properties.setMaxFileSizeMb(1);
        UUID fileId = UUID.randomUUID();
        Path existingPath = tempDir.resolve("existing-update.txt");
        Files.writeString(existingPath, "old-content", StandardCharsets.UTF_8);
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("existing-update.txt")
                .filePath(existingPath.toString())
                .mimeType(MIME_TYPE)
                .fileSize(11L)
                .build();

        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(metadata));

        StepVerifier.create(service.updateFileContent(
                        fileId,
                        "x".repeat((int) properties.getMaxFileSizeBytes() + 1)
                ))
                .expectError(PayloadTooLargeException.class)
                .verify();

        assertThat(Files.readString(existingPath, StandardCharsets.UTF_8)).isEqualTo("old-content");
        assertThat(metadata.getFileSize()).isEqualTo(11L);
        verify(fileMetadataRepository, never()).save(any(FileMetadata.class));
        try (var artifacts = Files.list(tempDir)) {
            assertThat(artifacts.map(path -> path.getFileName().toString()))
                    .containsExactly("existing-update.txt");
        }
    }

    @Test
    void sameNamedUploadDoesNotTouchUnsafeLegacyLocator() throws Exception {
        UUID fileId = UUID.randomUUID();
        Path outsidePath = tempDir.getParent().resolve(UUID.randomUUID() + "-outside-guide.txt").normalize();
        Files.writeString(outsidePath, "outside-last-good", StandardCharsets.UTF_8);
        FilePart filePart = filePart("guide.txt");

        when(contentExtractionService.extractContent(any(Path.class), eq(MIME_TYPE))).thenReturn("updated text");
        when(fileMetadataRepository.save(any(FileMetadata.class))).thenAnswer(invocation -> {
            FileMetadata metadata = invocation.getArgument(0);
            metadata.setId(fileId);
            return Mono.just(metadata);
        });
        when(knowledgePageRepository.findBySourceFileId(fileId)).thenReturn(Mono.empty());
        when(knowledgeBaseService.savePage(any(KnowledgePage.class)))
                .thenAnswer(invocation -> {
                    KnowledgePage page = invocation.getArgument(0);
                    page.setId(UUID.randomUUID());
                    return Mono.just(page);
                });

        try {
            StepVerifier.create(service.uploadFile(filePart))
                    .assertNext(updated -> {
                        assertThat(Path.of(updated.getFilePath()).startsWith(tempDir)).isTrue();
                        assertThat(updated.getFilePath()).isNotEqualTo(outsidePath.toString());
                    })
                    .verifyComplete();

            assertThat(outsidePath).hasContent("outside-last-good");
        } finally {
            Files.deleteIfExists(outsidePath);
        }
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
        ArgumentCaptor<AssistantSourceAccessContext> accessCaptor =
                ArgumentCaptor.forClass(AssistantSourceAccessContext.class);
        verify(sourceRegistry).retireFile(eq(fileId), accessCaptor.capture());
        assertThat(accessCaptor.getValue().username()).isEqualTo(USERNAME);
        assertThat(accessCaptor.getValue().userId()).isEqualTo(USERNAME);
    }

    private FilePart filePart(String filename) {
        return filePart(filename, "raw text".getBytes(StandardCharsets.UTF_8));
    }

    private FilePart filePart(String filename, byte[] content) {
        FilePart filePart = mock(FilePart.class);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);

        when(filePart.filename()).thenReturn(filename);
        when(filePart.headers()).thenReturn(headers);
        when(filePart.content()).thenAnswer(invocation -> Flux.defer(() -> Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(content)
        )));

        return filePart;
    }

    private void assertOnlyArtifact(Path expected) throws Exception {
        try (var artifacts = Files.list(tempDir)) {
            assertThat(artifacts.map(Path::toAbsolutePath))
                    .containsExactly(expected.toAbsolutePath());
        }
    }
}
