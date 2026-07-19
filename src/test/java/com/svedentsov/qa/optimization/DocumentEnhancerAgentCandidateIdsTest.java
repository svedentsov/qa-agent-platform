package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.strategy.domain.KnowledgeValueAssessorAgent;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.tokenization.TokenizationService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentEnhancerAgentCandidateIdsTest {

    @Mock
    private VectorStoreCurationRepository curationRepository;
    @Mock
    private LlmClient llmClient;
    @Mock
    private PromptService promptService;
    @Mock
    private ObjectMapper objectMapper;
    @Mock
    private JsonExtractorUtil jsonExtractorUtil;
    @Mock
    private KnowledgeValueAssessorAgent valueAssessorAgent;
    @Mock
    private VectorStore vectorStore;
    @Mock
    private TokenizationService tokenizationService;

    private DocumentEnhancerAgent agent;

    @BeforeEach
    void setUp() {
        agent = new DocumentEnhancerAgent(
                curationRepository,
                llmClient,
                promptService,
                objectMapper,
                jsonExtractorUtil,
                valueAssessorAgent,
                vectorStore,
                tokenizationService
        );
    }

    @Test
    void acceptsUuidObjectsAndUuidStringsInTheSameCandidateList() {
        UUID uuidValue = UUID.randomUUID();
        UUID stringValue = UUID.randomUUID();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "candidateChunkIds", List.of(uuidValue, stringValue.toString())
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat((List<?>) result.details().get("processedDocs")).hasSize(2);
                })
                .verifyComplete();

        verify(vectorStore, times(2)).similaritySearch(any(SearchRequest.class));
    }

    @ParameterizedTest
    @MethodSource("invalidCandidateIds")
    void returnsStableFailureForInvalidCandidateIdPayload(Object invalidCandidateIds) {
        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "candidateChunkIds", invalidCandidateIds
                ))))
                .assertNext(result -> {
                    assertThat(result.agentName()).isEqualTo("document-enhancer");
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.summary()).isEqualTo(
                            "candidateChunkIds must be a list containing only UUID values or UUID strings."
                    );
                    assertThat(result.details())
                            .containsEntry("field", "candidateChunkIds")
                            .containsEntry("acceptedElementTypes", List.of("UUID", "UUID string"));
                })
                .verifyComplete();

        verifyNoInteractions(vectorStore);
    }

    private static Stream<Object> invalidCandidateIds() {
        return Stream.of(
                UUID.randomUUID().toString(),
                List.of("not-a-uuid"),
                List.of(42)
        );
    }
}
