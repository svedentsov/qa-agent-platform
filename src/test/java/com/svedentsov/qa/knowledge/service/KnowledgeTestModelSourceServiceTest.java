package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeTestModelSourceServiceTest {

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    private KnowledgeTestModelSourceService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeTestModelSourceService(knowledgePageRepository);
    }

    @Test
    void resolveTestModelPagesForPageReturnsDirectPageFragments() {
        UUID sourcePageId = UUID.randomUUID();
        KnowledgePage sourcePage = KnowledgePage.builder()
                .id(sourcePageId)
                .title("Parent page")
                .build();
        KnowledgePage fragment = KnowledgePage.builder()
                .id(UUID.randomUUID())
                .sourcePageId(sourcePageId)
                .testModelSource(true)
                .build();

        when(knowledgePageRepository.findTestModelPagesBySourcePageId(sourcePageId))
                .thenReturn(Flux.just(fragment));

        StepVerifier.create(service.resolveTestModelPagesForPage(sourcePage))
                .assertNext(pages -> assertThat(pages).containsExactly(fragment))
                .verifyComplete();
    }

    @Test
    void resolveTestModelPagesForFullFilePageFallsBackToFileFragments() {
        UUID fileId = UUID.randomUUID();
        UUID fullPageId = UUID.randomUUID();
        KnowledgePage fullFilePage = KnowledgePage.builder()
                .id(fullPageId)
                .sourceFileId(fileId)
                .sourceFragmentType("FULL_FILE")
                .build();
        KnowledgePage fragment = KnowledgePage.builder()
                .id(UUID.randomUUID())
                .sourceFileId(fileId)
                .sourceFragmentType("REQUIREMENT")
                .testModelSource(true)
                .build();

        when(knowledgePageRepository.findTestModelPagesBySourcePageId(fullPageId))
                .thenReturn(Flux.empty());
        when(knowledgePageRepository.findTestModelPagesBySourceFileId(fileId))
                .thenReturn(Flux.just(fragment));

        StepVerifier.create(service.resolveTestModelPagesForPage(fullFilePage))
                .assertNext(pages -> assertThat(pages).containsExactly(fragment))
                .verifyComplete();
    }

    @Test
    void compileFragmentsKeepsPageIdsAndTitlesInPromptContent() {
        UUID fragmentId = UUID.randomUUID();
        KnowledgePage fragment = KnowledgePage.builder()
                .id(fragmentId)
                .title("Login requirement")
                .content("User must log in with password.")
                .sourcePath("Auth / Login")
                .requirementType("SECURITY")
                .requirementPriority("HIGH")
                .classificationConfidence(0.88)
                .classificationReason("Authentication has direct security impact.")
                .build();

        String content = service.compileFragments("Auth spec", List.of(fragment));

        assertThat(content).contains("Auth spec");
        assertThat(content).contains(fragmentId.toString());
        assertThat(content).contains("Login requirement");
        assertThat(content).contains("RequirementType: SECURITY");
        assertThat(content).contains("Priority: HIGH");
        assertThat(content).contains("ClassificationConfidence: 0.88");
        assertThat(content).contains("Authentication has direct security impact.");
        assertThat(content).contains("Auth / Login");
        assertThat(content).contains("User must log in with password.");
    }
}
