package com.svedentsov.qa.knowledge.agent.tools;

import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequirementFragmentDeduplicatorToolTest {

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    private RequirementFragmentDeduplicatorTool tool;

    @BeforeEach
    void setUp() {
        tool = new RequirementFragmentDeduplicatorTool(knowledgePageRepository);
    }

    @Test
    void executeFallsBackToSourceOrderWhenPageFragmentIdentityChanges() {
        UUID sourcePageId = UUID.randomUUID();
        KnowledgePage existingPage = KnowledgePage.builder()
                .id(UUID.randomUUID())
                .sourcePageId(sourcePageId)
                .sourceFragmentType("REQUIREMENT")
                .sourceOrder(1)
                .sourceFragmentId("req-0001-old-title-oldhash")
                .sourceContentHash("old-hash")
                .build();
        RequirementFragment fragment = new RequirementFragment(
                "req-0001-new-title-newhash",
                "Order creation via API",
                "User must be able to create an order via API.",
                "FUNCTIONAL",
                "HIGH",
                0.9,
                "User-visible business behavior",
                "create an order",
                "Functional requirement",
                1,
                List.of("order"),
                "new-hash"
        );

        when(knowledgePageRepository.findBySourcePageIdAndSourceFragmentId(
                sourcePageId, "req-0001-new-title-newhash")).thenReturn(Mono.empty());
        when(knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHash(
                sourcePageId, "new-hash")).thenReturn(Mono.empty());
        when(knowledgePageRepository.findLatestBySourcePageIdAndSourceFragmentTypeAndSourceOrder(
                sourcePageId, "REQUIREMENT", 1)).thenReturn(Mono.just(existingPage));

        StepVerifier.create(tool.execute(new RequirementFragmentDeduplicatorTool.Request(
                        KnowledgeDecompositionRun.SOURCE_TYPE_PAGE,
                        sourcePageId,
                        List.of(fragment))))
                .assertNext(result -> assertThat(result)
                        .singleElement()
                        .extracting(RequirementFragmentDeduplicatorTool.DeduplicatedFragment::existingPage)
                        .isEqualTo(existingPage))
                .verifyComplete();
    }
}
