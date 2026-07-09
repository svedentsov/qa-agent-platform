package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.security.model.SecurityFinding;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SastAgentTest {

    @Mock
    private GitApiClient gitApiClient;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void scansInlineSourceCodeWithoutGitLookup() {
        ObjectMapper objectMapper = new ObjectMapper();
        SastAgent agent = new SastAgent(
                gitApiClient,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        ArgumentCaptor<Map> promptModel = ArgumentCaptor.forClass(Map.class);
        when(promptService.renderAsync(eq("sastAgentPrompt"), promptModel.capture()))
                .thenReturn(Mono.just("prompt text"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("""
                        {
                          "findings": [
                            {
                              "findingId": "SAST-001",
                              "source": "LLM",
                              "severity": "HIGH",
                              "description": "SQL query concatenates user input.",
                              "location": "PaymentRepository.java:7",
                              "recommendation": "Use parameterized queries."
                            }
                          ]
                        }
                        """, new Prompt("prompt text"))));

        AgentContext context = new AgentContext(Map.of(
                "filePath", "PaymentRepository.java",
                "sourceCode", "statement.executeQuery(\"select * from payments where id = \" + paymentId);"
        ));

        assertThat(agent.canHandle(context)).isTrue();

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary()).contains("Findings: 1");
                    List<SecurityFinding> findings = (List<SecurityFinding>) result.details().get("sastFindings");
                    assertThat(findings).hasSize(1);
                    assertThat(findings.getFirst().findingId()).isEqualTo("SAST-001");
                    assertThat(findings.getFirst().severity()).isEqualTo("HIGH");
                })
                .verifyComplete();

        assertThat(promptModel.getValue())
                .containsEntry("filePath", "PaymentRepository.java")
                .containsEntry("code", "statement.executeQuery(\"select * from payments where id = \" + paymentId);");
        verifyNoInteractions(gitApiClient);
    }
}
