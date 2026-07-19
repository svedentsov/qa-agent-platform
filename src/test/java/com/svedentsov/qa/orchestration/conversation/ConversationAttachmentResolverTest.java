package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.web.application.service.FileContentService;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ConversationAttachmentResolverTest {

    private FileMetadataRepository fileMetadataRepository;
    private FileContentService fileContentService;
    private KnowledgeBaseService knowledgeBaseService;
    private ConversationAttachmentResolver resolver;

    @BeforeEach
    void setUp() {
        fileMetadataRepository = mock(FileMetadataRepository.class);
        fileContentService = mock(FileContentService.class);
        knowledgeBaseService = mock(KnowledgeBaseService.class);
        resolver = new ConversationAttachmentResolver(
                fileMetadataRepository,
                fileContentService,
                knowledgeBaseService
        );
    }

    @Test
    void resolvesAuthorizedFilesThenPagesAsImmutableSnapshots() {
        UUID firstFileId = UUID.randomUUID();
        UUID secondFileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        List<UUID> fileIds = List.of(firstFileId, secondFileId);
        when(fileContentService.authorizeExplicitFiles(fileIds)).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", fileIds)
        ));
        when(fileMetadataRepository.findById(firstFileId)).thenReturn(Mono.just(
                file(firstFileId, "owner@example.test", "first.txt")
        ));
        when(fileMetadataRepository.findById(secondFileId)).thenReturn(Mono.just(
                file(secondFileId, "owner@example.test", "second.txt")
        ));
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("page title")
                .content("page content")
                .build();
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.just(
                new KnowledgeBaseService.AuthorizedKnowledgePages(null, List.of(page))
        ));

        StepVerifier.create(resolver.resolve(fileIds, List.of(pageId)))
                .assertNext(attachments -> {
                    assertThat(attachments).containsExactly(
                            attachment(firstFileId, "first.txt", "FILE"),
                            attachment(secondFileId, "second.txt", "FILE"),
                            attachment(pageId, "page title", "KNOWLEDGE")
                    );
                    assertThatThrownBy(() -> attachments.add(Map.of()))
                            .isInstanceOf(UnsupportedOperationException.class);
                    assertThatThrownBy(() -> attachments.getFirst().put("name", "changed"))
                            .isInstanceOf(UnsupportedOperationException.class);
                })
                .verifyComplete();

        InOrder aclBeforeMetadata = inOrder(fileContentService, fileMetadataRepository);
        aclBeforeMetadata.verify(fileContentService).authorizeExplicitFiles(fileIds);
        aclBeforeMetadata.verify(fileMetadataRepository).findById(firstFileId);
        aclBeforeMetadata.verify(fileMetadataRepository).findById(secondFileId);
    }

    @Test
    void authorizationFailureStopsBeforeMetadataAndDoesNotLeakSourceDetails() {
        UUID fileId = UUID.randomUUID();
        SourceResolutionException forbidden = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                fileId
        );
        when(fileContentService.authorizeExplicitFiles(List.of(fileId)))
                .thenReturn(Mono.error(forbidden));

        StepVerifier.create(resolver.resolveFiles(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isSameAs(forbidden);
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.getMessage()).doesNotContain(fileId.toString());
                })
                .verify();

        verify(fileMetadataRepository, never()).findById(fileId);
        verifyNoInteractions(knowledgeBaseService);
    }

    @Test
    void metadataFailureIsMappedToRetryableSourceNotReady() {
        UUID fileId = UUID.randomUUID();
        IllegalStateException databaseFailure = new IllegalStateException("database unavailable");
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(fileId))
        ));
        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.error(databaseFailure));

        StepVerifier.create(resolver.resolveFiles(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_READY);
                    assertThat(sourceError.getCause()).isSameAs(databaseFailure);
                })
                .verify();
    }

    @Test
    void missingAuthorizedMetadataFailsAsSourceNotFound() {
        UUID fileId = UUID.randomUUID();
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(fileId))
        ));
        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.empty());

        StepVerifier.create(resolver.resolveFiles(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.sourceId()).isEqualTo(fileId);
                })
                .verify();
    }

    @Test
    void ownershipChangeAfterAuthorizationFailsClosedWithoutFilenameLeak() {
        UUID fileId = UUID.randomUUID();
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(fileId))
        ));
        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(
                file(fileId, "other@example.test", "private-name.txt")
        ));

        StepVerifier.create(resolver.resolveFiles(List.of(fileId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.getMessage()).doesNotContain("private-name");
                })
                .verify();
    }

    @Test
    void nullExplicitIdRetainsAuthoritativeFailClosedError() {
        List<UUID> ids = Arrays.asList((UUID) null);
        SourceResolutionException notFound = new SourceResolutionException(
                SourceFailureCode.SOURCE_NOT_FOUND,
                null
        );
        when(fileContentService.authorizeExplicitFiles(ids)).thenReturn(Mono.error(notFound));

        StepVerifier.create(resolver.resolveFiles(ids))
                .expectErrorMatches(error -> error == notFound)
                .verify();

        verifyNoInteractions(fileMetadataRepository);
    }

    @Test
    void pageAuthorizationFailureIsPropagatedBeforeAnyTitleIsExposed() {
        UUID pageId = UUID.randomUUID();
        SourceResolutionException forbidden = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                pageId
        );
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId)))
                .thenReturn(Mono.error(forbidden));

        StepVerifier.create(resolver.resolvePages(List.of(pageId)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isSameAs(forbidden);
                    assertThat(error.getMessage()).doesNotContain("private-page-title");
                })
                .verify();

        verifyNoInteractions(fileMetadataRepository, fileContentService);
    }

    @Test
    void emptySelectionIsImmutableAndSkipsAllDependencies() {
        StepVerifier.create(resolver.resolve(null, List.of()))
                .assertNext(attachments -> {
                    assertThat(attachments).isEmpty();
                    assertThatThrownBy(() -> attachments.add(Map.of()))
                            .isInstanceOf(UnsupportedOperationException.class);
                })
                .verifyComplete();

        verifyNoInteractions(fileMetadataRepository, fileContentService, knowledgeBaseService);
    }

    private static FileMetadata file(UUID id, String owner, String name) {
        return FileMetadata.builder()
                .id(id)
                .userName(owner)
                .fileName(name)
                .filePath(name)
                .mimeType("text/plain")
                .fileSize(1L)
                .build();
    }

    private static Map<String, String> attachment(UUID id, String name, String type) {
        return Map.of("id", id.toString(), "name", name, "type", type);
    }
}
