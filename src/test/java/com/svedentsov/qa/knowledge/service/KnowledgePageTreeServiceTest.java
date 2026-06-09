package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.domain.KnowledgePageTreeNode;
import com.svedentsov.qa.knowledge.dto.KnowledgePageTreeNodeDto;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyIterable;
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
    private KnowledgeSpaceService spaceService;

    private KnowledgePageTreeService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgePageTreeService(
                treeRepository,
                pageRepository,
                fileRepository,
                spaceService
        );
    }

    @Test
    void getTreePreservesManualThirdLevelParentForSourcedPage() {
        UUID spaceId = UUID.randomUUID();
        UUID sourcePageId = UUID.randomUUID();
        UUID manualParentPageId = UUID.randomUUID();
        UUID childPageId = UUID.randomUUID();
        UUID sourceNodeId = UUID.randomUUID();
        UUID manualParentNodeId = UUID.randomUUID();
        UUID childNodeId = UUID.randomUUID();

        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(sourcePageId)
                .spaceId(spaceId)
                .title("Source")
                .build();
        KnowledgePage manualParentPage = KnowledgePage.builder()
                .id(manualParentPageId)
                .spaceId(spaceId)
                .sourcePageId(sourcePageId)
                .title("Manual parent")
                .build();
        KnowledgePage childPage = KnowledgePage.builder()
                .id(childPageId)
                .spaceId(spaceId)
                .sourcePageId(sourcePageId)
                .title("Child")
                .build();

        KnowledgePageTreeNode sourceNode = KnowledgePageTreeNode.builder()
                .id(sourceNodeId)
                .spaceId(spaceId)
                .itemType(KnowledgePageTreeService.TYPE_PAGE)
                .itemId(sourcePageId)
                .title("Source")
                .sortOrder(0)
                .build();
        KnowledgePageTreeNode manualParentNode = KnowledgePageTreeNode.builder()
                .id(manualParentNodeId)
                .spaceId(spaceId)
                .parentId(sourceNodeId)
                .itemType(KnowledgePageTreeService.TYPE_PAGE)
                .itemId(manualParentPageId)
                .title("Manual parent")
                .sortOrder(10)
                .build();
        KnowledgePageTreeNode childNode = KnowledgePageTreeNode.builder()
                .id(childNodeId)
                .spaceId(spaceId)
                .parentId(manualParentNodeId)
                .itemType(KnowledgePageTreeService.TYPE_PAGE)
                .itemId(childPageId)
                .title("Child")
                .sortOrder(0)
                .build();

        when(pageRepository.findBySpaceIdOrderByUpdatedAtDesc(spaceId))
                .thenReturn(Flux.just(sourcePage, manualParentPage, childPage));
        when(fileRepository.findBySpaceIdOrderByCreatedAtDesc(spaceId)).thenReturn(Flux.empty());
        when(pageRepository.findById(sourcePageId)).thenReturn(Mono.just(sourcePage));
        when(treeRepository.findBySpaceIdAndItemTypeAndItemId(spaceId, KnowledgePageTreeService.TYPE_PAGE, sourcePageId))
                .thenReturn(Mono.just(sourceNode));
        when(treeRepository.findBySpaceIdAndItemTypeAndItemId(spaceId, KnowledgePageTreeService.TYPE_PAGE, manualParentPageId))
                .thenReturn(Mono.just(manualParentNode));
        when(treeRepository.findBySpaceIdAndItemTypeAndItemId(spaceId, KnowledgePageTreeService.TYPE_PAGE, childPageId))
                .thenReturn(Mono.just(childNode));
        when(treeRepository.findBySpaceIdOrderByParentIdAscSortOrderAscTitleAsc(spaceId))
                .thenReturn(Flux.just(sourceNode, manualParentNode, childNode));
        when(pageRepository.findAllById(anyIterable()))
                .thenReturn(Flux.just(sourcePage, manualParentPage, childPage));

        StepVerifier.create(service.getTree(spaceId).collectList())
                .assertNext(roots -> {
                    assertThat(roots).hasSize(1);
                    KnowledgePageTreeNodeDto root = roots.get(0);
                    assertThat(root.getId()).isEqualTo(sourceNodeId);

                    List<KnowledgePageTreeNodeDto> rootChildren = root.getChildren();
                    assertThat(rootChildren).hasSize(1);
                    KnowledgePageTreeNodeDto manualParent = rootChildren.get(0);
                    assertThat(manualParent.getId()).isEqualTo(manualParentNodeId);
                    assertThat(manualParent.getParentId()).isEqualTo(sourceNodeId);

                    assertThat(manualParent.getChildren()).hasSize(1);
                    KnowledgePageTreeNodeDto child = manualParent.getChildren().get(0);
                    assertThat(child.getId()).isEqualTo(childNodeId);
                    assertThat(child.getParentId()).isEqualTo(manualParentNodeId);
                })
                .verifyComplete();

        verify(treeRepository, never()).moveNode(childNodeId, sourceNodeId, 0);
    }
}
