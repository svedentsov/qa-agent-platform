package com.svedentsov.qa.agent.datageneration.impl;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.datageneration.domain.DataSubsetService;
import com.svedentsov.qa.agent.datageneration.model.DataSubsetResult;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.Test;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DataSubsetMaskerAgentTest {

    @Test
    void missingRequiredFieldsReturnFailureWithoutLlmOrSqlExecution() {
        LlmClient llmClient = mock(LlmClient.class);
        PromptService promptService = mock(PromptService.class);
        DataSubsetService dataSubsetService = mock(DataSubsetService.class);
        DataSubsetMaskerAgent agent = new DataSubsetMaskerAgent(llmClient, promptService, dataSubsetService);

        StepVerifier.create(agent.execute(new AgentContext(Map.of("dryRun", true))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.summary()).contains("requires tableSchema and goal");
                    assertThat(result.details().get("missingFields").toString())
                            .contains("tableSchema")
                            .contains("goal");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient, promptService, dataSubsetService);
    }

    @Test
    void dryRunReturnsGeneratedSqlWithoutOpeningExecutionBoundary() {
        LlmClient llmClient = mock(LlmClient.class);
        PromptService promptService = mock(PromptService.class);
        DataSubsetService dataSubsetService = mock(DataSubsetService.class);
        DataSubsetMaskerAgent agent = new DataSubsetMaskerAgent(llmClient, promptService, dataSubsetService);
        when(promptService.renderAsync(eq("dataSubsetSqlGeneratorPrompt"), anyMap()))
                .thenReturn(Mono.just("generate query"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(Tuples.of(
                        "```sql\nSELECT id FROM customer LIMIT 5\n```",
                        new Prompt("generate query")
                )));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "tableSchema", "CREATE TABLE customer(id BIGINT)",
                        "goal", "representative sample",
                        "limit", 5,
                        "dryRun", true
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary()).contains("Dry run");
                    assertThat(result.details())
                            .containsEntry("generatedSql", "SELECT id FROM customer LIMIT 5")
                            .containsEntry("dryRun", true);
                })
                .verifyComplete();

        verifyNoInteractions(dataSubsetService);
    }

    @Test
    void normalExecutionUsesTheGuardedDataSubsetServiceAndPreservesResultShape() {
        LlmClient llmClient = mock(LlmClient.class);
        PromptService promptService = mock(PromptService.class);
        DataSubsetService dataSubsetService = mock(DataSubsetService.class);
        DataSubsetMaskerAgent agent = new DataSubsetMaskerAgent(llmClient, promptService, dataSubsetService);
        String sql = "SELECT id FROM customer LIMIT 10";
        when(promptService.renderAsync(eq("dataSubsetSqlGeneratorPrompt"), anyMap()))
                .thenReturn(Mono.just("generate query"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(Tuples.of(sql, new Prompt("generate query"))));
        when(dataSubsetService.executeAndMask(sql)).thenReturn(List.of(Map.of("id", 7L)));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "tableSchema", "CREATE TABLE customer(id BIGINT)",
                        "goal", "representative sample",
                        "limit", 10,
                        "dryRun", false
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details().get("subsetResult"))
                            .isInstanceOfSatisfying(DataSubsetResult.class, subset -> {
                                assertThat(subset.generatedSql()).isEqualTo(sql);
                                assertThat(subset.rowsSelected()).isEqualTo(1);
                                assertThat(subset.rowsReturned()).isEqualTo(1);
                                assertThat(subset.maskedData()).containsExactly(Map.of("id", 7L));
                            });
                })
                .verifyComplete();

        verify(dataSubsetService).executeAndMask(sql);
    }
}
