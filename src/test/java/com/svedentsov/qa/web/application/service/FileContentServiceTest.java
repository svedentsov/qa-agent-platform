package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.assistant.contract.TestSourceFailureFactory;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.storage.ArtifactStorage;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileContentServiceTest {

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private ContentExtractionService contentExtractionService;

    @Mock
    private ArtifactStorage artifactStorage;

    private FileContentService service;

    @BeforeEach
    void setUp() {
        service = new FileContentService(
                fileMetadataRepository,
                securityContextAccessor,
                contentExtractionService,
                artifactStorage,
                TestSourceFailureFactory.INSTANCE
        );
        lenient().when(artifactStorage.read(
                        anyString(),
                        org.mockito.ArgumentMatchers.<ArtifactStorage.ArtifactReader<Object>>any()
                ))
                .thenAnswer(invocation -> {
                    String storageLocation = invocation.getArgument(0);
                    ArtifactStorage.ArtifactReader<Object> reader = invocation.getArgument(1);
                    return Mono.fromCallable(() -> reader.read(Path.of(storageLocation)));
                });
    }

    @Test
    void authorizesEveryFileAndPreservesRequestedOrder() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileMetadataRepository.findById(firstId)).thenReturn(Mono.just(metadata(firstId, "owner@example.test", "first.txt")));
        when(fileMetadataRepository.findById(secondId)).thenReturn(Mono.just(metadata(secondId, "owner@example.test", "second.txt")));

        StepVerifier.create(service.authorizeExplicitFiles(List.of(secondId, firstId)))
                .assertNext(selection -> {
                    assertThat(selection.owner()).isEqualTo("owner@example.test");
                    assertThat(selection.fileIds()).containsExactly(secondId, firstId);
                })
                .verifyComplete();

        verify(contentExtractionService, never()).extractContent(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(artifactStorage, never()).read(anyString(), any());
    }

    @Test
    void masksCrossUserFileAsNotFoundWithoutReadingContent() {
        UUID fileId = UUID.randomUUID();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("requester@example.test"));
        when(fileMetadataRepository.findById(fileId))
                .thenReturn(Mono.just(metadata(fileId, "other@example.test", "secret.txt")));

        StepVerifier.create(service.getDocuments(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceResolutionException.class);
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.getMessage()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND.publicMessage());
                })
                .verify();

        verify(contentExtractionService, never()).extractContent(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void failsClosedWhenRequestIdentityIsAbsent() {
        UUID fileId = UUID.randomUUID();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.empty());

        StepVerifier.create(service.authorizeExplicitFiles(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verifyNoInteractions(fileMetadataRepository, contentExtractionService);
    }

    @Test
    void reportsMissingFileInsteadOfCompletingEmpty() {
        UUID fileId = UUID.randomUUID();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.empty());

        StepVerifier.create(service.getDocuments(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.retryable()).isFalse();
                })
                .verify();
    }

    @Test
    void reportsExtractionFailureAsRetryableInsteadOfDroppingFile() {
        UUID fileId = UUID.randomUUID();
        FileMetadata metadata = metadata(fileId, "owner@example.test", "broken.txt");
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(metadata));
        when(contentExtractionService.extractContent(Path.of(metadata.getFilePath()), metadata.getMimeType()))
                .thenThrow(new IllegalStateException("disk details must stay internal"));

        StepVerifier.create(service.getDocuments(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.EXTRACTION_FAILED);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.EXTRACTION_FAILED);
                    assertThat(sourceError.retryable()).isTrue();
                    assertThat(sourceError.getMessage()).doesNotContain("disk details");
                })
                .verify();
    }

    @Test
    void returnsAuthorizedRawDocumentsInRequestedOrder() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        FileMetadata first = metadata(firstId, "owner@example.test", "first.txt");
        FileMetadata second = metadata(secondId, "owner@example.test", "second.txt");
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileMetadataRepository.findById(firstId)).thenReturn(Mono.just(first));
        when(fileMetadataRepository.findById(secondId)).thenReturn(Mono.just(second));
        when(contentExtractionService.extractContent(Path.of(first.getFilePath()), first.getMimeType())).thenReturn("first content");
        when(contentExtractionService.extractContent(Path.of(second.getFilePath()), second.getMimeType())).thenReturn("second content");

        StepVerifier.create(service.getDocuments(List.of(secondId, firstId)).collectList())
                .assertNext(documents -> {
                    assertThat(documents).extracting(document -> document.getMetadata().get("file_id"))
                            .containsExactly(secondId.toString(), firstId.toString());
                    assertThat(documents).extracting(document -> document.getText())
                            .containsExactly("second content", "first content");
                })
                .verifyComplete();
    }

    private FileMetadata metadata(UUID id, String owner, String fileName) {
        return FileMetadata.builder()
                .id(id)
                .userName(owner)
                .fileName(fileName)
                .filePath("C:/safe/" + fileName)
                .mimeType("text/plain")
                .fileSize(128L)
                .build();
    }
}
