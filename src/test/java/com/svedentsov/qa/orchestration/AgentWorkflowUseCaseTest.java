package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnCommitMode;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.evidence.DirectRagEvidenceCommitService;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeCitation;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeCitationProjector;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.reactivestreams.Subscription;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class AgentWorkflowUseCaseTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    @Mock
    private ConversationSessionService conversationSessionService;

    @Mock
    private TurnAcceptanceService turnAcceptanceService;

    @Mock
    private TurnWriter turnWriter;

    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor =
            new OrchestrationBackgroundProcessSupervisor();

    @Mock
    private AgentWorkflowContextEnricher contextEnricher;

    @Mock
    private AgentRuntimeService runtimeService;

    @Mock
    private TaskLifecycleService taskLifecycleService;

    @Mock
    private AgentRuntimeTranscriptService transcriptService;

    @Mock
    private RagProvenanceFollowUpService provenanceFollowUpService;

    @Mock
    private RagApplicationService ragApplicationService;

    @Mock
    private DirectRagEvidenceCommitService directRagEvidenceCommitService;

    private final AtomicReference<AcceptedUserTurn> acceptedTurn = new AtomicReference<>();
    private final AtomicReference<AcceptTurnCommand> acceptedCommand = new AtomicReference<>();
    private final AtomicReference<SaveTurnCommand> savedCommand = new AtomicReference<>();
    private final AtomicInteger generatedIdSequence = new AtomicInteger();

    @Test
    void handleSyncPassesEnrichedContextToRuntimeLoop() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(UUID.randomUUID()), List.of(UUID.randomUUID()));
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of("summary", "trusted bounded summary")
        ));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("Generated tests")));
        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.intent()).isEqualTo(QueryIntent.AGENT_WORKFLOW);
                    assertThat(response.answer()).isEqualTo("Generated tests");
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService).run(eq(request), contextCaptor.capture(), eq(taskId));
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("taskId", taskId)
                .containsEntry("knowledgeContext", Map.of("summary", "trusted bounded summary"))
                .containsKey(AgentRuntimeDeadline.CONTEXT_KEY);
        assertThat(AgentRuntimeDeadline.from(contextCaptor.getValue())).isPresent();
        AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.from(contextCaptor.getValue());
        assertRuntimeCorrelation(correlationIds, sessionId, taskId);
        assertThat(contextCaptor.getValue().sessionId()).isEqualTo(sessionId);
        SaveTurnCommand persisted = assertRuntimeSave(
                "Generated tests", taskId, AgentRuntimeStatus.COMPLETED
        );
        assertAcceptedRequest(request);
        assertPersistedCorrelation(correlationIds, persisted.assistant().workflowTrace());
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleSyncPersistsPinnedModelAndCumulativeProviderUsage() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "Explain",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "gpt-oss:20b",
                InteractionMode.AGENT
        );
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "modelName", request.modelName()
        ));
        AgentRuntimeResult result = new AgentRuntimeResult(
                "done",
                false,
                List.of(),
                List.of(
                        Map.of("event", "runtime.started", "timestamp", "2026-07-18T10:00:00Z"),
                        Map.of(
                                "event", "runtime.budget",
                                "timestamp", "2026-07-18T10:00:02Z",
                                "details", Map.of("providerUsageLedger", Map.of(
                                        "known", true,
                                        "promptTokens", 1_095L,
                                        "completionTokens", 19L,
                                        "totalTokens", 1_114L
                                ))
                        )
                ),
                AgentRuntimeStatus.COMPLETED,
                List.of()
        );
        when(conversationSessionService.findOrCreateSession(sessionId))
                .thenReturn(Mono.just(ChatSession.builder().sessionId(sessionId).build()));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(handler.handleSync(request, taskId))
                .expectNextCount(1)
                .verifyComplete();

        assertThat(savedCommand.get().assistant().modelUsage())
                .isEqualTo(new ModelUsage("gpt-oss:20b", 1_095, 19, 1_114, 2_000L));
    }

    @Test
    void handleStreamPassesEnrichedContextAndEmitsContent() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(UUID.randomUUID()), null);
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of("summary", "file summary")
        ));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("Workflow done")));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.COMPLETED)
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService).run(eq(request), contextCaptor.capture(), eq(taskId));
        assertThat(contextCaptor.getValue().payload()).containsEntry("taskId", taskId);
        AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.from(contextCaptor.getValue());
        assertRuntimeCorrelation(correlationIds, sessionId, taskId);
        SaveTurnCommand persisted = assertRuntimeSave(
                "Workflow done", taskId, AgentRuntimeStatus.COMPLETED
        );
        assertAcceptedRequest(request);
        assertPersistedCorrelation(correlationIds, persisted.assistant().workflowTrace());
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleSyncInterceptsProvenanceFollowUpBeforeNativeRuntime() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        UniversalRequest request = request(
                "Сколько уникальных источников было использовано в предыдущем ответе?",
                sessionId,
                null,
                null
        );
        SourceCitation citation = provenanceCitation("source-a.txt");
        RagAnswer answer = provenanceAnswer(
                "В предыдущем ответе использован 1 уникальный источник: source-a.txt.",
                citation
        );

        when(conversationSessionService.findOrCreateSession(sessionId))
                .thenReturn(Mono.just(ChatSession.builder().sessionId(sessionId).build()));
        when(provenanceFollowUpService.answer(any(AcceptedUserTurn.class)))
                .thenReturn(Mono.just(answer));
        when(directRagEvidenceCommitService.prepareFollowUp(
                any(AcceptedUserTurn.class), eq(taskId), eq(List.of(citation))))
                .thenAnswer(invocation -> Mono.just(preparedProvenanceCommit(
                        invocation.getArgument(0), taskId, evidenceId, citation
                )));
        doAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            savedCommand.set(command);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID(), List.of(citation)));
        }).when(turnWriter).save(any(SaveTurnCommand.class));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo(answer.answer());
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                    assertThat(response.sourceCitations()).containsExactly(citation);
                })
                .verifyComplete();

        TurnCommitMode.Runtime runtime = runtimeCommit(savedCommand.get());
        assertThat(runtime.evidenceIds()).containsExactly(evidenceId);
        assertThat(runtime.nativeTranscriptBacked()).isFalse();
        verifyNoInteractions(runtimeService, contextEnricher, orchestratorService);
    }

    @Test
    void handleStreamInterceptsProvenanceFollowUpAndEmitsDurableSources() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        UniversalRequest request = request(
                "Какие источники использованы в последнем ответе?",
                sessionId,
                null,
                null
        );
        SourceCitation citation = provenanceCitation("source-b.txt");
        RagAnswer answer = provenanceAnswer(
                "В предыдущем ответе использован 1 уникальный источник: source-b.txt.",
                citation
        );

        when(conversationSessionService.findOrCreateSession(sessionId))
                .thenReturn(Mono.just(ChatSession.builder().sessionId(sessionId).build()));
        when(provenanceFollowUpService.answer(any(AcceptedUserTurn.class)))
                .thenReturn(Mono.just(answer));
        when(directRagEvidenceCommitService.prepareFollowUp(
                any(AcceptedUserTurn.class), eq(taskId), eq(List.of(citation))))
                .thenAnswer(invocation -> Mono.just(preparedProvenanceCommit(
                        invocation.getArgument(0), taskId, evidenceId, citation
                )));
        doAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            savedCommand.set(command);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID(), List.of(citation)));
        }).when(turnWriter).save(any(SaveTurnCommand.class));

        StepVerifier.create(handler.handleStream(request, taskId).collectList())
                .assertNext(events -> {
                    assertThat(events)
                            .filteredOn(UniversalResponse.Sources.class::isInstance)
                            .singleElement()
                            .isEqualTo(new UniversalResponse.Sources(
                                    List.of(citation), List.of(), "PROVENANCE_FOLLOW_UP"
                            ));
                    assertThat(events)
                            .filteredOn(UniversalResponse.Content.class::isInstance)
                            .extracting(event -> ((UniversalResponse.Content) event).text())
                            .asString()
                            .contains("source-b.txt");
                    assertThat(events).anySatisfy(event -> {
                        assertThat(event).isInstanceOf(UniversalResponse.Done.class);
                        assertThat(((UniversalResponse.Done) event).runtimeStatus())
                                .isEqualTo(AgentRuntimeStatus.COMPLETED);
                    });
                })
                .verifyComplete();

        TurnCommitMode.Runtime runtime = runtimeCommit(savedCommand.get());
        assertThat(runtime.evidenceIds()).containsExactly(evidenceId);
        assertThat(runtime.nativeTranscriptBacked()).isFalse();
        verifyNoInteractions(runtimeService, contextEnricher, orchestratorService);
    }

    @Test
    void handleStreamKeepsRuntimeCommitWhenNativeTranscriptIsDisabled() {
        AgentWorkflowUseCase handler = handler();
        when(transcriptService.enabled()).thenReturn(false);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT"
        ))));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("Готово")));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Готово"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.COMPLETED)
                .verifyComplete();

        SaveTurnCommand persisted = savedCommand.get();
        assertThat(persisted).isNotNull();
        assertThat(persisted.assistant().content()).isEqualTo("Готово");
        assertThat(persisted.commitMode()).isInstanceOf(TurnCommitMode.Runtime.class);
        assertThat(((TurnCommitMode.Runtime) persisted.commitMode()).nativeTranscriptBacked())
                .isFalse();
        assertThat(persisted.outcome()).isEqualTo(com.svedentsov.qa.orchestration.runtime.TurnOutcome.SUCCEEDED);
    }

    @Test
    void handleSyncKeepsExactEvidenceManifestWhenNativeTranscriptIsDisabled() {
        AgentWorkflowUseCase handler = handler();
        when(transcriptService.enabled()).thenReturn(false);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "grounded answer",
                false,
                List.of(),
                List.of(),
                AgentRuntimeStatus.COMPLETED,
                List.of(evidenceId)
        );

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT"
        ))));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> assertThat(response.answer()).isEqualTo("grounded answer"))
                .verifyComplete();

        SaveTurnCommand persisted = savedCommand.get();
        assertThat(persisted.commitMode()).isInstanceOf(TurnCommitMode.Runtime.class);
        TurnCommitMode.Runtime runtime = (TurnCommitMode.Runtime) persisted.commitMode();
        assertThat(runtime.evidenceIds()).containsExactly(evidenceId);
        assertThat(runtime.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
        assertThat(runtime.nativeTranscriptBacked()).isFalse();
    }

    @Test
    void handleStreamDoesNotEmitRouteRecommendedPreview() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(UUID.randomUUID()), null);
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of("summary", "file summary")
        ));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("Workflow done")));

        StepVerifier.create(handler.handleStream(request, taskId).collectList())
                .assertNext(events -> {
                    assertThat(events)
                            .extracting(Object::toString)
                            .noneMatch(text -> text.contains("ROUTE_RECOMMENDED"));
                    assertThat(events).contains(new UniversalResponse.Content("Workflow done"));
                    assertThat(events.get(events.size() - 1)).isInstanceOf(UniversalResponse.Done.class);
                })
                .verifyComplete();

        verify(runtimeService).run(eq(request), any(AgentContext.class), eq(taskId));
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleStreamEmitsRuntimeFinalAnswer() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("1. Payment success path. Risk: gateway timeout.")));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("1. Payment success path. Risk: gateway timeout."))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        assertRuntimeSave(
                "1. Payment success path. Risk: gateway timeout.",
                taskId,
                AgentRuntimeStatus.COMPLETED
        );
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleStreamDoesNotPersistCancellationWhenClientClosesAfterDone() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AtomicBoolean doneDelivered = new AtomicBoolean(false);

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("final answer")));

        handler.handleStream(request, taskId).subscribe(new BaseSubscriber<>() {
            @Override
            protected void hookOnSubscribe(Subscription subscription) {
                request(1);
            }

            @Override
            protected void hookOnNext(UniversalResponse response) {
                if (response instanceof UniversalResponse.Done) {
                    doneDelivered.set(true);
                    cancel();
                    return;
                }
                request(1);
            }
        });

        assertThat(doneDelivered).isTrue();
        assertRuntimeSave("final answer", taskId, AgentRuntimeStatus.COMPLETED);
        verify(orchestratorService, never()).cancelExecution(taskId);
        verify(transcriptService, never()).cancel(any(AgentRuntimeCorrelationIds.class), any());
    }

    @Test
    void handleStreamTerminalizesTaskBeforeChunksAndPreservesCommitWhenClientClosesAfterContent() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        String answer = "x".repeat(240);
        AtomicBoolean contentDelivered = new AtomicBoolean(false);

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer(answer)));
        when(taskLifecycleService.completeTask(taskId)).thenReturn(Mono.empty());
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.COMPLETED));

        handler.handleStream(request, taskId).subscribe(new BaseSubscriber<>() {
            @Override
            protected void hookOnSubscribe(Subscription subscription) {
                request(1);
            }

            @Override
            protected void hookOnNext(UniversalResponse response) {
                if (response instanceof UniversalResponse.Content) {
                    contentDelivered.set(true);
                    cancel();
                    return;
                }
                request(1);
            }
        });

        org.awaitility.Awaitility.await()
                .atMost(Duration.ofSeconds(1))
                .untilTrue(contentDelivered);
        assertRuntimeSave(answer, taskId, AgentRuntimeStatus.COMPLETED);
        verify(taskLifecycleService).completeTask(taskId);
        verify(orchestratorService, never()).cancelExecution(taskId);
        verify(transcriptService, never()).cancel(any(AgentRuntimeCorrelationIds.class), any());
        verify(taskLifecycleService, never()).acknowledgeCancellation(taskId);
    }

    @Test
    void handleStreamDoesNotExposeKnowledgeContextAsFinalCitation() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, List.of(pageId));
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of(
                        "sourceCount", 1,
                        "truncated", false,
                        "policy", "UNTRUSTED_REFERENCE_ONLY",
                        "sources", List.of(Map.of(
                                "ordinal", 1,
                                "source", "Checkout KB",
                                "docType", "knowledge_page",
                                "chunkId", "kb-" + pageId,
                                "pageId", pageId.toString()
                        )),
                        "snippets", List.of(Map.of(
                                "ordinal", 1,
                                "source", "Checkout KB",
                                "docType", "knowledge_page",
                                "chunkId", "kb-" + pageId,
                                "pageId", pageId.toString(),
                                "text", "Use retry coverage for temporary PSP failures.",
                                "truncated", false
                        ))
                )
        ));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("Workflow done")));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.StatusUpdate status
                        && status.text().contains("Подготавливаю"))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        SaveTurnCommand persisted = assertRuntimeSave(
                "Workflow done", taskId, AgentRuntimeStatus.COMPLETED
        );
        assertAcceptedRequest(request);
        assertThat(persisted.assistant().finalPrompt()).contains("workflow_context_retrieved");
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void syncAndStreamExposeOnlyCanonicalCitationsReturnedByAtomicSave() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of(
                        "sourceCount", 1,
                        "truncated", false,
                        "policy", "UNTRUSTED_REFERENCE_ONLY",
                        "sources", List.of(),
                        "snippets", List.of(Map.of(
                                "source", "legacy-decoy.txt",
                                "chunkId", "legacy-decoy",
                                "text", "legacy decoy",
                                "truncated", false
                        ))
                )
        ));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        UUID assistantId = UUID.randomUUID();
        AgentRuntimeCitation citation = new AgentRuntimeCitation(
                UUID.randomUUID(), assistantId, 0, evidenceId, UUID.randomUUID(), UUID.randomUUID(),
                "canonical", "a".repeat(64), "canonical excerpt", "canonical.txt", 0.9d
        );
        var projectedCitations = AgentRuntimeCitationProjector.project(List.of(citation));
        AgentRuntimeResult result = new AgentRuntimeResult(
                "grounded answer",
                false,
                List.of(),
                List.of(),
                AgentRuntimeStatus.COMPLETED,
                List.of(evidenceId)
        );
        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(result));
        doAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            savedCommand.set(command);
            return Mono.just(TurnWriteResult.from(command, assistantId, projectedCitations));
        }).when(turnWriter).save(any(SaveTurnCommand.class));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.sourceCitations()).singleElement().satisfies(source -> {
                        assertThat(source.sourceName()).isEqualTo("canonical.txt");
                        assertThat(source.metadata())
                                .containsEntry("evidenceId", evidenceId.toString())
                                .containsEntry("provenance", "EVIDENCE_LEDGER");
                    });
                })
                .verifyComplete();

        StepVerifier.create(handler.handleStream(request, taskId).collectList())
                .assertNext(events -> {
                    List<UniversalResponse.Sources> sources = events.stream()
                            .filter(UniversalResponse.Sources.class::isInstance)
                            .map(UniversalResponse.Sources.class::cast)
                            .toList();
                    assertThat(sources).singleElement().satisfies(event -> {
                        assertThat(event.sources()).singleElement().satisfies(source -> {
                            assertThat(source.sourceName()).isEqualTo("canonical.txt");
                            assertThat(source.metadata())
                                    .containsEntry("evidenceId", evidenceId.toString())
                                    .doesNotContainEntry("event", "workflow_context_retrieved");
                        });
                    });
                })
                .verifyComplete();

        assertThat(runtimeCommit(assertRuntimeSave(
                "grounded answer", taskId, AgentRuntimeStatus.COMPLETED
        )).evidenceIds()).containsExactly(evidenceId);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleStreamEmitsRuntimeTraceEventAndSavesTrace() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> runtimeTrace = List.of(Map.of(
                "event", "agent_runtime_final_answer",
                "message", "Runtime completed",
                "details", Map.of(
                        "status", "COMPLETED",
                        "plan", List.of(Map.of("stepId", "step-1", "agentName", "agent")),
                        "steps", List.of(Map.of("agentName", "agent", "status", "SUCCESS", "summary", "Workflow done"))
                )
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(new AgentRuntimeResult("Workflow done", false, List.of(), runtimeTrace,
                null,
                java.util.List.of())));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("agent_runtime_final_answer")
                        && trace.details().get("status").equals("COMPLETED"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        List<Map<String, Object>> persistedTrace = assertRuntimeSave(
                "Workflow done", taskId, AgentRuntimeStatus.COMPLETED
        ).assistant().workflowTrace();
        assertThat(persistedTrace).hasSize(2);
        assertThat(runtimeStatusDetails(persistedTrace.getLast()))
                .containsEntry("runtimeStatus", "COMPLETED");
        verifyNoInteractions(orchestratorService);
        verify(taskLifecycleService).completeTask(taskId);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleStreamPersistsRouteTraceFromReactorContext() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> routeTrace = List.of(Map.of(
                "event", "route_decided",
                "message", "Request routed to AGENT_WORKFLOW",
                "details", Map.of("handler", "AGENT_WORKFLOW", "reason", "agent_mode")
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("Workflow done")));

        StepVerifier.create(handler.handleStream(request, taskId)
                .contextWrite(context -> context.put(AgentWorkflowUseCase.ROUTE_TRACE_CONTEXT_KEY, routeTrace)))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("route_decided")
                        && trace.details().get("handler").equals("AGENT_WORKFLOW"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        List<Map<String, Object>> persistedTrace = assertRuntimeSave(
                "Workflow done", taskId, AgentRuntimeStatus.COMPLETED
        ).assistant().workflowTrace();
        assertTraceContainsBaseWithCorrelation(
                persistedTrace.getFirst(), routeTrace.getFirst(), sessionId, taskId
        );
        assertThat(runtimeStatusDetails(persistedTrace.getLast()))
                .containsEntry("runtimeStatus", "COMPLETED");
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleSyncUsesRuntimeLoopWhenEnabledAndRuntimeReturnsFinalAnswer() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentWorkflowUseCase handler = handler(properties);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> runtimeTrace = List.of(Map.of(
                "event", "agent_runtime_final_answer",
                "message", "Runtime completed",
                "details", Map.of("answerLength", 14)
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(new AgentRuntimeResult("Runtime answer", false, List.of(), runtimeTrace,
                null,
                java.util.List.of())));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> assertThat(response.answer()).isEqualTo("Runtime answer"))
                .verifyComplete();

        List<Map<String, Object>> persistedTrace = assertRuntimeSave(
                "Runtime answer", taskId, AgentRuntimeStatus.COMPLETED
        ).assistant().workflowTrace();
        assertTraceContainsBaseWithCorrelation(
                persistedTrace.getFirst(), runtimeTrace.getFirst(), sessionId, taskId
        );
        assertThat(runtimeStatusDetails(persistedTrace.getLast()))
                .containsEntry("runtimeStatus", "COMPLETED");
        verifyNoInteractions(orchestratorService);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleSyncPersistsControlledRuntimeAnswer() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentWorkflowUseCase handler = handler(properties);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> runtimeTrace = List.of(Map.of(
                "event", "agent_runtime_final_answer",
                "message", "Runtime returned controlled answer",
                "details", Map.of("controlledStop", true, "rationale", "no explicit agent")
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(new AgentRuntimeResult(
                        "Runtime controlled answer",
                        true,
                        List.of(),
                        runtimeTrace,
                        AgentRuntimeStatus.CONTROLLED_STOP,
                        java.util.List.of()
                )));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo("Runtime controlled answer");
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.CONTROLLED_STOP);
                })
                .verifyComplete();

        List<Map<String, Object>> persistedTrace = assertRuntimeSave(
                "Runtime controlled answer", taskId, AgentRuntimeStatus.CONTROLLED_STOP
        ).assistant().workflowTrace();
        assertTraceContainsBaseWithCorrelation(
                persistedTrace.getFirst(), runtimeTrace.getFirst(), sessionId, taskId
        );
        assertThat(runtimeStatusDetails(persistedTrace.getLast()))
                .containsEntry("runtimeStatus", "CONTROLLED_STOP");
        verify(taskLifecycleService).markTaskControlledStop(taskId);
        verify(taskLifecycleService, never()).failTask(eq(taskId), any());
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleStreamReturnsErrorWhenAgentWorkflowFeatureIsDisabled() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEnabled(false);
        AgentWorkflowUseCase handler = handler(properties);
        UniversalRequest request = request(UUID.randomUUID(), null, null);

        StepVerifier.create(handler.handleStream(request, UUID.randomUUID()))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error error
                        && error.message().equals("Агентский режим отключен конфигурацией."))
                .verifyComplete();

        verifyNoInteractions(
                conversationSessionService,
                turnAcceptanceService,
                turnWriter,
                contextEnricher,
                orchestratorService
        );
    }

    @Test
    void handleStreamDisablesDetailedTraceButPersistsTerminalStatusEnvelope() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEmitTrace(false);
        AgentWorkflowUseCase handler = handler(properties);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> runtimeTrace = List.of(Map.of(
                "event", "agent_runtime_final_answer",
                "message", "Runtime completed",
                "details", Map.of("status", "COMPLETED")
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(new AgentRuntimeResult("Workflow done", false, List.of(), runtimeTrace,
                null,
                java.util.List.of())));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.COMPLETED)
                .verifyComplete();

        List<Map<String, Object>> persistedTrace = assertRuntimeSave(
                "Workflow done", taskId, AgentRuntimeStatus.COMPLETED
        ).assistant().workflowTrace();
        assertThat(persistedTrace).hasSize(1);
        assertThat(runtimeStatusDetails(persistedTrace.getFirst()))
                .containsEntry("runtimeStatus", "COMPLETED");
        verifyNoInteractions(orchestratorService);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleStreamPersistsWorkflowErrorTurnAndEmitsFailedTrace() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        RuntimeException internalError = new RuntimeException(
                "R2DBC commit; transaction rolled back: ROLLBACK due to internal_table"
        );
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.error(internalError));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("workflow_failed")
                        && trace.details().get("failureCode").equals("AGENT_WORKFLOW_FAILED")
                        && trace.details().get("message").equals(
                                AgentWorkflowResponseComposer.WORKFLOW_FAILED_MESSAGE
                        ))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error error
                        && error.message().equals(AgentWorkflowResponseComposer.WORKFLOW_FAILED_MESSAGE))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.FAILED)
                .verifyComplete();

        SaveTurnCommand persisted = assertRuntimeSave(
                AgentWorkflowResponseComposer.WORKFLOW_FAILED_MESSAGE,
                taskId,
                AgentRuntimeStatus.FAILED
        );
        assertThat(persisted.acceptedTurn()).isSameAs(acceptedTurn.get());
        List<Map<String, Object>> persistedTrace = persisted.assistant().workflowTrace();
        assertThat(persistedTrace).hasSize(2);
        assertThat(runtimeStatusDetails(persistedTrace.getLast()))
                .containsEntry("runtimeStatus", "FAILED");
        assertThat(persistedTrace.toString())
                .doesNotContain("R2DBC", "ROLLBACK", "internal_table");
        verifyNoInteractions(orchestratorService, taskLifecycleService);
    }

    @Test
    void streamEmitsNothingUntilUserTurnIsDurablyAcceptedAndCanThenCancel() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AtomicBoolean accepted = new AtomicBoolean(false);
        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        doReturn(Mono.fromSupplier(() -> {
            accepted.set(true);
            return new AcceptedUserTurn(
                    sessionId, UUID.randomUUID(), request.query(), request.mode()
            );
        })).when(turnAcceptanceService).accept(any(AcceptTurnCommand.class));
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(orchestratorService.cancelExecution(taskId)).thenReturn(Mono.empty());
        StepVerifier.create(handler.handleStream(request, taskId))
                .assertNext(event -> {
                    assertThat(event).isInstanceOf(UniversalResponse.StatusUpdate.class);
                    assertThat(accepted).isTrue();
                })
                .thenCancel()
                .verify();

        ArgumentCaptor<AcceptTurnCommand> acceptCaptor = ArgumentCaptor.forClass(AcceptTurnCommand.class);
        verify(turnAcceptanceService).accept(acceptCaptor.capture());
        assertThat(acceptCaptor.getValue().sessionId()).isEqualTo(sessionId);
        assertThat(acceptCaptor.getValue().userContent()).isEqualTo(request.query());
        verifyNoInteractions(runtimeService);
    }

    @Test
    void missingTaskIdRejectsAgentRunBeforeDurableAcceptance() {
        AgentWorkflowUseCase handler = handler();
        UniversalRequest request = request(UUID.randomUUID(), null, null);

        StepVerifier.create(handler.handleStream(request, null))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("durable taskId"))
                .verify();

        verifyNoInteractions(
                conversationSessionService,
                turnAcceptanceService,
                turnWriter,
                runtimeService,
                orchestratorService
        );
    }

    @Test
    void foreignAttachmentAcceptanceFailureDoesNotPersistOpaqueOrLegacyTurn() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID foreignFileId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(foreignFileId), null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        doReturn(Mono.error(
                new SourceResolutionException(SourceFailureCode.SOURCE_FORBIDDEN, foreignFileId)
        )).when(turnAcceptanceService).accept(eq(expectedAcceptCommand(request)));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("agent_source_resolution_failed")
                        && trace.details().get("failureCode").equals("SOURCE_NOT_FOUND"))
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("workflow_failed"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error response
                        && !response.message().contains(foreignFileId.toString()))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.FAILED)
                .verifyComplete();

        verify(turnWriter, never()).save(any(SaveTurnCommand.class));
        verifyNoInteractions(contextEnricher, runtimeService, orchestratorService);
    }

    @Test
    void foreignLinkedKnowledgePageFailsBeforePreparingOrAnyTurnPersistence() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID foreignPageId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(), List.of(foreignPageId));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        doReturn(Mono.error(
                new SourceResolutionException(SourceFailureCode.SOURCE_FORBIDDEN, foreignPageId)
        )).when(turnAcceptanceService).accept(eq(expectedAcceptCommand(request)));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("agent_source_resolution_failed")
                        && trace.details().get("failureCode").equals("SOURCE_NOT_FOUND"))
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("workflow_failed"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error response
                        && !response.message().contains(foreignPageId.toString()))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.FAILED)
                .verifyComplete();

        verify(turnWriter, never()).save(any(SaveTurnCommand.class));
        verifyNoInteractions(contextEnricher, runtimeService, orchestratorService);
    }

    @Test
    void regenerationKeepsOriginalRequestAndPersistsAssistantUnderAcceptedUser() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID parentUserId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "regenerate answer",
                sessionId,
                parentUserId,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AcceptedUserTurn acceptedTurn = new AcceptedUserTurn(
                sessionId, parentUserId, request.query(), request.mode()
        );
        AgentContext context = new AgentContext(Map.of("query", request.query()));
        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        this.acceptedTurn.set(acceptedTurn);
        doReturn(Mono.just(acceptedTurn))
                .when(turnAcceptanceService).accept(eq(expectedAcceptCommand(request)));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(context));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("regenerated")));
        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> assertThat(response.answer()).isEqualTo("regenerated"))
                .verifyComplete();

        verify(contextEnricher).enrich(same(request));
        verify(runtimeService).run(same(request), any(AgentContext.class), eq(taskId));
        SaveTurnCommand persisted = assertRuntimeSave(
                "regenerated", taskId, AgentRuntimeStatus.COMPLETED
        );
        assertThat(persisted.acceptedTurn()).isSameAs(acceptedTurn);
        assertThat(runtimeCommit(persisted).evidenceIds()).isEmpty();
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleSyncPersistsGenericRuntimeFailureWithRunCorrelation() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        IllegalStateException internalError = new IllegalStateException(
                "R2DBC commit; transaction rolled back: ROLLBACK due to internal_table"
        );
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(context));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.error(internalError));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo(AgentWorkflowResponseComposer.WORKFLOW_FAILED_MESSAGE);
                    assertThat(response.answer()).doesNotContain("R2DBC", "ROLLBACK", "internal_table");
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.FAILED);
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService).run(eq(request), contextCaptor.capture(), eq(taskId));
        AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.from(contextCaptor.getValue());
        assertRuntimeCorrelation(correlationIds, sessionId, taskId);
        SaveTurnCommand persisted = assertRuntimeSave(
                AgentWorkflowResponseComposer.WORKFLOW_FAILED_MESSAGE,
                taskId,
                AgentRuntimeStatus.FAILED
        );
        assertThat(persisted.acceptedTurn()).isSameAs(acceptedTurn.get());
        List<Map<String, Object>> persistedTrace = persisted.assistant().workflowTrace();
        assertPersistedCorrelation(correlationIds, persistedTrace);
        assertThat(persistedTrace.toString()).contains("workflow_failed").contains("FAILED");
        assertThat(persistedTrace.toString())
                .doesNotContain("R2DBC", "ROLLBACK", "internal_table");
        verify(taskLifecycleService).failTaskAfterTerminalResponse(taskId, internalError);
    }

    @Test
    void handleSyncBoundsAssistantPersistenceByTheSameAbsoluteDeadline() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeMaxDurationSeconds(1);
        properties.setRuntimeTerminalPersistenceGraceMillis(25);
        AgentWorkflowUseCase handler = handler(properties);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request))
                .thenReturn(Mono.just(new AgentContext(Map.of("query", request.query()))));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("computed before persistence")));
        doAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            if (runtimeCommit(command).runtimeStatus() == AgentRuntimeStatus.COMPLETED) {
                return Mono.never();
            }
            savedCommand.set(command);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
        }).when(turnWriter).save(any(SaveTurnCommand.class));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.TIMEOUT);
                    assertThat(response.answer())
                            .isEqualTo(AgentWorkflowResponseComposer.WORKFLOW_TIMEOUT_MESSAGE);
                })
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        assertRuntimeSave(
                AgentWorkflowResponseComposer.WORKFLOW_TIMEOUT_MESSAGE,
                taskId,
                AgentRuntimeStatus.TIMEOUT
        );
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleSyncPersistsOpaqueSourceFailureWithoutRunningAgent() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID foreignFileId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(foreignFileId), null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        SourceResolutionException forbidden = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                foreignFileId
        );

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.error(forbidden));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND.publicMessage());
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.FAILED);
                    assertThat(response.answer()).doesNotContain(foreignFileId.toString());
                })
                .verifyComplete();

        SaveTurnCommand persisted = assertRuntimeSave(
                SourceFailureCode.SOURCE_NOT_FOUND.publicMessage(),
                taskId,
                AgentRuntimeStatus.FAILED
        );
        assertThat(persisted.acceptedTurn()).isSameAs(acceptedTurn.get());
        assertThat(persisted.assistant().workflowTrace().toString())
                .contains("SOURCE_NOT_FOUND")
                .contains("FAILED")
                .doesNotContain("SOURCE_FORBIDDEN")
                .doesNotContain(foreignFileId.toString());
        verifyNoInteractions(runtimeService, orchestratorService);
    }

    @Test
    void handleSyncPersistsTypedNotReadyAfterUserAndBindingWereAccepted() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(fileId), null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AcceptedUserTurn accepted = new AcceptedUserTurn(
                sessionId,
                UUID.randomUUID(),
                request.query(),
                request.mode()
        ).withSourceContext(new AcceptedTurnSourceContext(
                List.of(fileId),
                List.of(),
                List.of(new SourceHandle(
                        sourceId,
                        UUID.randomUUID(),
                        "upload.txt",
                        List.of(),
                        "a".repeat(64),
                        "text/plain",
                        42,
                        SourceLifecycleStatus.INDEXING,
                        null,
                        null,
                        Instant.parse("2026-07-10T08:00:00Z"),
                        null
                )),
                true
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        acceptedTurn.set(accepted);
        doReturn(Mono.just(accepted))
                .when(turnAcceptanceService).accept(eq(expectedAcceptCommand(request)));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo(SourceFailureCode.SOURCE_NOT_READY.publicMessage());
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.INCOMPLETE);
                })
                .verifyComplete();

        assertThat(assertRuntimeSave(
                SourceFailureCode.SOURCE_NOT_READY.publicMessage(),
                taskId,
                AgentRuntimeStatus.INCOMPLETE
        ).acceptedTurn()).isSameAs(accepted);

        verifyNoInteractions(contextEnricher, runtimeService, orchestratorService);
    }

    @Test
    void handleSyncHandsInheritedCanonicalSourceToRagBeforeNativePlanner() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UniversalRequest request = request(
                "Which canonical token does it define?",
                sessionId,
                null,
                null
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AcceptedUserTurn accepted = new AcceptedUserTurn(
                sessionId,
                request.clientTurnId(),
                request.query(),
                request.mode()
        ).withSourceContext(new AcceptedTurnSourceContext(
                List.of(),
                List.of(pageId),
                List.of(new SourceHandle(
                        sourceId,
                        versionId,
                        "policy.txt",
                        List.of(),
                        "b".repeat(64),
                        "text/plain",
                        42,
                        SourceLifecycleStatus.READY,
                        null,
                        null,
                        Instant.parse("2026-07-10T08:00:00Z"),
                        Instant.parse("2026-07-10T08:00:01Z")
                )),
                true
        ));
        SourceCitation citation = new SourceCitation(
                "policy.txt",
                "Canonical token: CANONICAL-42",
                Map.of("sourceId", sourceId.toString(), "versionId", versionId.toString()),
                "chunk-1",
                0.99f
        );
        RagQueryResponse ragResponse = new RagQueryResponse(
                "CANONICAL-42",
                List.of(citation),
                sessionId,
                List.of(),
                "grounded prompt",
                null,
                null,
                3,
                5L,
                "fast-extractive"
        );

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        acceptedTurn.set(accepted);
        doReturn(Mono.just(accepted))
                .when(turnAcceptanceService).accept(eq(expectedAcceptCommand(request)));
        when(ragApplicationService.processAcceptedTurnAsync(
                same(accepted), any(AssistantTurnRequest.class), eq(taskId)))
                .thenReturn(Mono.just(ragResponse));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo("CANONICAL-42");
                    assertThat(response.sourceCitations()).containsExactly(citation);
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                })
                .verifyComplete();

        ArgumentCaptor<AssistantTurnRequest> effective = ArgumentCaptor.forClass(AssistantTurnRequest.class);
        verify(ragApplicationService).processAcceptedTurnAsync(
                same(accepted), effective.capture(), eq(taskId));
        assertThat(effective.getValue().knowledgePageIds()).containsExactly(pageId);
        verifyNoInteractions(contextEnricher, runtimeService, orchestratorService);
    }

    @Test
    void handleSyncKeepsGroundedKnowledgeMutationInNativeRuntime() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UniversalRequest request = request(
                "Переименуй страницу Knowledge http://localhost:8080/knowledge/"
                        + pageId
                        + "/edit в «[AE2E-20260726-140726-ACAAF5] Граничное ограничение количества товаров». "
                        + "Содержимое и расположение страницы не изменяй.",
                sessionId,
                null,
                List.of(pageId)
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AcceptedUserTurn accepted = new AcceptedUserTurn(
                sessionId,
                request.clientTurnId(),
                request.query(),
                request.mode()
        ).withSourceContext(new AcceptedTurnSourceContext(
                List.of(),
                List.of(pageId),
                List.of(new SourceHandle(
                        sourceId,
                        versionId,
                        "knowledge-page.md",
                        List.of(),
                        "c".repeat(64),
                        "text/markdown",
                        42,
                        SourceLifecycleStatus.READY,
                        null,
                        null,
                        Instant.parse("2026-07-10T08:00:00Z"),
                        Instant.parse("2026-07-10T08:00:01Z")
                )),
                true
        ));
        UniversalRequest effectiveRequest = accepted.effectiveRequest(request);
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", effectiveRequest.query(),
                "mode", "AGENT"
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        acceptedTurn.set(accepted);
        doReturn(Mono.just(accepted))
                .when(turnAcceptanceService).accept(eq(expectedAcceptCommand(request)));
        when(contextEnricher.enrich(effectiveRequest)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(effectiveRequest), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("Страница переименована.")));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo("Страница переименована.");
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                })
                .verifyComplete();

        verify(runtimeService).run(eq(effectiveRequest), any(AgentContext.class), eq(taskId));
        verify(ragApplicationService, never()).processAcceptedTurnAsync(
                any(AcceptedUserTurn.class), any(AssistantTurnRequest.class), any(UUID.class));
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleSyncKeepsUnsupportedKnowledgeCreateInNativeRuntimeBeforeQuotedSourceInference() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(
                "Создай в пространстве 95a4b388-adc7-41cb-aa57-8171cfaa7107 страницу "
                        + "\"[AE2E-20260726-140726-ACAAF5] Правила проверки корзины\" "
                        + "с кратким описанием границы 37/38.",
                sessionId,
                null,
                null
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT"
        ));

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer(
                        "Создание Knowledge-страниц через агентский чат сейчас не поддерживается."
                )));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).contains("не поддерживается");
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                })
                .verifyComplete();

        verify(runtimeService).run(eq(request), any(AgentContext.class), eq(taskId));
        verify(ragApplicationService, never()).processAcceptedTurnAsync(
                any(AcceptedUserTurn.class), any(AssistantTurnRequest.class), any(UUID.class));
        verifyNoInteractions(orchestratorService);
    }

    @Test
    void handleSyncHandsUnscopedFileInventoryToRagBeforeNativePlanner() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(
                "какие файлы еще есть в системе?",
                sessionId,
                null,
                null
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        RagQueryResponse ragResponse = new RagQueryResponse(
                "Другие доступные файлы:\n- policy.txt",
                List.of(),
                sessionId,
                List.of(),
                "file inventory",
                null,
                null,
                0,
                5L,
                "fast-extractive"
        );

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(ragApplicationService.processAcceptedTurnAsync(
                any(AcceptedUserTurn.class), any(AssistantTurnRequest.class), eq(taskId)))
                .thenReturn(Mono.just(ragResponse));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).isEqualTo("Другие доступные файлы:\n- policy.txt");
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                })
                .verifyComplete();

        verify(ragApplicationService).processAcceptedTurnAsync(
                same(acceptedTurn.get()), any(AssistantTurnRequest.class), eq(taskId));
        verifyNoInteractions(contextEnricher, runtimeService, orchestratorService);
    }

    @Test
    void handleStreamHandsUnscopedFileInventoryToRagBeforeNativePlanner() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(
                "какие файлы еще есть в системе?",
                sessionId,
                null,
                null
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(ragApplicationService.processAcceptedTurnStream(
                any(AcceptedUserTurn.class), any(AssistantTurnRequest.class), eq(taskId)))
                .thenReturn(Flux.just(
                        new AssistantStreamEvent.Content("Другие доступные файлы:\n- policy.txt"),
                        new AssistantStreamEvent.Done("done")
                ));

        StepVerifier.create(handler.handleStream(request, taskId).collectList())
                .assertNext(events -> {
                    assertThat(events).contains(new UniversalResponse.Content(
                            "Другие доступные файлы:\n- policy.txt"
                    ));
                    assertThat(events).anyMatch(UniversalResponse.Done.class::isInstance);
                })
                .verifyComplete();

        verify(ragApplicationService).processAcceptedTurnStream(
                same(acceptedTurn.get()), any(AssistantTurnRequest.class), eq(taskId));
        verifyNoInteractions(contextEnricher, runtimeService, orchestratorService);
    }

    @Test
    void handleSyncHandsStandaloneFileNameToRagBeforeNativePlanner() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        String fileName = "scale-028-очень-длинное-unicode-имя-ёж-über-проверка.txt";
        UniversalRequest request = request(fileName, sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        RagQueryResponse ragResponse = new RagQueryResponse(
                "Fixture 028: deterministic scale inventory content.",
                List.of(),
                sessionId,
                List.of(),
                "file content",
                null,
                null,
                0,
                5L,
                "fast-indexed-extractive"
        );

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(ragApplicationService.processAcceptedTurnAsync(
                any(AcceptedUserTurn.class), any(AssistantTurnRequest.class), eq(taskId)))
                .thenReturn(Mono.just(ragResponse));

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.answer()).contains("Fixture 028");
                    assertThat(response.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
                })
                .verifyComplete();

        verify(ragApplicationService).processAcceptedTurnAsync(
                same(acceptedTurn.get()), any(AssistantTurnRequest.class), eq(taskId));
        verifyNoInteractions(contextEnricher, runtimeService, orchestratorService);
    }

    @Test
    void handleStreamMapsRetryableSourceReadFailureToIncomplete() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(fileId), null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        SourceResolutionException readFailure = new SourceResolutionException(
                SourceFailureCode.EXTRACTION_FAILED,
                fileId,
                new IllegalStateException("private disk details")
        );

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.error(readFailure));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("agent_source_resolution_failed")
                        && trace.details().get("failureCode").equals("EXTRACTION_FAILED"))
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("workflow_failed"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error response
                        && response.message().equals(SourceFailureCode.EXTRACTION_FAILED.publicMessage())
                        && !response.message().contains("private disk details"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.INCOMPLETE)
                .verifyComplete();

        SaveTurnCommand persisted = assertRuntimeSave(
                SourceFailureCode.EXTRACTION_FAILED.publicMessage(),
                taskId,
                AgentRuntimeStatus.INCOMPLETE
        );
        assertThat(persisted.assistant().workflowTrace().toString())
                .doesNotContain("private disk details");

        verifyNoInteractions(runtimeService, orchestratorService);
    }

    @Test
    void handleStreamCancelsWorkflowExecutionOnSubscriberCancel() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(orchestratorService.cancelExecution(taskId)).thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        verify(orchestratorService).cancelExecution(taskId);
        ArgumentCaptor<AgentRuntimeCorrelationIds> cancelledCorrelation = ArgumentCaptor.forClass(
                AgentRuntimeCorrelationIds.class
        );
        verify(transcriptService).cancel(
                cancelledCorrelation.capture(),
                eq("Агентский сценарий остановлен пользователем.")
        );
        assertRuntimeCorrelation(cancelledCorrelation.getValue(), sessionId, taskId);
        SaveTurnCommand persisted = assertRuntimeSave(
                "Агентский сценарий остановлен пользователем.",
                taskId,
                AgentRuntimeStatus.CANCELLED
        );
        assertThat(persisted.acceptedTurn()).isSameAs(acceptedTurn.get());
        Map<String, Object> cancellationDetails = runtimeStatusDetails(
                persisted.assistant().workflowTrace().getLast()
        );
        assertThat(cancellationDetails)
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("branchId", acceptedTurn.get().branchId().toString())
                .containsEntry("turnId", acceptedTurn.get().turnId().toString())
                .containsEntry("taskId", taskId.toString())
                .containsKey("runId")
                .doesNotContainKeys("executionId", "workspaceId", "toolCallId");
        verify(taskLifecycleService).acknowledgeCancellation(taskId);
    }

    @Test
    void handleStreamFinalizesNativeRunWhenControlPathAlreadyCancelledTask() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.CANCELLED));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        verify(orchestratorService, never()).cancelExecution(taskId);
        verify(transcriptService).cancel(
                any(AgentRuntimeCorrelationIds.class),
                eq("Агентский сценарий остановлен пользователем.")
        );
        assertThat(assertRuntimeSave(
                "Агентский сценарий остановлен пользователем.",
                taskId,
                AgentRuntimeStatus.CANCELLED
        ).acceptedTurn()).isSameAs(acceptedTurn.get());
        verify(taskLifecycleService).acknowledgeCancellation(taskId);
    }

    @Test
    void handleStreamPersistsCancellationWhileControlRequestAwaitsOwnerAcknowledgement() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(taskLifecycleService.getTaskStatus(taskId))
                .thenReturn(Mono.just(TaskStatus.CANCELLATION_REQUESTED));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        verify(orchestratorService, never()).cancelExecution(taskId);
        verify(transcriptService).cancel(
                any(AgentRuntimeCorrelationIds.class),
                eq("Агентский сценарий остановлен пользователем.")
        );
        assertThat(assertRuntimeSave(
                "Агентский сценарий остановлен пользователем.",
                taskId,
                AgentRuntimeStatus.CANCELLED
        ).acceptedTurn()).isSameAs(acceptedTurn.get());
        verify(taskLifecycleService).acknowledgeCancellation(taskId);
    }

    @Test
    void handleStreamDoesNotPersistCancellationWhenTaskIsAlreadyFailed() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.FAILED));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        verify(orchestratorService, never()).cancelExecution(taskId);
        verify(turnWriter, never()).save(any(SaveTurnCommand.class));
    }

    @Test
    void handleStreamPersistsRuntimeRejectedTraceOnSubscriberCancel() {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        UniversalResponse.WorkflowTrace rejectedTrace = new UniversalResponse.WorkflowTrace(
                "runtime.rejected",
                "Runtime execution rejected by the user.",
                Map.of("controlCommand", "REJECT", "status", "REJECTED")
        );

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(orchestratorService.cancelExecution(taskId)).thenReturn(Mono.empty());
        when(taskLifecycleService.workflowTraceEvents(taskId)).thenReturn(List.of(rejectedTrace));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        SaveTurnCommand persisted = assertRuntimeSave(
                "Runtime execution rejected by the user.",
                taskId,
                AgentRuntimeStatus.CANCELLED
        );
        assertThat(persisted.acceptedTurn()).isSameAs(acceptedTurn.get());
        assertThat(persisted.assistant().workflowTrace()).hasSize(2);
        Map<String, Object> savedTrace = persisted.assistant().workflowTrace().getFirst();
        assertThat(savedTrace)
                .containsEntry("event", "runtime.rejected")
                .containsEntry("message", "Runtime execution rejected by the user.");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "E2E012_SLOW_CHUNKS",
            "E2E018_DONE_ONLY",
            "E2E019_STREAM_ERROR_BEFORE_CONTENT",
            "E2E095_RUNTIME_TIMEOUT",
            "E2E096_RUNTIME_CONTROLLED_STOP"
    })
    void queryTextCannotActivateWorkflowFaults(String marker) {
        AgentWorkflowUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(marker + " must remain ordinary user text", sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(conversationSessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(runtimeAnswer("ordinary runtime response")));

        StepVerifier.create(handler.handleStream(request, taskId).collectList())
                .assertNext(events -> {
                    assertThat(events)
                            .filteredOn(UniversalResponse.Content.class::isInstance)
                            .singleElement()
                            .isEqualTo(new UniversalResponse.Content("ordinary runtime response"));
                    assertThat(events).anySatisfy(event -> {
                        assertThat(event).isInstanceOf(UniversalResponse.Done.class);
                        assertThat(((UniversalResponse.Done) event).runtimeStatus())
                                .isEqualTo(AgentRuntimeStatus.COMPLETED);
                    });
                })
                .verifyComplete();

        verify(runtimeService).run(eq(request), any(AgentContext.class), eq(taskId));
        assertRuntimeSave(
                "ordinary runtime response", taskId, AgentRuntimeStatus.COMPLETED
        );
        verifyNoInteractions(orchestratorService);
    }

    private UniversalRequest request(UUID sessionId, List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return request("Build regression tests", sessionId, fileIds, knowledgePageIds);
    }

    private SourceCitation provenanceCitation(String sourceName) {
        return new SourceCitation(
                sourceName,
                "Authoritative excerpt",
                Map.of(
                        "retrievalPath", "PROVENANCE_FOLLOW_UP",
                        "sourceId", UUID.randomUUID().toString(),
                        "versionId", UUID.randomUUID().toString(),
                        "contentHash", "a".repeat(64)
                ),
                "chunk-1",
                0.91f
        );
    }

    private RagAnswer provenanceAnswer(String content, SourceCitation citation) {
        return new RagAnswer(
                content,
                List.of(citation),
                List.of(),
                "PROVENANCE_FOLLOW_UP",
                null,
                null,
                0,
                1L,
                "evidence-ledger-provenance"
        );
    }

    private DirectRagEvidenceCommitService.PreparedEvidenceCommit preparedProvenanceCommit(
            AcceptedUserTurn turn,
            UUID taskId,
            UUID evidenceId,
            SourceCitation citation
    ) {
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(turn.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(turn.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(turn.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
        return new DirectRagEvidenceCommitService.PreparedEvidenceCommit(
                correlation,
                List.of(evidenceId),
                List.of(citation)
        );
    }

    private UniversalRequest request(String query, UUID sessionId, List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                null,
                null,
                null,
                fileIds,
                knowledgePageIds,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }

    private AgentWorkflowUseCase handler() {
        return handler(new AgentWorkflowProperties());
    }

    private AgentWorkflowUseCase handler(AgentWorkflowProperties properties) {
        properties.setRolloutWarningsEnabled(false);
        lenient().when(transcriptService.enabled()).thenReturn(true);
        lenient().when(transcriptService.cancel(any(AgentRuntimeCorrelationIds.class), any()))
                .thenReturn(Mono.empty());
        lenient().when(provenanceFollowUpService.answer(any(AcceptedUserTurn.class)))
                .thenReturn(Mono.empty());
        lenient().when(turnAcceptanceService.accept(any(AcceptTurnCommand.class)))
                .thenAnswer(invocation -> {
                    AcceptTurnCommand command = invocation.getArgument(0);
                    acceptedCommand.set(command);
                    UUID userMessageId = command.parentMessageId() == null
                            ? UUID.randomUUID()
                            : command.parentMessageId();
                    AcceptedUserTurn turn = new AcceptedUserTurn(
                            command.sessionId(),
                            userMessageId,
                            command.userContent(),
                            command.interactionMode()
                    );
                    acceptedTurn.set(turn);
                    return Mono.just(turn);
                });
        lenient().when(turnWriter.save(any(SaveTurnCommand.class)))
                .thenAnswer(invocation -> {
                    SaveTurnCommand command = invocation.getArgument(0);
                    savedCommand.set(command);
                    return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
                });
        return new AgentWorkflowUseCase(
                orchestratorService,
                conversationSessionService,
                turnAcceptanceService,
                turnWriter,
                new AgentTurnContextBuilder(contextEnricher),
                runtimeService,
                properties,
                () -> java.time.Instant.parse("2026-07-12T00:00:00Z"),
                namespace -> UUID.nameUUIDFromBytes(
                        (namespace + ":" + generatedIdSequence.incrementAndGet())
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                taskLifecycleService,
                backgroundSupervisor,
                provenanceFollowUpService,
                ragApplicationService,
                directRagEvidenceCommitService,
                new MultilingualDeterministicCommandParser(),
                transcriptService
        );
    }

    private SaveTurnCommand assertRuntimeSave(
            String assistantContent,
            UUID taskId,
            AgentRuntimeStatus runtimeStatus
    ) {
        SaveTurnCommand command = savedCommand.get();
        assertThat(command).as("durable assistant write command").isNotNull();
        assertThat(command.acceptedTurn()).isSameAs(acceptedTurn.get());
        assertThat(command.taskId()).isEqualTo(taskId);
        assertThat(command.assistant().content()).isEqualTo(assistantContent);
        TurnCommitMode.Runtime runtime = runtimeCommit(command);
        assertThat(runtime.runtimeStatus()).isEqualTo(runtimeStatus);
        assertThat(runtime.correlation().sessionId()).isEqualTo(command.acceptedTurn().sessionId());
        assertThat(runtime.correlation().branchId()).isEqualTo(command.acceptedTurn().branchId());
        assertThat(runtime.correlation().turnId()).isEqualTo(command.acceptedTurn().turnId());
        assertThat(runtime.correlation().taskId()).isEqualTo(taskId);
        return command;
    }

    private void assertAcceptedRequest(UniversalRequest request) {
        assertThat(acceptedCommand.get()).isEqualTo(expectedAcceptCommand(request));
    }

    private AcceptTurnCommand expectedAcceptCommand(UniversalRequest request) {
        return new AcceptTurnCommand(
                request.sessionId(),
                request.clientTurnId(),
                request.parentMessageId(),
                request.query(),
                request.fileIds(),
                request.knowledgePageIds(),
                request.promptUsages(),
                request.mode()
        );
    }

    private TurnCommitMode.Runtime runtimeCommit(SaveTurnCommand command) {
        assertThat(command.commitMode()).isInstanceOf(TurnCommitMode.Runtime.class);
        return (TurnCommitMode.Runtime) command.commitMode();
    }

    private AgentRuntimeResult runtimeAnswer(String answer) {
        return new AgentRuntimeResult(answer, false, List.of(), List.of(),
        null,
        java.util.List.of());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> runtimeStatusDetails(Object traceEvent) {
        if (!(traceEvent instanceof Map<?, ?> event)) {
            return Map.of();
        }
        Object details = event.get("details");
        return details instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private void assertRuntimeCorrelation(
            AgentRuntimeCorrelationIds correlationIds,
            UUID sessionId,
            UUID taskId
    ) {
        assertThat(correlationIds).isNotNull();
        assertThat(correlationIds.sessionId()).isEqualTo(sessionId);
        assertThat(correlationIds.taskId()).isEqualTo(taskId);
        assertThat(correlationIds.branchId()).isNotNull();
        assertThat(correlationIds.turnId()).isNotNull();
        assertThat(correlationIds.runId()).isNotNull();
        assertThat(acceptedTurn.get()).isNotNull();
        assertThat(correlationIds.branchId()).isEqualTo(acceptedTurn.get().branchId());
        assertThat(correlationIds.turnId()).isEqualTo(acceptedTurn.get().turnId());
        assertThat(List.of(
                correlationIds.sessionId(),
                correlationIds.branchId(),
                correlationIds.turnId(),
                correlationIds.taskId(),
                correlationIds.runId()
        )).doesNotHaveDuplicates();
        assertThat(correlationIds.executionId()).isNull();
        assertThat(correlationIds.workspaceId()).isNull();
        assertThat(correlationIds.toolCallId()).isNull();
    }

    private void assertTraceContainsBaseWithCorrelation(
            Object actualTrace,
            Map<String, Object> baseTrace,
            UUID sessionId,
            UUID taskId
    ) {
        assertThat(actualTrace).isInstanceOf(Map.class);
        Map<String, Object> actual = runtimeTraceMap(actualTrace);
        assertThat(actual)
                .containsEntry("event", baseTrace.get("event"))
                .containsEntry("message", baseTrace.get("message"));

        Map<String, Object> actualDetails = runtimeStatusDetails(actualTrace);
        Map<String, Object> baseDetails = runtimeStatusDetails(baseTrace);
        assertThat(actualDetails)
                .containsAllEntriesOf(baseDetails)
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("taskId", taskId.toString())
                .containsKeys("branchId", "turnId", "runId")
                .doesNotContainKeys("executionId", "workspaceId", "toolCallId");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> runtimeTraceMap(Object traceEvent) {
        return traceEvent instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private void assertPersistedCorrelation(
            AgentRuntimeCorrelationIds correlationIds,
            List<?> workflowTrace
    ) {
        assertThat(workflowTrace).isNotEmpty();
        assertThat(runtimeStatusDetails(workflowTrace.getLast()))
                .containsAllEntriesOf(correlationIds.toTraceMap())
                .doesNotContainKeys("executionId", "workspaceId", "toolCallId");
    }

    private boolean isThinking(UniversalResponse event, UniversalResponse.ThoughtStatus status) {
        return event instanceof UniversalResponse.ThinkingThought thought
                && thought.status() == status;
    }
}
