package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeLoopDirectivePolicyTest {

    private final AgentRuntimeLoopDirectivePolicy policy = new AgentRuntimeLoopDirectivePolicy(new AgentWorkflowProperties());

    @Test
    void directAnswerPromptNormalizesSelectedContextStringValues() {
        AgentRuntimeState state = stateWithKnowledgeContext(Map.of(
                "available", true,
                "policy", 123,
                "sourceCount", 2,
                "summary", "  Выдержка из базы знаний  "
        ));

        String prompt = policy.directAnswerPrompt(state);

        assertThat(prompt)
                .contains("policy=123")
                .contains("sourceCount=2")
                .contains("summary=Выдержка из базы знаний")
                .doesNotContain("summary=  Выдержка из базы знаний  ");
    }

    @Test
    void fileOnlyTurnWithLoadedContextUsesDirectAnswerPath() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentRuntimeLoopDirectivePolicy enabledPolicy = new AgentRuntimeLoopDirectivePolicy(properties);
        UUID fileId = UUID.randomUUID();
        AgentRuntimeState state = stateWithKnowledgeContext(
                "",
                List.of(fileId),
                null,
                Map.of(
                        "available", true,
                        "sourceCount", 1,
                        "summary", "[источник 1: source_text_1.txt]\nКорпорация основана в 2005 году."
                )
        );

        assertThat(enabledPolicy.shouldAnswerDirectly(state)).isTrue();
    }

    @Test
    void directAnswerPromptAddsDefaultQuestionForFileOnlyTurn() {
        UUID fileId = UUID.randomUUID();
        AgentRuntimeState state = stateWithKnowledgeContext(
                "   ",
                List.of(fileId),
                null,
                Map.of(
                        "available", true,
                        "sourceCount", 1,
                        "summary", "[источник 1: source_text_1.txt]\nКорпорация основана в 2005 году."
                )
        );

        String prompt = policy.directAnswerPrompt(state);

        assertThat(prompt)
                .contains("Кратко опиши выбранный файл.")
                .contains("summary=[источник 1: source_text_1.txt]")
                .doesNotContain("Запрос пользователя:\n   ");
    }

    @Test
    void exactReplyReturnsSelectedFileTextWithoutPlanner() {
        String fileText = "Корпорация \"Инновационные Технологии\" была основана в 2005 году.";
        AgentRuntimeState state = stateWithKnowledgeContext(
                "Выведи точный текст файла source_text_1.txt полностью без пересказа.",
                null,
                null,
                Map.of(
                        "available", true,
                        "sourceCount", 1,
                        "summary", "[источник 1: source_text_1.txt]\n" + fileText,
                        "snippets", List.of(Map.of(
                                "source", "source_text_1.txt",
                                "text", fileText
                        ))
                )
        );

        assertThat(policy.exactReply(state)).isEqualTo(fileText);
    }

    @Test
    void exactReplyDoesNotReturnOnlySnippetForDifferentNamedFile() {
        String fileText = "Корпорация \"Инновационные Технологии\" была основана в 2005 году.";
        AgentRuntimeState state = stateWithKnowledgeContext(
                "Выведи содержимое qa-agent-file-context-AGENT_FILE_CONTEXT_OK_1782908067788.txt",
                null,
                null,
                Map.of(
                        "available", true,
                        "sourceCount", 1,
                        "summary", "[источник 1: source_text_1.txt]\n" + fileText,
                        "snippets", List.of(Map.of(
                                "source", "source_text_1.txt",
                                "text", fileText
                        ))
                )
        );

        assertThat(policy.exactReply(state)).isNull();
    }

    @Test
    void memoryUpdateProposalArgumentsReturnImmutableSnapshot() {
        AgentRuntimeState state = state("запомни важный факт про регрессию auth boundary");

        Map<String, Object> arguments = policy.memoryUpdateProposalArguments(state);

        assertThat(arguments)
                .containsEntry("scope", "memory:user")
                .containsEntry("targetRef", "memory:user")
                .containsEntry("source", "chat")
                .containsEntry("content", "запомни важный факт про регрессию auth boundary")
                .containsEntry("contentLength", "запомни важный факт про регрессию auth boundary".length());
        assertThat(arguments.get("summary").toString()).contains("обновление долговременной памяти");
        assertThatThrownBy(() -> arguments.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void skillUpdateProposalArgumentsReturnImmutableSnapshot() {
        AgentRuntimeState state = state("обнови skill:runtime-e2e: добавь проверку контрольной точки");

        Map<String, Object> arguments = policy.skillUpdateProposalArguments(state);

        assertThat(arguments)
                .containsEntry("source", "chat")
                .containsEntry("contentLength", "обнови skill:runtime-e2e: добавь проверку контрольной точки".length());
        assertThat(arguments.get("summary").toString()).contains("обновление навыка");
        assertThat(arguments.get("requestedChange").toString()).contains("контрольной точки");
        assertThatThrownBy(() -> arguments.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentRuntimeState stateWithKnowledgeContext(Map<String, Object> knowledgeContext) {
        return stateWithKnowledgeContext(
                "Ответь с учетом выбранного источника",
                null,
                List.of(UUID.randomUUID()),
                knowledgeContext
        );
    }

    private AgentRuntimeState stateWithKnowledgeContext(
            String query,
            List<UUID> fileIds,
            List<UUID> pageIds,
            Map<String, Object> knowledgeContext
    ) {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                fileIds,
                pageIds,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of(
                        "query", request.query(),
                        AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY, knowledgeContext
                )),
                null,
                List.of(),
                0
        );
    }

    private AgentRuntimeState state(String query) {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                List.of(),
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", query)), null, List.of(), 0);
    }
}
