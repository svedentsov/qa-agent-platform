package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PromptTestManagerAgentTest {

    @Test
    void runsLocalPromptCasesWithoutFullRagEvaluationByDefault() {
        IsolatedEvaluationRunner evaluationRunner = mock(IsolatedEvaluationRunner.class);
        PromptTestManagerAgent agent = new PromptTestManagerAgent(evaluationRunner);

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "dryRun", false,
                "promptName", "rag.answer",
                "baselinePromptContent", "Отвечай подробно.",
                "newPromptContent", "Русский ретест: отвечай кратко, указывай источники и не выдумывай факты.",
                "testCases", List.of(Map.of(
                        "id", "grounded-answer",
                        "expectedKeywords", List.of("кратко", "источники", "факты"),
                        "forbiddenKeywords", List.of("галлюцинация")
                ))
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("mode=local-prompt-cases")
                .contains("promptName=rag.answer")
                .contains("totalCases=1")
                .contains("baselineF1=0.25")
                .contains("variantF1=1.00")
                .contains("deltaF1=0.75");
        assertThat(result.details())
                .containsEntry("mode", "local-prompt-cases")
                .containsEntry("promptName", "rag.answer")
                .containsEntry("totalCases", 1);
        verifyNoInteractions(evaluationRunner);
    }
}
