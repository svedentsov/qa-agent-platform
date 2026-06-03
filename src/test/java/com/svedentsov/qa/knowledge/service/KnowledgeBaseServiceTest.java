package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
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

    @Mock
    private KnowledgeSpaceService knowledgeSpaceService;

    private KnowledgeBaseService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeBaseService(
                repository,
                treeNodeRepository,
                indexingPipelineService,
                knowledgeSpaceService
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
        when(indexingPipelineService.process(any())).thenReturn(Mono.empty());
        when(repository.updateStatus(any(), any(), isNull())).thenReturn(Mono.just(1));

        StepVerifier.create(service.savePage(page))
                .assertNext(saved -> {
                    assertThat(saved.getSourceFileId()).isNull();
                    assertThat(saved.getSourceFragmentType()).isNull();
                    assertThat(saved.getTestModelSource()).isFalse();
                })
                .verifyComplete();
    }

    @Test
    void savePagePreservesSourceMetadataWhenEditorPayloadOmitsIt() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID sourcePageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        KnowledgePage existing = KnowledgePage.builder()
                .id(pageId)
                .title("Original")
                .content("Original content")
                .sourceFileId(fileId)
                .sourcePageId(sourcePageId)
                .sourceFragmentId("REQ-1")
                .sourceFragmentType("REQUIREMENT")
                .sourcePath("Section 1")
                .sourceOrder(1)
                .sourceContentHash("abc123")
                .decompositionRunId(runId)
                .testModelSource(true)
                .changeDescription("Imported fragment")
                .build();
        KnowledgePage incoming = KnowledgePage.builder()
                .id(pageId)
                .title("Edited")
                .content("Edited content")
                .build();

        when(repository.findById(pageId)).thenReturn(Mono.just(existing));
        when(repository.save(any(KnowledgePage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(indexingPipelineService.process(any())).thenReturn(Mono.empty());
        when(repository.updateStatus(any(), any(), isNull())).thenReturn(Mono.just(1));

        StepVerifier.create(service.savePage(incoming))
                .assertNext(saved -> {
                    assertThat(saved.getTitle()).isEqualTo("Edited");
                    assertThat(saved.getContent()).isEqualTo("Edited content");
                    assertThat(saved.getSourceFileId()).isEqualTo(fileId);
                    assertThat(saved.getSourcePageId()).isEqualTo(sourcePageId);
                    assertThat(saved.getSourceFragmentId()).isEqualTo("REQ-1");
                    assertThat(saved.getSourceFragmentType()).isEqualTo("REQUIREMENT");
                    assertThat(saved.getSourcePath()).isEqualTo("Section 1");
                    assertThat(saved.getSourceOrder()).isEqualTo(1);
                    assertThat(saved.getSourceContentHash()).isEqualTo("abc123");
                    assertThat(saved.getDecompositionRunId()).isEqualTo(runId);
                    assertThat(saved.getTestModelSource()).isTrue();
                    assertThat(saved.getChangeDescription()).isEqualTo("Imported fragment");
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgePage> savedCaptor = ArgumentCaptor.forClass(KnowledgePage.class);
        verify(repository).save(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getStatus()).isEqualTo("INDEXING");
    }
}
