package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.domain.KnowledgePageTreeNode;
import com.svedentsov.qa.knowledge.dto.KnowledgePageTreeNodeDto;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyIterable;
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

    private KnowledgePageTreeService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgePageTreeService(
                treeRepository,
                pageRepository,
                fileRepository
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
        when(pageRepository.findAllById(anyIterable())).thenReturn(Flux.just(page));
        when(fileRepository.findAllById(anyIterable())).thenReturn(Flux.just(file));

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
    void getTreeDoesNotAssignDefaultSpaceToUnboundPages() {
        UUID pageId = UUID.randomUUID();
        KnowledgePage unboundPage = KnowledgePage.builder()
                .id(pageId)
                .title("Unbound page")
                .build();

        when(pageRepository.findAllByOrderByUpdatedAtDesc()).thenReturn(Flux.just(unboundPage));
        when(fileRepository.findAllByOrderByCreatedAtDesc()).thenReturn(Flux.empty());
        when(treeRepository.deleteByItemTypeAndItemId(KnowledgePageTreeService.TYPE_PAGE, pageId))
                .thenReturn(Mono.just(1));
        when(treeRepository.findAllByOrderBySpaceIdAscParentIdAscSortOrderAscTitleAsc())
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getTree(null).collectList())
                .assertNext(nodes -> assertThat(nodes).isEmpty())
                .verifyComplete();

        verify(treeRepository).deleteByItemTypeAndItemId(KnowledgePageTreeService.TYPE_PAGE, pageId);
    }

    @Test
    void getTreeDoesNotAssignDefaultSpaceToUnboundFiles() {
        UUID fileId = UUID.randomUUID();
        FileMetadata unboundFile = FileMetadata.builder()
                .id(fileId)
                .fileName("requirements.docx")
                .fileSize(128L)
                .build();

        when(pageRepository.findAllByOrderByUpdatedAtDesc()).thenReturn(Flux.empty());
        when(fileRepository.findAllByOrderByCreatedAtDesc()).thenReturn(Flux.just(unboundFile));
        when(treeRepository.deleteByItemTypeAndItemId(KnowledgePageTreeService.TYPE_FILE, fileId))
                .thenReturn(Mono.just(1));
        when(treeRepository.findAllByOrderBySpaceIdAscParentIdAscSortOrderAscTitleAsc())
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getTree(null).collectList())
                .assertNext(nodes -> assertThat(nodes).isEmpty())
                .verifyComplete();

        verify(treeRepository).deleteByItemTypeAndItemId(KnowledgePageTreeService.TYPE_FILE, fileId);
    }
}
