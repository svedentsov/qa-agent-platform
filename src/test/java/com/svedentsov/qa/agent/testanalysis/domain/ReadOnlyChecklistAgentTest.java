package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReadOnlyChecklistAgentTest {

    private final ReadOnlyChecklistAgent agent = new ReadOnlyChecklistAgent();

    @Test
    void returnsChecklistFromTypedQuestionAndContextPayload() {
        AgentContext context = new AgentContext(Map.of(
                "question", "Проверить восстановление истории после reload",
                "context", Map.of(
                        "knowledgeContext", Map.of(
                                "available", true,
                                "sourceCount", 3,
                                "summary", "контекст typed payload"
                        )
                )
        ));

        assertThat(agent.canHandle(context)).isTrue();

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry("checklistType", "проверка-только-для-чтения")
                            .containsKey("context")
                            .doesNotContainKey("technicalContext");
                    assertThat(result.details().get("answer"))
                            .asString()
                            .contains("Проверить восстановление истории", "Контекст: 3 источников");
                })
                .verifyComplete();
    }

    @Test
    void returnsLocalizedChecklistWithoutLeakingDelegationControlText() {
        AgentContext context = new AgentContext(Map.of(
                "question", """
                        используй вызов целевого агента read-only-checklist

                        Задача: Проверить восстановление истории после reload и safety boundary
                        """,
                "context", Map.of(
                        "knowledgeContext", Map.of(
                                "available", true,
                                "sourceCount", 2,
                                "summary", "контекст проверки"
                        )
                )
        ));

        assertThat(agent.canHandle(context)).isTrue();

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary()).isEqualTo("Чек-лист только для чтения подготовлен.");
                    assertThat(result.details()).containsEntry("checklistType", "проверка-только-для-чтения");

                    assertThat(result.details().get("answer"))
                            .asString()
                            .contains(
                                    "### Чек-лист агента только для чтения",
                                    "перезагрузка",
                                    "граница безопасности",
                                    "Контекст: 2 источников",
                                    "без планирования через языковую модель"
                            )
                            .doesNotContain(
                                    "Read-only",
                                    "read-only",
                                    "smoke/checklist",
                                    "assistant",
                                    "toolbar",
                                    "composer",
                                    "reload",
                                    "safety boundary",
                                    "dryRun/approval",
                                    "source(s)",
                                    "используй вызов целевого агента"
                            );
                })
                .verifyComplete();
    }

    @Test
    void preservesMachineIdentifiersInsideJsonPayloadDisplay() {
        String payload = "payload={\"parallel\":true,\"targets\":[\"read-only-checklist\",\"explainer\"]}";
        AgentContext context = new AgentContext(Map.of(
                "question", payload,
                "context", Map.of("route", "agent-runtime-delegated-subtask")
        ));

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> assertThat(result.details().get("answer"))
                        .asString()
                        .contains("Запрос: `" + payload + "`")
                        .doesNotContain("только для чтения-checklist"))
                .verifyComplete();
    }
}
