package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.security.model.UnifiedSecurityReport;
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

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SecurityReportAggregatorAgentTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    @Test
    void preservesExactUsageAndOnlyExplicitSecuritySignals() {
        ObjectMapper objectMapper = new ObjectMapper();
        SecurityReportAggregatorAgent agent = new SecurityReportAggregatorAgent(
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        String response = """
                {
                  "overallRiskScore": 88,
                  "executiveSummary": "Release is blocked by a critical secret exposure.",
                  "prioritizedFindings": [{
                    "findingId": "SEC-1",
                    "source": "secret-scanner",
                    "severity": "Critical",
                    "description": "Production token found in an application log.",
                    "location": "logs/app.log:42",
                    "recommendation": "Revoke and rotate the token."
                  }]
                }
                """;
        when(promptService.renderAsync(eq("securityReportAggregatorPrompt"), anyMap()))
                .thenReturn(Mono.just("prompt"));
        when(llmClient.callChatWithTokenUsage(
                any(Prompt.class),
                eq(ModelCapability.BALANCED),
                eq(true),
                eq(false)
        )).thenReturn(Mono.just(new LlmClient.TokenUsageResult(response, 410, 122, "gpt-oss:20b")));

        AgentContext context = new AgentContext(Map.of(
                "sastFindings", List.of(Map.of(
                        "findingId", "SEC-1",
                        "severity", "Critical"
                )),
                "securitySignals", Map.of(
                        "secret_hit_count", 1,
                        "security_scan_count", 4,
                        "blocked_injections", 3,
                        "injection_tests", 4,
                        "unsupported_claim_count", 99,
                        "pii_leaks", -1
                )
        ));

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry("inputTokens", 410L)
                            .containsEntry("outputTokens", 122L)
                            .containsEntry("totalTokens", 532L)
                            .containsEntry("modelName", "gpt-oss:20b")
                            .containsEntry("secret_hit_count", 1)
                            .containsEntry("security_scan_count", 4)
                            .containsEntry("blocked_injections", 3)
                            .containsEntry("injection_tests", 4)
                            .doesNotContainKeys("unsupported_claim_count", "pii_leaks");
                    assertThat(result.details().get("unifiedSecurityReport"))
                            .isInstanceOfSatisfying(UnifiedSecurityReport.class, report -> {
                                assertThat(report.overallRiskScore()).isEqualTo(88);
                                assertThat(report.prioritizedFindings()).hasSize(1);
                            });
                })
                .verifyComplete();
    }
}
