package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.assistant.contract.AssistantAgentInvocation;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.chat.domain.ChatHistoryFormatter;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.ChatService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnCommitMode;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.skills.application.SkillPromptRenderer;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ChatApplicationServiceTest {

    @Mock
    private ChatService chatService;

    @Mock
    private ConversationSessionService conversationSessionService;

    @Mock
    private TurnAcceptanceService turnAcceptanceService;

    @Mock
    private TurnWriter turnWriter;

    @Mock
    private ChatHistoryService chatHistoryService;

    @Mock
    private LlmRouterService llmRouterService;

    @Mock
    private SkillRuntimeService skillRuntimeService;

    @Mock
    private TurnTerminalStateCoordinator terminalStateCoordinator;

    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor =
            new OrchestrationBackgroundProcessSupervisor();

    @Test
    void streamingChatSavesTurnBeforeCompletingWithRequestIdentityContext() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        ChatRequest request = new ChatRequest(
                "question", sessionId, null, null, null, null, null, UUID.randomUUID());
        AtomicBoolean saveSubscribed = new AtomicBoolean(false);
        AtomicReference<SaveTurnCommand> savedCommand = new AtomicReference<>();
        AcceptedUserTurn acceptedTurn = stubAcceptedTurn(session, request);

        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenReturn(Flux.just(
                        responseChunk("Hello"),
                        responseChunk("Hello world"),
                        responseChunk("Hello world!")
                ));
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation ->
                Mono.deferContextual(context -> {
                    SaveTurnCommand command = invocation.getArgument(0);
                    savedCommand.set(command);
                    saveSubscribed.set(true);
                    if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                        return Mono.error(new IllegalStateException("missing request identity"));
                    }
                    return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
                }));

        StepVerifier.create(service().streamTurn(request.toAssistantTurnRequest(), taskId)
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "igor", List.of(), List.of())
                        )))
                .expectNextMatches(AssistantStreamEvent.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof AssistantStreamEvent.Content content
                        && content.text().equals("Hello"))
                .expectNextMatches(event -> event instanceof AssistantStreamEvent.Content content
                        && content.text().equals(" world"))
                .expectNextMatches(event -> event instanceof AssistantStreamEvent.Content content
                        && content.text().equals("!"))
                .expectNextMatches(event -> event instanceof AssistantStreamEvent.Statistics stats
                        && stats.model().equals("test-model"))
                .expectNextMatches(AssistantStreamEvent.Sources.class::isInstance)
                .expectNextMatches(AssistantStreamEvent.Done.class::isInstance)
                .verifyComplete();

        assertThat(saveSubscribed).isTrue();
        assertConversationSave(
                savedCommand.get(), acceptedTurn, taskId, "Hello world!", "test-model"
        );
    }

    @Test
    void streamingChatSavesCancelledPartialTurnWhenClientCancels() throws InterruptedException {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        ChatRequest request = new ChatRequest(
                "question", sessionId, null, null, null, null, null, UUID.randomUUID());
        CountDownLatch saveLatch = new CountDownLatch(1);
        AtomicReference<SaveTurnCommand> savedCommand = new AtomicReference<>();
        AcceptedUserTurn acceptedTurn = stubAcceptedTurn(session, request);

        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenReturn(Flux.concat(
                        Flux.just(responseChunk("partial answer")),
                        Flux.never()
                ));
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation ->
                Mono.deferContextual(context -> {
                    if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                        return Mono.error(new IllegalStateException("missing request identity"));
                    }
                    SaveTurnCommand command = invocation.getArgument(0);
                    savedCommand.set(command);
                    saveLatch.countDown();
                    return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
                }));
        when(terminalStateCoordinator.terminalize(taskId, TurnOutcome.CANCELLED, null))
                .thenReturn(Mono.empty());

        StepVerifier.create(service().processChatRequestStream(request, taskId)
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "igor", List.of(), List.of())
                        )))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("partial answer"))
                .thenCancel()
                .verify();

        assertThat(saveLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertConversationSave(
                savedCommand.get(), acceptedTurn, taskId, "partial answer", "test-model"
        );
        assertThat(savedCommand.get().outcome()).isEqualTo(TurnOutcome.CANCELLED);
        verify(terminalStateCoordinator).terminalize(taskId, TurnOutcome.CANCELLED, null);
        assertThat(backgroundSupervisor.snapshot().values())
                .singleElement()
                .satisfies(process -> {
                    assertThat(process.operation()).isEqualTo("chat-cancelled-response:" + taskId);
                    assertThat(process.status())
                            .isEqualTo(OrchestrationBackgroundProcessSupervisor.ProcessStatus.SUCCEEDED);
                });
    }

    @Test
    void streamingChatPersistsExplicitCancellationBeforeTheFirstContentToken() throws InterruptedException {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        ChatRequest request = new ChatRequest(
                "question", sessionId, null, null, null, null, null, UUID.randomUUID());
        CountDownLatch saveLatch = new CountDownLatch(1);
        AtomicReference<SaveTurnCommand> savedCommand = new AtomicReference<>();
        stubAcceptedTurn(session, request);

        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenReturn(Flux.never());
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation ->
                Mono.deferContextual(context -> {
                    if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                        return Mono.error(new IllegalStateException("missing request identity"));
                    }
                    SaveTurnCommand command = invocation.getArgument(0);
                    savedCommand.set(command);
                    saveLatch.countDown();
                    return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
                }));
        when(terminalStateCoordinator.terminalize(taskId, TurnOutcome.CANCELLED, null))
                .thenReturn(Mono.empty());

        StepVerifier.create(service().processChatRequestStream(request, taskId)
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "igor", List.of(), List.of())
                        )))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        assertThat(saveLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(savedCommand.get().assistant().content())
                .isEqualTo("Generation stopped by the user.");
        assertThat(savedCommand.get().outcome()).isEqualTo(TurnOutcome.CANCELLED);
        verify(terminalStateCoordinator).terminalize(taskId, TurnOutcome.CANCELLED, null);
    }

    @Test
    void streamingCustomAgentRequestIncludesEverySelectedCustomAgent() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<AssistantAgentInvocation> agentMentions = List.of(
                new AssistantAgentInvocation(
                        "alpha",
                        "E2EMultiAlpha",
                        "Alpha description",
                        "Answer from the alpha testing perspective.",
                        "alpha-model",
                        null,
                        true
                ),
                new AssistantAgentInvocation(
                        "beta",
                        "E2EMultiBeta",
                        "Beta description",
                        "Answer from the beta risk perspective.",
                        null,
                        null,
                        true
                )
        );
        ChatRequest request = new ChatRequest(
                "/E2EMultiAlpha\u00A0/E2EMultiBeta Run combined review",
                sessionId,
                null,
                null,
                agentMentions,
                null,
                null,
                UUID.randomUUID()
        );
        AcceptedUserTurn acceptedTurn = stubAcceptedTurn(session, request);
        AtomicReference<SaveTurnCommand> savedCommand = stubWriter();

        when(skillRuntimeService.hydrateAgents(eq(agentMentions), eq(taskId)))
                .thenReturn(Mono.just(agentMentions));
        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), eq("alpha-model")))
                .thenReturn(Mono.just("alpha-model"));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("alpha-model")))
                .thenAnswer(invocation -> {
                    Prompt prompt = invocation.getArgument(0);
                    String finalPrompt = prompt.getContents();

                    assertThat(finalPrompt)
                            .contains("### 1. E2EMultiAlpha")
                            .contains("Alpha description")
                            .contains("Answer from the alpha testing perspective.")
                            .contains("### 2. E2EMultiBeta")
                            .contains("Beta description")
                            .contains("Answer from the beta risk perspective.")
                            .contains("Run combined review")
                            .doesNotContain("/E2EMultiAlpha")
                            .doesNotContain("/E2EMultiBeta");

                    return Flux.just(responseChunk("combined"), responseChunk("combined answer"));
                });

        StepVerifier.create(service().processChatRequestStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("combined"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals(" answer"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Statistics stats
                        && stats.model().equals("alpha-model"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources sources
                        && sources.finalPrompt().contains("### 1. E2EMultiAlpha")
                        && sources.finalPrompt().contains("### 2. E2EMultiBeta"))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        assertConversationSave(
                savedCommand.get(), acceptedTurn, taskId, "combined answer", "alpha-model"
        );
    }

    @Test
    void streamingCustomAgentRequestIncludesAttachedSkillsInPrompt() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<AssistantSkillInvocation> skills = List.of(new AssistantSkillInvocation(
                "skill-review",
                "Review Skill",
                "Use for strict review checklists.",
                """
                        # Review Skill

                        ## When To Use
                        Use when reviewing generated test cases.

                        ## Instructions
                        Always mention the acceptance-risk matrix.
                        """,
                "https://github.com/example/repo/tree/main/skills/review",
                "1"
        ));
        List<AssistantAgentInvocation> agentMentions = List.of(new AssistantAgentInvocation(
                "alpha",
                "SkillfulAgent",
                "Agent with skills",
                "Follow the attached skills when they match the task.",
                null,
                skills,
                true
        ));
        ChatRequest request = new ChatRequest(
                "/SkillfulAgent Review this test",
                sessionId,
                null,
                null,
                agentMentions,
                null,
                null,
                UUID.randomUUID()
        );
        AcceptedUserTurn acceptedTurn = stubAcceptedTurn(session, request);
        AtomicReference<SaveTurnCommand> savedCommand = stubWriter();

        when(skillRuntimeService.hydrateAgents(eq(agentMentions), eq(taskId)))
                .thenReturn(Mono.just(agentMentions));
        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenAnswer(invocation -> {
                    Prompt prompt = invocation.getArgument(0);
                    String finalPrompt = prompt.getContents();

                    assertThat(finalPrompt)
                            .contains("### 1. SkillfulAgent")
                            .doesNotContain("You are executing user-created AI agents")
                            .contains("#### Review Skill")
                            .contains("Use when reviewing generated test cases.")
                            .contains("Always mention the acceptance-risk matrix.")
                            .contains("Review this test")
                            .doesNotContain("/SkillfulAgent");

                    return Flux.just(
                            responseChunk("skill-aware"),
                            responseChunk("skill-aware answer")
                    );
                });

        StepVerifier.create(service().processChatRequestStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("skill-aware"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals(" answer"))
                .expectNextMatches(UniversalResponse.Statistics.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources sources
                        && sources.finalPrompt().contains("#### Review Skill")
                        && sources.finalPrompt().contains("acceptance-risk matrix"))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        assertConversationSave(
                savedCommand.get(), acceptedTurn, taskId, "skill-aware answer", "test-model"
        );
    }

    @Test
    void emptyModelStreamFailsClosedInsteadOfEmittingSuccessfulDone() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        ChatRequest request = new ChatRequest(
                "question", sessionId, null, null, null, null, null, UUID.randomUUID());
        stubAcceptedTurn(session, request);

        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenReturn(Flux.empty());

        StepVerifier.create(service().processChatRequestStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.Statistics.class::isInstance)
                .expectNextMatches(UniversalResponse.Sources.class::isInstance)
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("assistant content must not be blank"))
                .verify();

        verify(turnWriter, never()).save(any());
    }

    private ChatApplicationService service() {
        return new ChatApplicationService(
                backgroundSupervisor,
                chatService,
                conversationSessionService,
                turnAcceptanceService,
                turnWriter,
                chatHistoryService,
                new ChatHistoryFormatter(),
                llmRouterService,
                skillRuntimeService,
                new SkillPromptRenderer(),
                terminalStateCoordinator
        );
    }

    private AcceptedUserTurn stubAcceptedTurn(ChatSession session, ChatRequest request) {
        AcceptedUserTurn acceptedTurn = new AcceptedUserTurn(
                session.getSessionId(),
                UUID.randomUUID(),
                request.message(),
                request.mode()
        );
        when(conversationSessionService.findOrCreateSession(session.getSessionId()))
                .thenReturn(Mono.just(session));
        when(turnAcceptanceService.accept(any(AcceptTurnCommand.class)))
                .thenAnswer(invocation -> {
                    AcceptTurnCommand command = invocation.getArgument(0);
                    assertThat(command.sessionId()).isEqualTo(session.getSessionId());
                    assertThat(command.clientTurnId()).isEqualTo(request.clientTurnId());
                    assertThat(command.parentMessageId()).isEqualTo(request.parentMessageId());
                    assertThat(command.userContent()).isEqualTo(request.message());
                    assertThat(command.fileIds()).isEmpty();
                    assertThat(command.knowledgePageIds()).isEmpty();
                    assertThat(command.promptUsages())
                            .isEqualTo(request.promptUsages() == null
                                    ? List.of()
                                    : request.promptUsages());
                    assertThat(command.interactionMode()).isEqualTo(request.mode());
                    return Mono.just(acceptedTurn);
                });
        return acceptedTurn;
    }

    private AtomicReference<SaveTurnCommand> stubWriter() {
        AtomicReference<SaveTurnCommand> savedCommand = new AtomicReference<>();
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            savedCommand.set(command);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
        });
        return savedCommand;
    }

    private void assertConversationSave(
            SaveTurnCommand command,
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            String expectedContent,
            String expectedModel
    ) {
        assertThat(command).isNotNull();
        assertThat(command.acceptedTurn()).isSameAs(acceptedTurn);
        assertThat(command.taskId()).isEqualTo(taskId);
        assertThat(command.assistant().content()).isEqualTo(expectedContent);
        assertThat(command.assistant().finalPrompt()).isNotBlank();
        assertThat(command.assistant().workflowTrace()).isEmpty();
        assertThat(command.assistant().modelUsage().modelName()).isEqualTo(expectedModel);
        assertThat(command.assistant().modelUsage().inputTokens()).isNull();
        assertThat(command.assistant().modelUsage().outputTokens()).isNull();
        assertThat(command.assistant().modelUsage().totalTokens()).isNotNegative();
        assertThat(command.assistant().modelUsage().durationMs()).isNotNegative();
        assertThat(command.commitMode()).isInstanceOf(TurnCommitMode.Conversation.class);
        TurnCommitMode.Conversation commitMode = (TurnCommitMode.Conversation) command.commitMode();
        assertThat(commitMode.sourceCitations()).isEmpty();
        assertThat(command.outcome()).isNotNull();
    }

    private static ChatResponse responseChunk(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
