package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceFileRetirementService;
import com.svedentsov.qa.orchestration.runtime.source.SourceGrantService;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.orchestration.runtime.source.SourceTombstoneLookupService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.service.FileContentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeBaseServiceTest {

    @Mock
    private KnowledgePageRepository repository;

    @Mock
    private KnowledgePageTreeNodeRepository treeNodeRepository;

    @Mock
    private IndexingPipelineService indexingPipelineService;

    @Mock
    private FileContentService fileContentService;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private SourceGrantService sourceGrantService;

    @Mock
    private SourceFileRetirementService sourceRetirementService;

    @Mock
    private SourceTombstoneLookupService sourceTombstoneLookupService;

    private KnowledgeBaseService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeBaseService(
                repository,
                treeNodeRepository,
                indexingPipelineService,
                fileContentService,
                securityContextAccessor,
                sourceGrantService,
                sourceRetirementService,
                sourceTombstoneLookupService
        );
        lenient().when(securityContextAccessor.getCurrentUsername())
                .thenReturn(Mono.just("owner@example.test"));
        lenient().when(securityContextAccessor.getCurrentUserId())
                .thenReturn(Mono.just("5dc53597-b4a5-498c-a39c-964affb284e4"));
        lenient().when(securityContextAccessor.getCurrentRoles())
                .thenReturn(Mono.just(List.of("ROLE_ADMIN")));
        lenient().when(sourceGrantService.canReadKnowledgePage(any(), any()))
                .thenReturn(Mono.just(false));
        lenient().when(sourceGrantService.canManageKnowledgePage(any(), any()))
                .thenReturn(Mono.just(false));
        lenient().when(sourceGrantService.syncKnowledgePageSpace(any(), any(), any()))
                .thenReturn(Mono.empty());
        lenient().when(sourceGrantService.registerManualKnowledgePageSource(any(), any(), any()))
                .thenReturn(Mono.empty());
        lenient().when(sourceRetirementService.retireKnowledgePage(any(), any()))
                .thenReturn(Mono.empty());
        lenient().when(sourceTombstoneLookupService.classifyMissingKnowledgePage(any()))
                .thenReturn(Mono.just(SourceFailureCode.SOURCE_NOT_FOUND));
        lenient().when(indexingPipelineService.delete(any()))
                .thenReturn(Mono.empty());
    }

    @Test
    void uiListAndReadHidePrivatePagesOwnedByAnotherPrincipal() {
        UUID ownedId = UUID.randomUUID();
        UUID foreignId = UUID.randomUUID();
        UUID globalId = UUID.randomUUID();
        KnowledgePage owned = KnowledgePage.builder()
                .id(ownedId).title("Owned").sourceOwnerId("owner@example.test").build();
        KnowledgePage foreign = KnowledgePage.builder()
                .id(foreignId).title("Foreign secret title").sourceOwnerId("foreign@example.test").build();
        KnowledgePage global = KnowledgePage.builder()
                .id(globalId).title("Legacy global").build();
        when(repository.findAllByOrderByUpdatedAtDesc()).thenReturn(Flux.just(foreign, owned, global));
        when(repository.findById(foreignId)).thenReturn(Mono.just(foreign));

        StepVerifier.create(service.getAllPages())
                .expectNext(owned, global)
                .verifyComplete();
        StepVerifier.create(service.getPage(foreignId))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(com.svedentsov.qa.shared.exception.ResourceNotFoundException.class)
                        .hasMessageNotContaining("Foreign secret title"))
                .verify();
    }

    @Test
    void spaceMembershipAllowsReadOnlyAccessToPrivateManualPage() {
        UUID pageId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .spaceId(spaceId)
                .ownerUserId(UUID.randomUUID())
                .title("Space member page")
                .content("membership content")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(page));
        when(sourceGrantService.canReadKnowledgePage(
                pageId,
                "5dc53597-b4a5-498c-a39c-964affb284e4"
        )).thenReturn(Mono.just(true));

        StepVerifier.create(service.getPage(pageId))
                .expectNext(page)
                .verifyComplete();

        StepVerifier.create(service.canEditPage(page))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    void newManualPageIsPrivateToAuthenticatedCreator() {
        KnowledgePage page = KnowledgePage.builder()
                .title("Private manual page")
                .content("private content")
                .build();
        when(repository.save(any(KnowledgePage.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.savePage(page))
                .assertNext(saved -> assertThat(saved.getOwnerUserId())
                        .isEqualTo(UUID.fromString("5dc53597-b4a5-498c-a39c-964affb284e4")))
                .verifyComplete();
    }

    @Test
    void foreignPrincipalCannotMutateOrDeletePrivatePage() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage foreign = KnowledgePage.builder()
                .id(pageId)
                .title("Foreign")
                .content("secret")
                .sourceOwnerId("foreign@example.test")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(foreign));

        StepVerifier.create(service.updatePageTitle(pageId, "stolen"))
                .expectError(com.svedentsov.qa.shared.exception.ResourceNotFoundException.class)
                .verify();
        StepVerifier.create(service.deletePage(pageId))
                .expectError(com.svedentsov.qa.shared.exception.ResourceNotFoundException.class)
                .verify();

        verify(repository, never()).save(any(KnowledgePage.class));
        verify(repository, never()).deleteById(pageId);
        verify(indexingPipelineService, never()).cancelIndexing(any());
    }

    @Test
    void deletingManualPageRetiresCanonicalSourceBeforeRemovingPage() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Manual page")
                .content("content")
                .ownerUserId(UUID.fromString("5dc53597-b4a5-498c-a39c-964affb284e4"))
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(page));
        when(repository.deleteById(pageId)).thenReturn(Mono.empty());
        when(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", pageId)).thenReturn(Mono.just(1));

        StepVerifier.create(service.deletePage(pageId)).verifyComplete();

        verify(sourceRetirementService).retireKnowledgePage(eq(pageId), any());
        verify(repository).deleteById(pageId);
    }

    @Test
    void deletingDerivedPageDoesNotRetireItsFileBackedSource() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Derived page")
                .content("content")
                .sourceFileId(UUID.randomUUID())
                .sourceOwnerId("owner@example.test")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(page));
        when(repository.deleteById(pageId)).thenReturn(Mono.empty());
        when(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", pageId)).thenReturn(Mono.just(1));

        StepVerifier.create(service.deletePage(pageId)).verifyComplete();

        verify(sourceRetirementService, never()).retireKnowledgePage(any(), any());
        verify(repository).deleteById(pageId);
    }

    @Test
    void savePageSetsSafeDefaultsForNewManualPage() {
        UUID spaceId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .title("Manual page")
                .content("Manual content")
                .spaceId(spaceId)
                .build();

        when(repository.save(any(KnowledgePage.class))).thenAnswer(invocation -> {
            KnowledgePage saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return Mono.just(saved);
        });

        StepVerifier.create(service.savePage(page))
                .assertNext(saved -> {
                    assertThat(saved.getSourceFileId()).isNull();
                    assertThat(saved.getStatus()).isEqualTo("PENDING");
                    assertThat(saved.getErrorMessage()).isNull();
                })
                .verifyComplete();

        verify(sourceGrantService).registerManualKnowledgePageSource(
                page.getId(),
                "5dc53597-b4a5-498c-a39c-964affb284e4",
                "owner@example.test"
        );

        verify(indexingPipelineService, never()).process(any());
    }

    @Test
    void savePageAllowsNewManualPageWithoutSpace() {
        KnowledgePage page = KnowledgePage.builder()
                .title("Manual page")
                .content("Manual content")
                .build();

        when(repository.save(any(KnowledgePage.class))).thenAnswer(invocation -> {
            KnowledgePage saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return Mono.just(saved);
        });

        StepVerifier.create(service.savePage(page))
                .assertNext(saved -> {
                    assertThat(saved.getSpaceId()).isNull();
                    assertThat(saved.getStatus()).isEqualTo("PENDING");
                })
                .verifyComplete();

        verify(indexingPipelineService, never()).process(any());
    }

    @Test
    void savePagePreservesSourceFileWhenEditorPayloadOmitsIt() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        KnowledgePage existing = KnowledgePage.builder()
                .id(pageId)
                .title("Original")
                .content("Original content")
                .editRevision(3L)
                .sourceFileId(fileId)
                .changeDescription("Imported from file")
                .build();
        KnowledgePage incoming = KnowledgePage.builder()
                .id(pageId)
                .title("Edited")
                .content("Edited content")
                .editRevision(3L)
                .build();

        when(repository.findById(pageId)).thenReturn(Mono.just(existing));
        when(repository.save(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.savePage(incoming))
                .assertNext(saved -> {
                    assertThat(saved.getTitle()).isEqualTo("Edited");
                    assertThat(saved.getContent()).isEqualTo("Edited content");
                    assertThat(saved.getSourceFileId()).isEqualTo(fileId);
                    assertThat(saved.getChangeDescription()).isEqualTo("Imported from file");
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgePage> savedCaptor = ArgumentCaptor.forClass(KnowledgePage.class);
        verify(repository).save(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getStatus()).isEqualTo("PENDING");
        verify(sourceGrantService, never()).registerManualKnowledgePageSource(any(), any(), any());
        verify(indexingPipelineService, never()).process(any());
    }

    @Test
    void savePageRejectsStaleOrMissingEditRevisionWithoutWriting() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage existing = KnowledgePage.builder()
                .id(pageId)
                .title("Current")
                .content("Committed content")
                .editRevision(8L)
                .build();
        KnowledgePage stale = KnowledgePage.builder()
                .id(pageId)
                .title("Stale")
                .content("Stale draft")
                .editRevision(7L)
                .build();
        KnowledgePage missing = KnowledgePage.builder()
                .id(pageId)
                .title("Missing revision")
                .content("Unversioned draft")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(existing));

        StepVerifier.create(service.savePage(stale))
                .expectErrorSatisfies(this::assertEditConflict)
                .verify();
        StepVerifier.create(service.savePage(missing))
                .expectErrorSatisfies(this::assertEditConflict)
                .verify();

        assertThat(existing.getTitle()).isEqualTo("Current");
        assertThat(existing.getContent()).isEqualTo("Committed content");
        verify(repository, never()).save(any(KnowledgePage.class));
    }

    @Test
    void savePageMapsRepositoryOptimisticLockFailureToVisibleConflict() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage existing = KnowledgePage.builder()
                .id(pageId)
                .title("Current")
                .content("Committed content")
                .editRevision(8L)
                .build();
        KnowledgePage incoming = KnowledgePage.builder()
                .id(pageId)
                .title("Concurrent")
                .content("Concurrent draft")
                .editRevision(8L)
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(existing));
        when(repository.save(existing)).thenReturn(Mono.error(
                new OptimisticLockingFailureException("concurrent update")
        ));

        StepVerifier.create(service.savePage(incoming))
                .expectErrorSatisfies(this::assertEditConflict)
                .verify();
    }

    private void assertEditConflict(Throwable error) {
        assertThat(error).isInstanceOf(ResponseStatusException.class);
        ResponseStatusException conflict = (ResponseStatusException) error;
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getReason())
                .contains("изменена в другой вкладке")
                .contains("не сохранены");
    }

    @Test
    void updatePageSpaceMovesPageAndDropsOldTreeNode() {
        UUID pageId = UUID.randomUUID();
        UUID oldSpaceId = UUID.randomUUID();
        UUID newSpaceId = UUID.randomUUID();
        KnowledgePage existing = KnowledgePage.builder()
                .id(pageId)
                .title("Page")
                .content("Content")
                .spaceId(oldSpaceId)
                .build();

        when(repository.findById(pageId)).thenReturn(Mono.just(existing));
        when(repository.save(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", pageId)).thenReturn(Mono.just(1));

        StepVerifier.create(service.updatePageSpace(pageId, newSpaceId))
                .assertNext(saved -> assertThat(saved.getSpaceId()).isEqualTo(newSpaceId))
                .verifyComplete();

        verify(treeNodeRepository).deleteByItemTypeAndItemId("PAGE", pageId);
        verify(sourceGrantService).syncKnowledgePageSpace(pageId, newSpaceId, "owner@example.test");
        verify(indexingPipelineService, never()).process(any());
    }

    @Test
    void authorizesOwnedLinkedAndGlobalPagesInExactRequestOrder() {
        UUID globalPageId = UUID.randomUUID();
        UUID linkedPageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        KnowledgePage globalPage = KnowledgePage.builder()
                .id(globalPageId)
                .title("Global")
                .content("global content")
                .build();
        KnowledgePage linkedPage = KnowledgePage.builder()
                .id(linkedPageId)
                .title("Owned")
                .content("owned content")
                .sourceFileId(fileId)
                .sourceOwnerId("owner@example.test")
                .build();
        when(repository.findById(linkedPageId)).thenReturn(Mono.just(linkedPage));
        when(repository.findById(globalPageId)).thenReturn(Mono.just(globalPage));
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(fileId))
        ));

        StepVerifier.create(service.authorizeExplicitPages(List.of(linkedPageId, globalPageId)))
                .assertNext(selection -> {
                    assertThat(selection.owner()).isEqualTo("owner@example.test");
                    assertThat(selection.pageIds()).containsExactly(linkedPageId, globalPageId);
                })
                .verifyComplete();

        verify(repository, times(2)).findById(linkedPageId);
        verify(repository, times(2)).findById(globalPageId);
        verify(fileContentService, times(2)).authorizeExplicitFiles(List.of(fileId));
    }

    @Test
    void linkedPageFallbackCarriesPrivateFileMetadata() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("private-file.txt")
                .content("private content")
                .status("SUCCESS")
                .sourceFileId(fileId)
                .sourceOwnerId("owner@example.test")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(page));
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(fileId))
        ));

        StepVerifier.create(service.getDocuments(List.of(pageId)))
                .assertNext(document -> {
                    assertThat(document.getText()).isEqualTo("private content");
                    assertThat(document.getMetadata())
                            .containsEntry("doc_type", "user_file")
                            .containsEntry("source_file_id", fileId.toString())
                            .containsEntry("file_id", fileId.toString())
                            .containsEntry("source_owner_id", "owner@example.test");
                })
                .verifyComplete();
    }

    @Test
    void standalonePageRemainsGlobalWithoutResolvingIdentity() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Global")
                .content("global content")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(page));

        StepVerifier.create(service.authorizeExplicitPages(List.of(pageId)))
                .assertNext(selection -> {
                    assertThat(selection.owner()).isNull();
                    assertThat(selection.pageIds()).containsExactly(pageId);
                })
                .verifyComplete();

        verifyNoInteractions(fileContentService, securityContextAccessor);
    }

    @Test
    void ownerCannotReadCachedPrivatePageAfterSourceFileWasDeleted() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage orphanedPrivatePage = KnowledgePage.builder()
                .id(pageId)
                .title("deleted-source-title")
                .content("cached private content")
                .sourceOwnerId("owner@example.test")
                .sourceFileId(null)
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(orphanedPrivatePage));
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));

        StepVerifier.create(service.getDocuments(List.of(pageId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_GONE);
                    assertThat(sourceError.sourceId()).isEqualTo(pageId);
                    assertThat(sourceError.getMessage()).doesNotContain("cached private content");
                })
                .verify();

        verifyNoInteractions(fileContentService);
    }

    @Test
    void foreignUserCannotDistinguishOrphanedPrivatePageFromMissingSource() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage orphanedPrivatePage = KnowledgePage.builder()
                .id(pageId)
                .title("deleted-source-title")
                .content("cached private content")
                .sourceOwnerId("owner@example.test")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(orphanedPrivatePage));
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("foreign@example.test"));

        StepVerifier.create(service.getDocuments(List.of(pageId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verifyNoInteractions(fileContentService);
    }

    @Test
    void mixedSelectionWithForeignLinkedPageFailsClosedWithoutPartialContent() {
        UUID globalPageId = UUID.randomUUID();
        UUID foreignPageId = UUID.randomUUID();
        KnowledgePage globalPage = KnowledgePage.builder()
                .id(globalPageId)
                .title("Global")
                .content("global content")
                .build();
        KnowledgePage foreignPage = KnowledgePage.builder()
                .id(foreignPageId)
                .title("foreign-secret-title")
                .content("foreign secret content")
                .sourceFileId(UUID.randomUUID())
                .sourceOwnerId("foreign@example.test")
                .build();
        when(repository.findById(globalPageId)).thenReturn(Mono.just(globalPage));
        when(repository.findById(foreignPageId)).thenReturn(Mono.just(foreignPage));
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("requester@example.test"));

        StepVerifier.create(service.getDocuments(List.of(globalPageId, foreignPageId)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceResolutionException.class);
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.getMessage()).doesNotContain("foreign-secret-title");
                })
                .verify();

        verifyNoInteractions(fileContentService);
    }

    @Test
    void nullAndMissingPageIdsFailWithTypedOpaqueErrors() {
        UUID missingPageId = UUID.randomUUID();
        when(repository.findById(missingPageId)).thenReturn(Mono.empty());

        StepVerifier.create(service.authorizeExplicitPages(List.of(missingPageId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.sourceId()).isEqualTo(missingPageId);
                })
                .verify();

        StepVerifier.create(service.authorizeExplicitPages(java.util.Arrays.asList((UUID) null)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(SourceResolutionException.class))
                .verify();
    }

    @Test
    void missingDeletedPageUsesDurableTombstoneClassification() {
        UUID deletedPageId = UUID.randomUUID();
        when(repository.findById(deletedPageId)).thenReturn(Mono.empty());
        when(sourceTombstoneLookupService.classifyMissingKnowledgePage(deletedPageId))
                .thenReturn(Mono.just(SourceFailureCode.SOURCE_GONE));

        StepVerifier.create(service.authorizeExplicitPages(List.of(deletedPageId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_GONE);
                    assertThat(sourceError.sourceId()).isEqualTo(deletedPageId);
                })
                .verify();
    }

    @Test
    void pageLineageChangeBetweenAuthorizationReadsFailsRetryably() {
        UUID pageId = UUID.randomUUID();
        UUID firstFileId = UUID.randomUUID();
        UUID changedFileId = UUID.randomUUID();
        KnowledgePage initial = KnowledgePage.builder()
                .id(pageId)
                .title("Private")
                .content("private content")
                .sourceFileId(firstFileId)
                .sourceOwnerId("owner@example.test")
                .build();
        KnowledgePage changed = KnowledgePage.builder()
                .id(pageId)
                .title("Private")
                .content("private content")
                .sourceFileId(changedFileId)
                .sourceOwnerId("owner@example.test")
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(initial), Mono.just(changed));
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileContentService.authorizeExplicitFiles(List.of(firstFileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(firstFileId))
        ));

        StepVerifier.create(service.authorizeExplicitPages(List.of(pageId)))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_READY);
                    assertThat(sourceError.retryable()).isTrue();
                })
                .verify();

        verify(fileContentService, never()).authorizeExplicitFiles(List.of(changedFileId));
    }

    @Test
    void sourceDeletionBetweenAuthorizationReadsFailsAsGone() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        KnowledgePage initial = KnowledgePage.builder()
                .id(pageId)
                .title("Private")
                .content("private content")
                .sourceFileId(fileId)
                .sourceOwnerId("owner@example.test")
                .build();
        KnowledgePage deletedSourceSnapshot = KnowledgePage.builder()
                .id(pageId)
                .title("Private")
                .content("private content")
                .sourceOwnerId("owner@example.test")
                .build();
        when(repository.findById(pageId))
                .thenReturn(Mono.just(initial), Mono.just(deletedSourceSnapshot));
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("owner@example.test"));
        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.just(
                new FileContentService.AuthorizedFiles("owner@example.test", List.of(fileId))
        ));

        StepVerifier.create(service.getDocuments(List.of(pageId)))
                .expectErrorSatisfies(error -> assertThat(((SourceResolutionException) error).internalCode())
                        .isEqualTo(SourceFailureCode.SOURCE_GONE))
                .verify();
    }

    @Test
    void reindexFileBackedPageUsesUserFileVectorMetadata() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("source-file.txt")
                .content("File backed content")
                .sourceFileId(fileId)
                .sourceOwnerId("owner@example.test")
                .build();

        when(repository.findById(pageId)).thenReturn(Mono.just(page));
        when(repository.save(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(indexingPipelineService.process(any(IndexingRequest.class))).thenReturn(Mono.empty());
        when(repository.updateStatus(pageId, "SUCCESS", null)).thenReturn(Mono.just(1));

        StepVerifier.create(service.reindexPages(java.util.List.of(pageId)))
                .expectNext(page)
                .verifyComplete();

        ArgumentCaptor<IndexingRequest> requestCaptor = ArgumentCaptor.forClass(IndexingRequest.class);
        verify(indexingPipelineService, timeout(500)).process(requestCaptor.capture());
        IndexingRequest request = requestCaptor.getValue();
        assertThat(request.metadata()).containsEntry("doc_type", "user_file");
        assertThat(request.metadata()).containsEntry("source_file_id", fileId.toString());
        assertThat(request.metadata()).containsEntry("file_id", fileId.toString());
        assertThat(request.metadata()).containsEntry("source_owner_id", "owner@example.test");
        assertThat(request.metadata()).containsEntry("source", "source-file.txt");
    }

    @Test
    void reindexManualPageKeepsKnowledgePageVectorMetadata() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Manual page")
                .content("Manual content")
                .build();

        when(repository.findById(pageId)).thenReturn(Mono.just(page));
        when(repository.save(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(indexingPipelineService.process(any(IndexingRequest.class))).thenReturn(Mono.empty());
        when(repository.updateStatus(pageId, "SUCCESS", null)).thenReturn(Mono.just(1));

        StepVerifier.create(service.reindexPages(java.util.List.of(pageId)))
                .expectNext(page)
                .verifyComplete();

        ArgumentCaptor<IndexingRequest> requestCaptor = ArgumentCaptor.forClass(IndexingRequest.class);
        verify(indexingPipelineService, timeout(500)).process(requestCaptor.capture());
        assertThat(requestCaptor.getValue().metadata())
                .containsEntry("doc_type", "knowledge_page")
                .doesNotContainKey("source_file_id");
    }

    @Test
    void ownerCanTransferAFileBackedPageUsingImmutableActorIdentity() {
        UUID pageId = UUID.randomUUID();
        UUID actorUserId = UUID.fromString("5dc53597-b4a5-498c-a39c-964affb284e4");
        UUID targetUserId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Transfer source")
                .sourceFileId(UUID.randomUUID())
                .sourceOwnerId("owner@example.test")
                .ownerUserId(actorUserId)
                .build();
        SourceGrantService.OwnershipTransferView transferred =
                new SourceGrantService.OwnershipTransferView(
                        targetUserId,
                        "target@example.test",
                        "Target",
                        OffsetDateTime.parse("2026-07-20T12:45:00Z")
                );

        when(repository.findById(pageId)).thenReturn(Mono.just(page));
        when(sourceGrantService.canManageKnowledgePage(pageId, "owner@example.test"))
                .thenReturn(Mono.just(true));
        when(sourceGrantService.transferKnowledgePageOwnership(
                pageId,
                "owner@example.test",
                actorUserId.toString(),
                "target@example.test"
        )).thenReturn(Mono.just(transferred));

        StepVerifier.create(service.transferPageOwnership(pageId, "target@example.test"))
                .expectNext(transferred)
                .verifyComplete();

        verify(sourceGrantService).transferKnowledgePageOwnership(
                pageId,
                "owner@example.test",
                actorUserId.toString(),
                "target@example.test"
        );
    }

    @Test
    void nonOwnerCannotProbeOrTransferAFileBackedPage() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Foreign private source")
                .sourceFileId(UUID.randomUUID())
                .sourceOwnerId("foreign@example.test")
                .ownerUserId(UUID.randomUUID())
                .build();
        when(repository.findById(pageId)).thenReturn(Mono.just(page));

        StepVerifier.create(service.transferPageOwnership(pageId, "target@example.test"))
                .expectError(com.svedentsov.qa.shared.exception.ResourceNotFoundException.class)
                .verify();

        verify(sourceGrantService, never()).transferKnowledgePageOwnership(any(), any(), any(), any());
    }
}
