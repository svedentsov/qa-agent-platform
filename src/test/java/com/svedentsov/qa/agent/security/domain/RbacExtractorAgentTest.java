package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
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
class RbacExtractorAgentTest {

    @Mock
    private GitApiClient gitApiClient;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void extractsRulesFromInlineSourceCodeWithoutGitLookup() {
        ObjectMapper objectMapper = new ObjectMapper();
        RbacExtractorAgent agent = new RbacExtractorAgent(
                gitApiClient,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        ArgumentCaptor<Map> promptModel = ArgumentCaptor.forClass(Map.class);
        when(promptService.renderAsync(eq("rbacExtractorPrompt"), promptModel.capture()))
                .thenReturn(Mono.just("prompt text"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("""
                        {
                          "rules": [
                            {
                              "resource": "/api/payments/{id}",
                              "action": "GET",
                              "principal": "ROLE_ADMIN"
                            }
                          ]
                        }
                        """, new Prompt("prompt text"))));

        AgentContext context = new AgentContext(Map.of(
                "filePath", "PaymentController.java",
                "sourceCode", "class PaymentController { @PreAuthorize(\"hasRole('ADMIN')\") void read() {} }"
        ));

        assertThat(agent.canHandle(context)).isTrue();

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary()).contains("Found 1 access rules");
                    List<Map<String, String>> rules = (List<Map<String, String>>) result.details().get("extractedRules");
                    assertThat(rules).hasSize(1);
                    assertThat(rules.getFirst())
                            .containsEntry("resource", "/api/payments/{id}")
                            .containsEntry("action", "GET")
                            .containsEntry("principal", "ROLE_ADMIN");
                })
                .verifyComplete();

        assertThat(promptModel.getValue())
                .containsEntry("filePath", "PaymentController.java")
                .containsEntry("code", "class PaymentController { @PreAuthorize(\"hasRole('ADMIN')\") void read() {} }");
        verifyNoInteractions(gitApiClient);
    }
}
