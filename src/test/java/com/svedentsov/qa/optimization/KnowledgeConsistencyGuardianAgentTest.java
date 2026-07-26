package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class KnowledgeConsistencyGuardianAgentTest {

    @Test
    void usesSuppliedRussianDocumentsForDeterministicContradictionCheck() {
        VectorStore vectorStore = mock(VectorStore.class);
        LlmClient llmClient = mock(LlmClient.class);
        PromptService promptService = mock(PromptService.class);
        KnowledgeConsistencyGuardianAgent agent = new KnowledgeConsistencyGuardianAgent(
                vectorStore,
                llmClient,
                promptService,
                new ObjectMapper(),
                new JsonExtractorUtil(new ObjectMapper())
        );

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "dryRun", false,
                "documents", List.of(
                        Map.of(
                                "id", "refund-policy-v1",
                                "source", "policy-v1.md",
                                "text", "Возврат средств клиенту выполняется в течение 7 дней после подтверждения заявки."
                        ),
                        Map.of(
                                "id", "refund-policy-v2",
                                "source", "policy-v2.md",
                                "text", "Возврат средств клиенту выполняется в течение 21 дней после подтверждения заявки."
                        )
                )
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("analysisSource=deterministic-payload-documents")
                .contains("isContradictory=true")
                .contains("policy-v1.md")
                .contains("policy-v2.md")
                .contains("7 days")
                .contains("21 days");
        assertThat(result.details())
                .containsEntry("analysisSource", "deterministic-payload-documents")
                .containsEntry("isContradictory", true)
                .containsEntry("checkedPairs", 1)
                .containsEntry("contradictionPairs", 1)
                .containsKey("contradictionDetails");
        verifyNoInteractions(vectorStore, llmClient, promptService);
    }
}
