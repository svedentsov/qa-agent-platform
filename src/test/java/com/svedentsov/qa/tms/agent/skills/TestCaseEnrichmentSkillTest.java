package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.application.service.EnrichmentProgressService;
import com.svedentsov.qa.tms.application.service.TestCasePersistenceService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TestCaseEnrichmentSkillTest {

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private TestCasePersistenceService persistenceService;

    @Mock
    private EnrichmentProgressService progressService;

    private TestCaseEnrichmentSkill skill;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        skill = new TestCaseEnrichmentSkill(
                llmClient,
                objectMapper,
                new JsonExtractorUtil(objectMapper),
                testCaseRepository,
                persistenceService,
                progressService
        );
    }

    @Test
    void shouldPassRelevantDocumentExcerptInsteadOfFullLinkedDocument() {
        TestCase testCase = TestCase.builder()
                .title("Позитивный сценарий: Создание задачи TASK_QUOTATION_CALC")
                .description("Проверить создание задачи расчёта котировки")
                .build();

        String documentText = """
                UNRELATED_BEGIN_MARKER
                %s

                В процессе TASK_QUOTATION_CALC пользователь создаёт задачу расчёта котировки.
                Для позитивного сценария нужно проверить заполнение обязательных полей, сохранение задачи и переход статуса.
                Ожидаемый результат: задача создана и доступна в очереди расчёта.

                UNRELATED_END_MARKER
                %s
                """.formatted("общий нерелевантный текст ".repeat(250), "хвост документа ".repeat(250));

        Document document = new Document(documentText, Map.of("file_name", "quotation-process.docx"));

        List<Document> prepared = skill.prepareLinkedDocumentsForPrompt(testCase, List.of(), List.of(document));

        assertThat(prepared).hasSize(1);
        Document promptDocument = prepared.getFirst();
        assertThat(promptDocument.getText())
                .contains("TASK_QUOTATION_CALC")
                .contains("обязательных полей")
                .doesNotContain("UNRELATED_BEGIN_MARKER")
                .doesNotContain("UNRELATED_END_MARKER");
        assertThat(promptDocument.getText().length()).isLessThanOrEqualTo(4_000);
        assertThat(promptDocument.getMetadata())
                .containsEntry("excerpted", true)
                .containsEntry("selection_mode", "keyword");
    }
}
