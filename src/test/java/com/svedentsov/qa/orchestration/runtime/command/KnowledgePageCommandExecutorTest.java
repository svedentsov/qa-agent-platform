package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KnowledgePageCommandExecutorTest {

    private static final UUID PAGE_ID = UUID.fromString("5f8f0c5b-0d1e-4a5e-9bd2-1fb40f4c0c1a");

    @Test
    void updatesTitleThroughDedicatedServiceMethod() {
        KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
        KnowledgePageCommandExecutor executor = new KnowledgePageCommandExecutor(knowledgeBaseService);
        KnowledgePage existing = page("Old title", "Body");
        KnowledgePage updated = page("New title", "Body");

        when(knowledgeBaseService.getPage(PAGE_ID)).thenReturn(Mono.just(existing));
        when(knowledgeBaseService.updatePageTitle(PAGE_ID, "New title")).thenReturn(Mono.just(updated));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "title",
                        "New title"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("Old title");
                    assertThat(result.newValue()).isEqualTo("New title");
                    assertThat(result.details()).containsEntry("field", "title");
                })
                .verifyComplete();

        verify(knowledgeBaseService).updatePageTitle(PAGE_ID, "New title");
    }

    @Test
    void updatesContentThroughMergedPageSave() {
        KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
        KnowledgePageCommandExecutor executor = new KnowledgePageCommandExecutor(knowledgeBaseService);
        KnowledgePage existing = page("Page", "Old body");
        KnowledgePage updated = page("Page", "New body");

        when(knowledgeBaseService.getPage(PAGE_ID)).thenReturn(Mono.just(existing));
        when(knowledgeBaseService.savePage(any(KnowledgePage.class))).thenReturn(Mono.just(updated));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "content",
                        "New body"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("Old body");
                    assertThat(result.newValue()).isEqualTo("New body");
                    assertThat(result.details()).containsEntry("field", "content");
                })
                .verifyComplete();

        ArgumentCaptor<KnowledgePage> pageCaptor = ArgumentCaptor.forClass(KnowledgePage.class);
        verify(knowledgeBaseService).savePage(pageCaptor.capture());
        assertThat(pageCaptor.getValue().getId()).isEqualTo(PAGE_ID);
        assertThat(pageCaptor.getValue().getTitle()).isEqualTo("Page");
        assertThat(pageCaptor.getValue().getContent()).isEqualTo("New body");
    }

    @Test
    void deletesPageAfterReadingSnapshot() {
        KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
        KnowledgePageCommandExecutor executor = new KnowledgePageCommandExecutor(knowledgeBaseService);
        KnowledgePage existing = page("Page", "Body");

        when(knowledgeBaseService.getPage(PAGE_ID)).thenReturn(Mono.just(existing));
        when(knowledgeBaseService.deletePage(PAGE_ID)).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DELETE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isInstanceOf(Map.class);
                    assertThat(result.newValue()).isNull();
                    assertThat(result.details()).containsEntry("action", "delete");
                })
                .verifyComplete();

        verify(knowledgeBaseService).deletePage(PAGE_ID);
    }

    private DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String field,
            String value
    ) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.KNOWLEDGE_BASE,
                intent,
                "knowledgePage",
                PAGE_ID.toString(),
                field,
                value,
                DeterministicCommandRisk.MEDIUM,
                true,
                0.91d,
                "test",
                "test command",
                Map.of()
        );
    }

    private KnowledgePage page(String title, String content) {
        KnowledgePage page = new KnowledgePage();
        page.setId(PAGE_ID);
        page.setTitle(title);
        page.setContent(content);
        return page;
    }
}
