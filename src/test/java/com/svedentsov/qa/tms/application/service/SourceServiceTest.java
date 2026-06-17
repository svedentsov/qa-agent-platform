package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.api.dto.ImportFromKnowledgeRequest;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseSource;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseSourceRepository;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SourceServiceTest {

    @Mock
    private TestCaseProjectRepository projectRepository;

    @Mock
    private TestCaseSourceRepository sourceRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    private SourceService service;

    @BeforeEach
    void setUp() {
        service = new SourceService(
                projectRepository,
                sourceRepository,
                knowledgePageRepository,
                new TestCaseMapper(new ObjectMapper())
        );
    }

    @Test
    void importFromKnowledgeUsesPageContentDirectly() {
        UUID projectId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Payment page")
                .content("Large source page")
                .build();

        when(projectRepository.existsById(projectId)).thenReturn(Mono.just(true));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(sourceRepository.save(any(TestCaseSource.class))).thenAnswer(invocation -> {
            TestCaseSource source = invocation.getArgument(0);
            source.setId(sourceId);
            return Mono.just(source);
        });

        StepVerifier.create(service.importFromKnowledge(
                        new ImportFromKnowledgeRequest(projectId, pageId.toString(), null, null),
                        "qa-user"))
                .assertNext(response -> {
                    assertThat(response.id()).isEqualTo(sourceId);
                    assertThat(response.title()).isEqualTo("Payment page");
                    assertThat(response.sourceType()).isEqualTo(TestCaseSource.SourceType.KNOWLEDGE_PAGE);
                })
                .verifyComplete();

        ArgumentCaptor<TestCaseSource> sourceCaptor = ArgumentCaptor.forClass(TestCaseSource.class);
        verify(sourceRepository).save(sourceCaptor.capture());
        TestCaseSource savedSource = sourceCaptor.getValue();
        assertThat(savedSource.getKnowledgePageId()).isEqualTo(pageId.toString());
        assertThat(savedSource.getContent()).isEqualTo("Large source page");
        assertThat(savedSource.getContentHash()).hasSize(64);
    }
}
