package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostRunAiLearningReviewerTest {

    @Test
    void callsLlmWithReviewerModePromptAndParsesJsonOutput() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        String json = """
                {
                  "outcome": "NO_OP",
                  "summary": "Nothing safe to learn",
                  "rationale": "No durable evidence",
                  "decisions": []
                }
                """;
        when(llmClient.callForJsonWithTokenUsage(org.mockito.ArgumentMatchers.anyString(), eq(ModelCapability.FAST_RELIABLE)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(json, 10, 5)));

        PostRunReviewProperties properties = new PostRunReviewProperties();
        properties.setReviewerVersion("v-ai");
        PostRunAiLearningReviewer reviewer = new PostRunAiLearningReviewer(
                llmClient,
                new ObjectMapper().findAndRegisterModules(),
                new PostRunReviewerOutputParser(new ObjectMapper().findAndRegisterModules(), properties),
                properties
        );

        PostRunReviewerOutput output = reviewer.review(evidence()).block();

        assertThat(output).isNotNull();
        assertThat(output.outcome()).isEqualTo(PostRunReviewOutcome.NO_OP);
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callForJsonWithTokenUsage(prompt.capture(), eq(ModelCapability.FAST_RELIABLE));
        assertThat(prompt.getValue())
                .contains(AgentRuntimeModeRegistry.POST_RUN_REVIEWER)
                .contains("\"evidence\"");
    }

    private PostRunEvidencePackage evidence() {
        return new PostRunEvidencePackage(
                UUID.randomUUID(),
                null,
                "agent_runtime",
                "COMPLETED",
                false,
                "final",
                1,
                "AGENT",
                "TMS_WORKER",
                "mode_fp",
                List.of("event"),
                List.of(),
                List.of(),
                Map.of(),
                PostRunEvidenceProvenance.REAL
        );
    }
}
