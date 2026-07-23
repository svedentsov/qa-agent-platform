package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.assistant.contract.TestSourceFailureFactory;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.service.FileContentService;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FastRagDocumentProviderTest {

    @Mock
    private FastRagEligibilityPolicy eligibilityPolicy;
    @Mock
    private KnowledgeBaseService knowledgeBaseService;
    @Mock
    private FileContentService fileContentService;
    @Mock
    private DocumentFtsRepository ftsRepository;
    @Mock
    private SecurityContextAccessor securityContextAccessor;
    @Mock
    private FileMetadataRepository fileMetadataRepository;

    private FastRagDocumentProvider provider;

    @BeforeEach
    void setUp() {
        provider = new FastRagDocumentProvider(
                eligibilityPolicy,
                knowledgeBaseService,
                fileContentService,
                ftsRepository,
                securityContextAccessor,
                TestSourceFailureFactory.INSTANCE,
                fileMetadataRepository,
                true,
                4,
                "knowledge_page,confluence_page,external_research"
        );
        lenient().when(knowledgeBaseService.authorizeExplicitPages(List.of())).thenReturn(Mono.just(
                new KnowledgeBaseService.AuthorizedKnowledgePages(null, List.of())
        ));
    }

    @Test
    void fullFileInventoryIgnoresDeletedInheritedSource() {
        UUID deletedFileId = UUID.randomUUID();
        UUID deletedPageId = UUID.randomUUID();
        UUID currentFileId = UUID.randomUUID();
        RagQueryRequest request = new RagQueryRequest(
                "какие файлы есть в системе?",
                UUID.randomUUID(),
                null,
                4,
                null,
                List.of(deletedFileId),
                List.of(deletedPageId),
                null,
                null
        );
        FileMetadata currentFile = FileMetadata.builder()
                .id(currentFileId)
                .userName("admin")
                .fileName("source_text_4.txt")
                .filePath("uploads/" + currentFileId)
                .mimeType("text/plain")
                .build();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("admin"));
        when(fileMetadataRepository.findByUserNameOrderByCreatedAtDesc("admin"))
                .thenReturn(Flux.just(currentFile));

        StepVerifier.create(provider.resolve(request))
                .assertNext(result -> {
                    assertThat(result.mode()).isEqualTo(FastRagDocumentSet.Mode.FILE_INVENTORY);
                    assertThat(result.documents()).singleElement().satisfies(document -> {
                        assertThat(document.getText()).isEqualTo("Доступный файл: source_text_4.txt");
                        assertThat(document.getMetadata())
                                .containsEntry("source_file_id", currentFileId.toString());
                    });
                })
                .verifyComplete();

        verifyNoInteractions(knowledgeBaseService, fileContentService, ftsRepository);
    }

    @Test
    void marksFileInventoryAsTruncatedWithoutReturningMoreThanOneHundredDocuments() {
        RagQueryRequest request = new RagQueryRequest(
                "какие файлы есть в системе?",
                UUID.randomUUID(),
                null,
                4,
                null,
                List.of(),
                List.of(),
                null,
                null
        );
        List<FileMetadata> files = java.util.stream.IntStream.rangeClosed(1, 101)
                .mapToObj(index -> FileMetadata.builder()
                        .id(UUID.randomUUID())
                        .userName("admin")
                        .fileName("scale-" + index + ".txt")
                        .filePath("uploads/scale-" + index)
                        .mimeType("text/plain")
                        .build())
                .toList();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("admin"));
        when(fileMetadataRepository.findByUserNameOrderByCreatedAtDesc("admin"))
                .thenReturn(Flux.fromIterable(files));

        StepVerifier.create(provider.resolve(request))
                .assertNext(result -> {
                    assertThat(result.mode()).isEqualTo(FastRagDocumentSet.Mode.FILE_INVENTORY);
                    assertThat(result.documents()).hasSize(100);
                    assertThat(result.truncated()).isTrue();
                })
                .verifyComplete();
    }

    @Test
    void authorizesAllFilesAndUsesOwnerScopedIndexedLookupInRequestedOrder() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(secondId, firstId));
        Document secondDocument = indexedDocument(secondId, "second.txt", "second content");
        Document firstDocument = indexedDocument(firstId, "first.txt", "first content");
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);
        when(fileContentService.authorizeExplicitFiles(List.of(secondId, firstId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(secondId, firstId))
        ));
        when(ftsRepository.findIndexedByExplicitSources(
                List.of(),
                List.of(secondId, firstId),
                8,
                request.query(),
                "owner@example.test"
        )).thenReturn(Mono.just(List.of(secondDocument, firstDocument)));

        StepVerifier.create(provider.resolve(request))
                .assertNext(result -> {
                    assertThat(result.mode()).isEqualTo(FastRagDocumentSet.Mode.EXPLICIT_INDEXED);
                    assertThat(result.documents()).extracting(document -> document.getMetadata().get("source_file_id"))
                            .containsExactly(secondId.toString(), firstId.toString());
                })
                .verifyComplete();

        verify(ftsRepository, never()).findIndexedByExplicitSources(
                List.of(), List.of(secondId, firstId), 8, request.query()
        );
        verify(fileContentService, never()).getDocuments(List.of(secondId, firstId));
    }

    @Test
    void rejectsCrossUserFileBeforeIndexedOrRawReadAndMasksFailure() {
        UUID fileId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(fileId));
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.error(
                new SourceResolutionException(SourceFailureCode.SOURCE_FORBIDDEN, fileId)
        ));

        StepVerifier.create(provider.resolve(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verifyNoInteractions(ftsRepository);
        verify(fileContentService, never()).getDocuments(List.of(fileId));
    }

    @Test
    void failsWhenAuthorizedFileHasNeitherIndexedNorRawContent() {
        UUID fileId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(fileId));
        allow(request, fileId);
        when(ftsRepository.findIndexedByExplicitSources(
                List.of(), List.of(fileId), 4, request.query(), "owner@example.test"
        )).thenReturn(Mono.just(List.of()));
        when(fileContentService.getDocuments(List.of(fileId))).thenReturn(Flux.empty());

        StepVerifier.create(provider.resolve(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.retryable()).isFalse();
                })
                .verify();
    }

    @Test
    void propagatesTypedRawReadFailureInsteadOfReturningEmptyDocumentSet() {
        UUID fileId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(fileId));
        allow(request, fileId);
        SourceResolutionException readFailure = new SourceResolutionException(
                SourceFailureCode.EXTRACTION_FAILED,
                fileId,
                new IllegalStateException("private storage details")
        );
        when(ftsRepository.findIndexedByExplicitSources(
                List.of(), List.of(fileId), 4, request.query(), "owner@example.test"
        )).thenReturn(Mono.just(List.of()));
        when(fileContentService.getDocuments(List.of(fileId))).thenReturn(Flux.error(readFailure));

        StepVerifier.create(provider.resolve(request))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(readFailure))
                .verify();
    }

    @Test
    void reportsMissingExplicitKnowledgePageInsteadOfEmptyDocumentSet() {
        UUID pageId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(), List.of(pageId));
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.error(
                new SourceResolutionException(SourceFailureCode.SOURCE_NOT_FOUND, pageId)
        ));

        StepVerifier.create(provider.resolve(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.sourceId()).isEqualTo(pageId);
                })
                .verify();

        verifyNoInteractions(ftsRepository);
    }

    @Test
    void reportsExplicitKnowledgeProviderFailureAsRetryable() {
        UUID pageId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(), List.of(pageId));
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.error(
                new SourceResolutionException(
                        SourceFailureCode.SOURCE_NOT_READY,
                        pageId,
                        new IllegalStateException("private database details")
                )
        ));

        StepVerifier.create(provider.resolve(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_READY);
                    assertThat(sourceError.retryable()).isTrue();
                    assertThat(sourceError.getMessage()).doesNotContain("database details");
                })
                .verify();
    }

    @Test
    void ownerScopedLinkedKnowledgePageUsesCanonicalOwnerScopedFts() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(), List.of(pageId));
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("owned-file.txt")
                .content("owned knowledge content")
                .status("SUCCESS")
                .sourceFileId(fileId)
                .sourceOwnerId("owner@example.test")
                .build();
        KnowledgeBaseService.AuthorizedKnowledgePages selection =
                new KnowledgeBaseService.AuthorizedKnowledgePages("owner@example.test", List.of(page));
        Document indexed = new Document("owned knowledge content", Map.of(
                "source", "owned-file.txt",
                "page_id", pageId.toString(),
                "source_file_id", fileId.toString(),
                "doc_type", "user_file"
        ));
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.just(selection));
        when(knowledgeBaseService.getDocuments(List.of(pageId))).thenReturn(Flux.just(indexed));
        when(ftsRepository.findIndexedByExplicitSources(
                List.of(pageId), List.of(), 4, request.query(), "owner@example.test"
        )).thenReturn(Mono.just(List.of(indexed)));

        StepVerifier.create(provider.resolve(request))
                .assertNext(result -> {
                    assertThat(result.mode()).isEqualTo(FastRagDocumentSet.Mode.EXPLICIT_INDEXED);
                    assertThat(result.documents()).singleElement().satisfies(document ->
                            assertThat(document.getMetadata())
                                    .containsEntry("page_id", pageId.toString())
                                    .containsEntry("source_file_id", fileId.toString()));
                })
                .verifyComplete();
    }

    @Test
    void rejectsForeignLinkedKnowledgePageBeforeFtsOrFallback() {
        UUID pageId = UUID.randomUUID();
        RagQueryRequest request = request(List.of(), List.of(pageId));
        SourceResolutionException forbidden = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                pageId
        );
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.error(forbidden));

        StepVerifier.create(provider.resolve(request))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isSameAs(forbidden);
                    assertThat(((SourceResolutionException) error).publicFailure().code())
                            .isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verifyNoInteractions(ftsRepository);
        verify(knowledgeBaseService, never()).getDocuments(org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void rejectsNullExplicitKnowledgePageBeforeAnyLookup() {
        RagQueryRequest request = request(List.of(), Collections.singletonList(null));
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);

        StepVerifier.create(provider.resolve(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.sourceId()).isNull();
                })
                .verify();

        verifyNoInteractions(knowledgeBaseService, fileContentService, ftsRepository);
    }

    private void allow(RagQueryRequest request, UUID fileId) {
        when(eligibilityPolicy.isExplicitSourceEligible(request)).thenReturn(true);
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(fileId))
        ));
    }

    private RagQueryRequest request(List<UUID> fileIds) {
        return request(fileIds, List.of());
    }

    private RagQueryRequest request(List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return new RagQueryRequest(
                "What is configured in the selected file?",
                UUID.randomUUID(),
                null,
                4,
                null,
                fileIds,
                knowledgePageIds,
                null,
                null
        );
    }

    private Document indexedDocument(UUID fileId, String source, String text) {
        return new Document(text, Map.of(
                "source", source,
                "source_file_id", fileId.toString(),
                "file_id", fileId.toString(),
                "doc_type", "user_file"
        ));
    }
}
