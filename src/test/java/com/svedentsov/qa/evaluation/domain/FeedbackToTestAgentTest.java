package com.svedentsov.qa.evaluation.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.evaluation.model.FeedbackAnalysisResult;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.test.StepVerifier;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedbackToTestAgentTest {

    @Mock
    private FeedbackAnalysisService feedbackAnalysisService;
    @Mock
    private GoldenRecordRepository goldenRecordRepository;
    @Mock
    private VectorStoreRepository vectorStoreRepository;
    @Mock
    private LlmClient llmClient;
    @Mock
    private PromptService promptService;
    @Mock
    private ObjectMapper objectMapper;
    @Mock
    private JsonExtractorUtil jsonExtractorUtil;

    @Test
    void dryRunDoesNotEchoFeedbackPayload() {
        FeedbackToTestAgent agent = new FeedbackToTestAgent(
                feedbackAnalysisService,
                goldenRecordRepository,
                vectorStoreRepository,
                llmClient,
                promptService,
                objectMapper,
                jsonExtractorUtil
        );
        UUID projectId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        AgentContext context = new AgentContext(Map.of(
                "projectId", projectId,
                "feedbackId", feedbackId,
                "dryRun", true,
                "feedbackItem", Map.of("query", "must never be returned"),
                "feedbackItems", java.util.List.of(Map.of("answer", "must never be returned"))
        ));

        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details()).doesNotContainKey("feedbackItem");
                    assertThat(result.details()).doesNotContainKey("feedbackItems");
                    assertThat(result.details()).containsEntry("projectId", projectId.toString());
                    assertThat(result.details()).containsEntry("feedbackId", feedbackId.toString());
                })
                .verifyComplete();
    }

    @Test
    void unscopedExecutionFailsBeforeLoadingFeedback() {
        FeedbackToTestAgent agent = new FeedbackToTestAgent(
                feedbackAnalysisService,
                goldenRecordRepository,
                vectorStoreRepository,
                llmClient,
                promptService,
                objectMapper,
                jsonExtractorUtil
        );

        StepVerifier.create(agent.execute(new AgentContext(Map.of("feedbackId", UUID.randomUUID()))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.details()).containsEntry(
                            "errorCode", "RAG_FEEDBACK_PROJECT_SCOPE_REQUIRED");
                })
                .verifyComplete();
    }

    @Test
    void persistsOnlyAfterEveryModelDocumentIsVerifiedForProject() throws Exception {
        FeedbackToTestAgent agent = new FeedbackToTestAgent(
                feedbackAnalysisService,
                goldenRecordRepository,
                vectorStoreRepository,
                llmClient,
                promptService,
                objectMapper,
                jsonExtractorUtil
        );
        UUID projectId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        String documentId = "kb-document:p0:c0";
        String response = "{\"reasoning\":\"verified\",\"correctedDocumentIds\":[\""
                + documentId + "\"]}";

        when(feedbackAnalysisService.getContextForFeedback(projectId, feedbackId))
                .thenReturn(reactor.core.publisher.Mono.just(FeedbackAnalysisService.FeedbackContext.builder()
                        .projectId(projectId)
                        .originalQuery("query")
                        .badAnswer("answer")
                        .userComment("comment")
                        .retrievedDocumentIds(List.of(documentId))
                        .build()));
        when(promptService.renderAsync(eq("feedbackToTestPrompt"), any(Map.class)))
                .thenReturn(reactor.core.publisher.Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(reactor.core.publisher.Mono.just(Tuples.of(response, new Prompt("prompt"))));
        when(jsonExtractorUtil.extractJsonBlock(response)).thenReturn(response);
        when(objectMapper.readValue(response, FeedbackAnalysisResult.class))
                .thenReturn(new FeedbackAnalysisResult("verified", List.of(documentId)));
        when(vectorStoreRepository.existsByChunkIdAndProjectId(documentId, projectId))
                .thenReturn(reactor.core.publisher.Mono.just(true));
        when(goldenRecordRepository.save(any())).thenReturn(reactor.core.publisher.Mono.empty());

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "projectId", projectId,
                        "feedbackId", feedbackId
                ))))
                .assertNext(result -> assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS))
                .verifyComplete();

        verify(vectorStoreRepository).existsByChunkIdAndProjectId(documentId, projectId);
        verify(goldenRecordRepository).save(any());
    }

    @Test
    void rejectsDocumentOutsideProjectAndDoesNotSaveGoldenRecord() throws Exception {
        FeedbackToTestAgent agent = new FeedbackToTestAgent(
                feedbackAnalysisService,
                goldenRecordRepository,
                vectorStoreRepository,
                llmClient,
                promptService,
                objectMapper,
                jsonExtractorUtil
        );
        UUID projectId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        String documentId = "kb-foreign:p0:c0";
        String response = "{\"reasoning\":\"foreign\",\"correctedDocumentIds\":[\""
                + documentId + "\"]}";

        when(feedbackAnalysisService.getContextForFeedback(projectId, feedbackId))
                .thenReturn(reactor.core.publisher.Mono.just(FeedbackAnalysisService.FeedbackContext.builder()
                        .projectId(projectId)
                        .originalQuery("query")
                        .badAnswer("answer")
                        .userComment("comment")
                        .retrievedDocumentIds(List.of(documentId))
                        .build()));
        when(promptService.renderAsync(eq("feedbackToTestPrompt"), any(Map.class)))
                .thenReturn(reactor.core.publisher.Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(reactor.core.publisher.Mono.just(Tuples.of(response, new Prompt("prompt"))));
        when(jsonExtractorUtil.extractJsonBlock(response)).thenReturn(response);
        when(objectMapper.readValue(response, FeedbackAnalysisResult.class))
                .thenReturn(new FeedbackAnalysisResult("foreign", List.of(documentId)));
        when(vectorStoreRepository.existsByChunkIdAndProjectId(documentId, projectId))
                .thenReturn(reactor.core.publisher.Mono.just(false));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "projectId", projectId,
                        "feedbackId", feedbackId
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.details()).containsEntry(
                            "errorCode", "RAG_FEEDBACK_DOCUMENT_SCOPE_UNVERIFIED");
                })
                .verifyComplete();

        verify(goldenRecordRepository, never()).save(any());
    }

    @Test
    void rejectsDocumentWhenProjectLookupFailsAndDoesNotSaveGoldenRecord() throws Exception {
        FeedbackToTestAgent agent = new FeedbackToTestAgent(
                feedbackAnalysisService,
                goldenRecordRepository,
                vectorStoreRepository,
                llmClient,
                promptService,
                objectMapper,
                jsonExtractorUtil
        );
        UUID projectId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        String documentId = "kb-lookup-error:p0:c0";
        String response = "{\"reasoning\":\"lookup error\",\"correctedDocumentIds\":[\""
                + documentId + "\"]}";

        when(feedbackAnalysisService.getContextForFeedback(projectId, feedbackId))
                .thenReturn(reactor.core.publisher.Mono.just(FeedbackAnalysisService.FeedbackContext.builder()
                        .projectId(projectId)
                        .originalQuery("query")
                        .badAnswer("answer")
                        .userComment("comment")
                        .retrievedDocumentIds(List.of(documentId))
                        .build()));
        when(promptService.renderAsync(eq("feedbackToTestPrompt"), any(Map.class)))
                .thenReturn(reactor.core.publisher.Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(reactor.core.publisher.Mono.just(Tuples.of(response, new Prompt("prompt"))));
        when(jsonExtractorUtil.extractJsonBlock(response)).thenReturn(response);
        when(objectMapper.readValue(response, FeedbackAnalysisResult.class))
                .thenReturn(new FeedbackAnalysisResult("lookup error", List.of(documentId)));
        when(vectorStoreRepository.existsByChunkIdAndProjectId(documentId, projectId))
                .thenReturn(reactor.core.publisher.Mono.error(new IllegalStateException("lookup failed")));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "projectId", projectId,
                        "feedbackId", feedbackId
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.details()).containsEntry(
                            "errorCode", "RAG_FEEDBACK_DOCUMENT_SCOPE_UNVERIFIED");
                })
                .verifyComplete();

        verify(goldenRecordRepository, never()).save(any());
    }

    @Test
    void rejectsModelDocumentThatWasNotInRetrievedContext() throws Exception {
        FeedbackToTestAgent agent = new FeedbackToTestAgent(
                feedbackAnalysisService,
                goldenRecordRepository,
                vectorStoreRepository,
                llmClient,
                promptService,
                objectMapper,
                jsonExtractorUtil
        );
        UUID projectId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        String retrievedDocumentId = "kb-retrieved:p0:c0";
        String modelDocumentId = "kb-unrequested:p0:c0";
        String response = "{\"reasoning\":\"unrequested\",\"correctedDocumentIds\":[\""
                + modelDocumentId + "\"]}";

        when(feedbackAnalysisService.getContextForFeedback(projectId, feedbackId))
                .thenReturn(reactor.core.publisher.Mono.just(FeedbackAnalysisService.FeedbackContext.builder()
                        .projectId(projectId)
                        .originalQuery("query")
                        .badAnswer("answer")
                        .userComment("comment")
                        .retrievedDocumentIds(List.of(retrievedDocumentId))
                        .build()));
        when(promptService.renderAsync(eq("feedbackToTestPrompt"), any(Map.class)))
                .thenReturn(reactor.core.publisher.Mono.just("prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(reactor.core.publisher.Mono.just(Tuples.of(response, new Prompt("prompt"))));
        when(jsonExtractorUtil.extractJsonBlock(response)).thenReturn(response);
        when(objectMapper.readValue(response, FeedbackAnalysisResult.class))
                .thenReturn(new FeedbackAnalysisResult("unrequested", List.of(modelDocumentId)));

        StepVerifier.create(agent.execute(new AgentContext(Map.of(
                        "projectId", projectId,
                        "feedbackId", feedbackId
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.details()).containsEntry(
                            "errorCode", "RAG_FEEDBACK_DOCUMENT_NOT_RETRIEVED");
                })
                .verifyComplete();

        verifyNoInteractions(vectorStoreRepository);
        verify(goldenRecordRepository, never()).save(any());
    }
}
