package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeBaseServiceTest {

    @Mock
    private KnowledgePageRepository repository;

    @Mock
    private KnowledgePageTreeNodeRepository treeNodeRepository;

    @Mock
    private IndexingPipelineService indexingPipelineService;

    private KnowledgeBaseService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeBaseService(
                repository,
                treeNodeRepository,
                indexingPipelineService
        );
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
                .sourceFileId(fileId)
                .changeDescription("Imported from file")
                .build();
        KnowledgePage incoming = KnowledgePage.builder()
                .id(pageId)
                .title("Edited")
                .content("Edited content")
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
        verify(indexingPipelineService, never()).process(any());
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
        verify(indexingPipelineService, never()).process(any());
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
                .build();

        when(repository.findAllById(java.util.List.of(pageId))).thenReturn(Flux.just(page));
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

        when(repository.findAllById(java.util.List.of(pageId))).thenReturn(Flux.just(page));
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
}
