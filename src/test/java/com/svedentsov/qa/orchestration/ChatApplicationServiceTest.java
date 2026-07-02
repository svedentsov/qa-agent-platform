package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.chat.domain.ChatHistoryFormatter;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.ChatService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.skills.application.SkillPromptRenderer;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.security.RequestIdentity;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatApplicationServiceTest {

    @Mock
    private ChatService chatService;

    @Mock
    private DialogManager dialogManager;

    @Mock
    private ChatHistoryService chatHistoryService;

    @Mock
    private LlmRouterService llmRouterService;

    @Mock
    private SkillRuntimeService skillRuntimeService;

    @Test
    void streamingChatSavesTurnBeforeCompletingWithRequestIdentityContext() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        ChatRequest request = new ChatRequest("question", sessionId, null, null, null, null, null);
        AtomicBoolean saveSubscribed = new AtomicBoolean(false);

        ChatApplicationService service = new ChatApplicationService(
                chatService,
                dialogManager,
                chatHistoryService,
                new ChatHistoryFormatter(),
                llmRouterService,
                skillRuntimeService,
                new SkillPromptRenderer()
        );

        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenReturn(Flux.just(
                        responseChunk("Hello"),
                        responseChunk("Hello world"),
                        responseChunk("Hello world!")
                ));
        when(dialogManager.saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Hello world!"),
                eq(taskId),
                anyString(),
                eq("test-model"),
                anyInt(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull(),
                isNull()
        )).thenReturn(Mono.deferContextual(context -> {
            saveSubscribed.set(true);
            return context.hasKey(RequestIdentity.CONTEXT_KEY)
                    ? Mono.empty()
                    : Mono.error(new IllegalStateException("missing request identity"));
        }));

        StepVerifier.create(service.processChatRequestStream(request, taskId)
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "igor", List.of(), List.of())
                        )))
                .expectNextMatches(event -> event instanceof UniversalResponse.StatusUpdate status
                        && status.text().equals("Получаю ответ от модели..."))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("Hello"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals(" world"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("!"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Statistics stats
                        && stats.model().equals("test-model"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources)
                .expectNextMatches(event -> event instanceof UniversalResponse.Done)
                .verifyComplete();

        assertTrue(saveSubscribed.get());
        verify(dialogManager).saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("Hello world!"),
                eq(taskId),
                anyString(),
                eq("test-model"),
                anyInt(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull(),
                isNull()
        );
    }

    @Test
    void streamingChatSavesPartialTurnWhenClientCancels() throws InterruptedException {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        ChatRequest request = new ChatRequest("question", sessionId, null, null, null, null, null);
        CountDownLatch saveLatch = new CountDownLatch(1);

        ChatApplicationService service = new ChatApplicationService(
                chatService,
                dialogManager,
                chatHistoryService,
                new ChatHistoryFormatter(),
                llmRouterService,
                skillRuntimeService,
                new SkillPromptRenderer()
        );

        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenReturn(Flux.concat(
                        Flux.just(responseChunk("partial answer")),
                        Flux.never()
                ));
        when(dialogManager.saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("partial answer"),
                eq(taskId),
                anyString(),
                eq("test-model"),
                anyInt(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull(),
                isNull()
        )).thenReturn(Mono.fromRunnable(saveLatch::countDown));

        StepVerifier.create(service.processChatRequestStream(request, taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.StatusUpdate)
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("partial answer"))
                .thenCancel()
                .verify();

        assertTrue(saveLatch.await(2, TimeUnit.SECONDS));
        verify(dialogManager).saveTurnWithMetrics(
                eq(session),
                eq("question"),
                eq("partial answer"),
                eq(taskId),
                anyString(),
                eq("test-model"),
                anyInt(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull(),
                isNull()
        );
    }

    @Test
    void streamingCustomAgentRequestIncludesEverySelectedCustomAgent() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<AgentInvocationDto> agentMentions = List.of(
                new AgentInvocationDto(
                        "alpha",
                        "E2EMultiAlpha",
                        "Alpha description",
                        "Answer from the alpha testing perspective.",
                        "alpha-model",
                        null,
                        true
                ),
                new AgentInvocationDto(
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
                null
        );

        ChatApplicationService service = new ChatApplicationService(
                chatService,
                dialogManager,
                chatHistoryService,
                new ChatHistoryFormatter(),
                llmRouterService,
                skillRuntimeService,
                new SkillPromptRenderer()
        );

        when(skillRuntimeService.hydrateAgents(eq(agentMentions), eq(taskId))).thenReturn(Mono.just(agentMentions));
        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), eq("alpha-model")))
                .thenReturn(Mono.just("alpha-model"));
        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("alpha-model")))
                .thenAnswer(invocation -> {
                    Prompt prompt = invocation.getArgument(0);
                    String finalPrompt = prompt.getContents();

                    assertTrue(finalPrompt.contains("### 1. E2EMultiAlpha"));
                    assertTrue(finalPrompt.contains("Alpha description"));
                    assertTrue(finalPrompt.contains("Answer from the alpha testing perspective."));
                    assertTrue(finalPrompt.contains("### 2. E2EMultiBeta"));
                    assertTrue(finalPrompt.contains("Beta description"));
                    assertTrue(finalPrompt.contains("Answer from the beta risk perspective."));
                    assertTrue(finalPrompt.contains("Run combined review"));
                    assertFalse(finalPrompt.contains("/E2EMultiAlpha"));
                    assertFalse(finalPrompt.contains("/E2EMultiBeta"));

                    return Flux.just(responseChunk("combined"), responseChunk("combined answer"));
                });
        when(dialogManager.saveTurnWithMetrics(
                eq(session),
                eq("/E2EMultiAlpha\u00A0/E2EMultiBeta Run combined review"),
                eq("combined answer"),
                eq(taskId),
                anyString(),
                eq("alpha-model"),
                anyInt(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull(),
                isNull()
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.processChatRequestStream(request, taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.StatusUpdate status
                        && status.text().equals("Запускаю выбранных агентов..."))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("combined"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals(" answer"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Statistics stats
                        && stats.model().equals("alpha-model"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources sources
                        && sources.finalPrompt().contains("### 1. E2EMultiAlpha")
                        && sources.finalPrompt().contains("### 2. E2EMultiBeta"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done)
                .verifyComplete();
    }

    @Test
    void streamingCustomAgentRequestIncludesAttachedSkillsInPrompt() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<SkillInvocationDto> skills = List.of(new SkillInvocationDto(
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
        List<AgentInvocationDto> agentMentions = List.of(new AgentInvocationDto(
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
                null
        );

        ChatApplicationService service = new ChatApplicationService(
                chatService,
                dialogManager,
                chatHistoryService,
                new ChatHistoryFormatter(),
                llmRouterService,
                skillRuntimeService,
                new SkillPromptRenderer()
        );

        when(skillRuntimeService.hydrateAgents(eq(agentMentions), eq(taskId))).thenReturn(Mono.just(agentMentions));
        when(llmRouterService.getModelFor(eq(ModelCapability.BALANCED), isNull()))
                .thenReturn(Mono.just("test-model"));
        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(chatHistoryService.getFullLastNMessages(sessionId, 20)).thenReturn(Mono.just(List.of()));
        when(chatService.processChatRequestStreamFullResponse(any(Prompt.class), eq("test-model")))
                .thenAnswer(invocation -> {
                    Prompt prompt = invocation.getArgument(0);
                    String finalPrompt = prompt.getContents();

                    assertTrue(finalPrompt.contains("### 1. SkillfulAgent"));
                    assertTrue(finalPrompt.contains("Ты выполняешь пользовательских AI-агентов"));
                    assertFalse(finalPrompt.contains("You are executing user-created AI agents"));
                    assertTrue(finalPrompt.contains("Прикрепленные навыки:"));
                    assertTrue(finalPrompt.contains("#### Review Skill"));
                    assertTrue(finalPrompt.contains("Use when reviewing generated test cases."));
                    assertTrue(finalPrompt.contains("Always mention the acceptance-risk matrix."));
                    assertTrue(finalPrompt.contains("Review this test"));
                    assertFalse(finalPrompt.contains("/SkillfulAgent"));

                    return Flux.just(responseChunk("skill-aware"), responseChunk("skill-aware answer"));
                });
        when(dialogManager.saveTurnWithMetrics(
                eq(session),
                eq("/SkillfulAgent Review this test"),
                eq("skill-aware answer"),
                eq(taskId),
                anyString(),
                eq("test-model"),
                anyInt(),
                anyLong(),
                isNull(),
                eq(List.<UUID>of()),
                eq(List.<UUID>of()),
                isNull(),
                isNull()
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.processChatRequestStream(request, taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.StatusUpdate)
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("skill-aware"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals(" answer"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Statistics)
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources sources
                        && sources.finalPrompt().contains("#### Review Skill")
                        && sources.finalPrompt().contains("acceptance-risk matrix"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Done)
                .verifyComplete();
    }

    private static ChatResponse responseChunk(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
