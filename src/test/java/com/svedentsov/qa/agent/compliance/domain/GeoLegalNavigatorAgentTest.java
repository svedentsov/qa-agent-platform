package com.svedentsov.qa.agent.compliance.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.compliance.model.GeoLegalReport;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GeoLegalNavigatorAgentTest {

    @Mock
    private GitApiClient gitApiClient;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    void fallsBackWhenLlmReturnsPlainText() {
        ObjectMapper objectMapper = new ObjectMapper();
        GeoLegalNavigatorAgent agent = new GeoLegalNavigatorAgent(
                gitApiClient,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String filePath = "src/main/java/com/acme/PaymentController.java";

        when(gitApiClient.getFileContent(filePath, "HEAD"))
                .thenReturn(Mono.just("class PaymentController { String email; }"));
        when(promptService.renderAsync(eq("geoLegalNavigatorPrompt"), anyMap()))
                .thenReturn(Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("GDPR may apply.", new Prompt("prompt"))));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "jurisdiction", "EU GDPR",
                        "changedFiles", List.of(filePath),
                        "newRef", "HEAD"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    GeoLegalReport report = (GeoLegalReport) result.details().get("geoLegalReport");
                    assertThat(report.jurisdiction()).isEqualTo("EU GDPR");
                    assertThat(report.overallStatus()).isEqualTo("FALLBACK_REVIEW_REQUIRED");
                    assertThat(report.summary()).contains("Fallback geo-legal review");
                    assertThat(result.summary())
                            .contains("jurisdiction=EU GDPR")
                            .contains("overallStatus=FALLBACK_REVIEW_REQUIRED")
                            .contains("findings=0")
                            .contains("summary=Fallback geo-legal review");
                })
                .verifyComplete();
    }

    @Test
    void fallsBackWhenLlmCallFails() {
        ObjectMapper objectMapper = new ObjectMapper();
        GeoLegalNavigatorAgent agent = new GeoLegalNavigatorAgent(
                gitApiClient,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String filePath = "src/main/java/com/acme/PaymentController.java";

        when(gitApiClient.getFileContent(filePath, "HEAD"))
                .thenReturn(Mono.just("class PaymentController { String email; }"));
        when(promptService.renderAsync(eq("geoLegalNavigatorPrompt"), anyMap()))
                .thenReturn(Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.error(new RuntimeException("provider timeout")));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "jurisdiction", "EU GDPR",
                        "changedFiles", List.of(filePath),
                        "newRef", "HEAD"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    GeoLegalReport report = (GeoLegalReport) result.details().get("geoLegalReport");
                    assertThat(report.overallStatus()).isEqualTo("FALLBACK_REVIEW_REQUIRED");
                    assertThat(result.summary())
                            .contains("jurisdiction=EU GDPR")
                            .contains("overallStatus=FALLBACK_REVIEW_REQUIRED")
                            .contains("findings=0");
                })
                .verifyComplete();
    }
}
