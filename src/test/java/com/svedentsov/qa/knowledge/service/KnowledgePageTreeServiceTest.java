package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.domain.KnowledgePageTreeNode;
import com.svedentsov.qa.knowledge.dto.KnowledgePageTreeNodeDto;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import com.svedentsov.qa.web.application.service.FileContentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgePageTreeServiceTest {

    @Mock
    private KnowledgePageTreeNodeRepository treeRepository;

    @Mock
    private KnowledgePageRepository pageRepository;

    @Mock
    private FileMetadataRepository fileRepository;

    @Mock
    private KnowledgeBaseService knowledgeBaseService;

    @Mock
    private FileContentService fileContentService;

    private KnowledgePageTreeService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgePageTreeService(
                treeRepository,
                pageRepository,
                fileRepository,
                knowledgeBaseService,
                fileContentService
        );
    }

    @Test
    void getTreePlacesImportedPageUnderSourceFile() {
        UUID spaceId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID fileNodeId = UUID.randomUUID();
        UUID pageNodeId = UUID.randomUUID();

        FileMetadata file = FileMetadata.builder()
                .id(fileId)
                .spaceId(spaceId)
                .fileName("requirements.md")
                .fileSize(128L)
                .build();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .spaceId(spaceId)
                .sourceFileId(fileId)
                .title("requirements.md")
                .content("content")
                .build();

        KnowledgePageTreeNode fileNode = KnowledgePageTreeNode.builder()
                .id(fileNodeId)
                .spaceId(spaceId)
                .itemType(KnowledgePageTreeService.TYPE_FILE)
                .itemId(fileId)
                .title("requirements.md")
                .sortOrder(0)
                .build();
        KnowledgePageTreeNode pageNode = KnowledgePageTreeNode.builder()
                .id(pageNodeId)
                .spaceId(spaceId)
                .parentId(fileNodeId)
                .itemType(KnowledgePageTreeService.TYPE_PAGE)
                .itemId(pageId)
                .title("requirements.md")
                .sortOrder(10)
                .build();

        when(pageRepository.findBySpaceIdOrderByUpdatedAtDesc(spaceId)).thenReturn(Flux.just(page));
        when(fileRepository.findBySpaceIdOrderByCreatedAtDesc(spaceId)).thenReturn(Flux.just(file));
        when(fileRepository.findById(fileId)).thenReturn(Mono.just(file));
        when(treeRepository.findBySpaceIdAndItemTypeAndItemId(spaceId, KnowledgePageTreeService.TYPE_FILE, fileId))
                .thenReturn(Mono.just(fileNode));
        when(treeRepository.findBySpaceIdAndItemTypeAndItemId(spaceId, KnowledgePageTreeService.TYPE_PAGE, pageId))
                .thenReturn(Mono.just(pageNode));
        when(treeRepository.findBySpaceIdOrderByParentIdAscSortOrderAscTitleAsc(spaceId))
                .thenReturn(Flux.just(fileNode, pageNode));
        when(knowledgeBaseService.getPage(pageId)).thenReturn(Mono.just(page));
        when(fileContentService.authorizeExplicitFiles(java.util.List.of(fileId)))
                .thenReturn(Mono.just(new FileContentService.AuthorizedFiles("owner", java.util.List.of(fileId))));

        StepVerifier.create(service.getTree(spaceId).collectList())
                .assertNext(roots -> {
                    assertThat(roots).hasSize(1);
                    KnowledgePageTreeNodeDto root = roots.get(0);
                    assertThat(root.getId()).isEqualTo(fileNodeId);
                    assertThat(root.getChildren()).hasSize(1);
                    assertThat(root.getChildren().get(0).getId()).isEqualTo(pageNodeId);
                })
                .verifyComplete();
    }

    @Test
    void getTreeOmitsUnauthorizedItemNodesAndTheirTitles() {
        UUID spaceId = UUID.randomUUID();
        UUID allowedPageId = UUID.randomUUID();
        UUID deniedPageId = UUID.randomUUID();
        KnowledgePage allowedPage = KnowledgePage.builder()
                .id(allowedPageId).spaceId(spaceId).title("Allowed").content("ok").build();
        KnowledgePage deniedPage = KnowledgePage.builder()
                .id(deniedPageId).spaceId(spaceId).title("Denied secret title").content("secret").build();
        KnowledgePageTreeNode allowedNode = KnowledgePageTreeNode.builder()
                .id(UUID.randomUUID()).spaceId(spaceId).itemType(KnowledgePageTreeService.TYPE_PAGE)
                .itemId(allowedPageId).title("Allowed").sortOrder(0).build();
        KnowledgePageTreeNode deniedNode = KnowledgePageTreeNode.builder()
                .id(UUID.randomUUID()).spaceId(spaceId).itemType(KnowledgePageTreeService.TYPE_PAGE)
                .itemId(deniedPageId).title("Denied secret title").sortOrder(10).build();

        when(pageRepository.findBySpaceIdOrderByUpdatedAtDesc(spaceId))
                .thenReturn(Flux.just(allowedPage, deniedPage));
        when(fileRepository.findBySpaceIdOrderByCreatedAtDesc(spaceId)).thenReturn(Flux.empty());
        when(treeRepository.findBySpaceIdAndItemTypeAndItemId(
                spaceId, KnowledgePageTreeService.TYPE_PAGE, allowedPageId)).thenReturn(Mono.just(allowedNode));
        when(treeRepository.findBySpaceIdAndItemTypeAndItemId(
                spaceId, KnowledgePageTreeService.TYPE_PAGE, deniedPageId)).thenReturn(Mono.just(deniedNode));
        when(treeRepository.findBySpaceIdOrderByParentIdAscSortOrderAscTitleAsc(spaceId))
                .thenReturn(Flux.just(allowedNode, deniedNode));
        when(knowledgeBaseService.getPage(allowedPageId)).thenReturn(Mono.just(allowedPage));
        when(knowledgeBaseService.getPage(deniedPageId))
                .thenReturn(Mono.error(new ResourceNotFoundException("Page not found")));

        StepVerifier.create(service.getTree(spaceId).collectList())
                .assertNext(nodes -> {
                    assertThat(nodes).extracting(KnowledgePageTreeNodeDto::getTitle)
                            .containsExactly("Allowed");
                    assertThat(nodes).extracting(KnowledgePageTreeNodeDto::getTitle)
                            .doesNotContain("Denied secret title");
                })
                .verifyComplete();
    }

    @Test
    void getTreeDoesNotScanUnboundPagesInAllSpacesView() {
        when(pageRepository.findAllWithSpaceIdOrderByUpdatedAtDesc()).thenReturn(Flux.empty());
        when(fileRepository.findAllWithSpaceIdOrderByCreatedAtDesc()).thenReturn(Flux.empty());
        when(treeRepository.findAllByOrderBySpaceIdAscParentIdAscSortOrderAscTitleAsc())
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getTree(null).collectList())
                .assertNext(nodes -> assertThat(nodes).isEmpty())
                .verifyComplete();

        verify(pageRepository, never()).findAllByOrderByUpdatedAtDesc();
        verify(treeRepository, never()).deleteByItemTypeAndItemId(
                org.mockito.ArgumentMatchers.eq(KnowledgePageTreeService.TYPE_PAGE),
                org.mockito.ArgumentMatchers.any(UUID.class)
        );
    }

    @Test
    void getTreeDoesNotScanUnboundFilesInAllSpacesView() {
        when(pageRepository.findAllWithSpaceIdOrderByUpdatedAtDesc()).thenReturn(Flux.empty());
        when(fileRepository.findAllWithSpaceIdOrderByCreatedAtDesc()).thenReturn(Flux.empty());
        when(treeRepository.findAllByOrderBySpaceIdAscParentIdAscSortOrderAscTitleAsc())
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getTree(null).collectList())
                .assertNext(nodes -> assertThat(nodes).isEmpty())
                .verifyComplete();

        verify(fileRepository, never()).findAllByOrderByCreatedAtDesc();
        verify(treeRepository, never()).deleteByItemTypeAndItemId(
                org.mockito.ArgumentMatchers.eq(KnowledgePageTreeService.TYPE_FILE),
                org.mockito.ArgumentMatchers.any(UUID.class)
        );
    }
}
