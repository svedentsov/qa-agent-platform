package com.svedentsov.qa.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.datageneration.model.ConversationalAgentResponse;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnCommitMode;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.tms.agent.skills.AgentSkillResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DirectInvocationUseCaseTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    @Mock
    private ConversationSessionService conversationSessionService;

    @Mock
    private TurnAcceptanceService turnAcceptanceService;

    @Mock
    private TurnWriter turnWriter;

    @Test
    void directExplainerInvocationAddsRequiredContextKeys() {
        DirectInvocationUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AssistantTurnRequest request = request(
                "/explainer Explain HTTP 500 for QA triage",
                sessionId
        );
        AcceptedUserTurn acceptedTurn = stubAcceptedTurn(request);
        AtomicReference<SaveTurnCommand> savedCommand = stubWriter();
        when(orchestratorService.runSingleAgent(eq("explainer"), any(AgentContext.class)))
                .thenReturn(Mono.just(AgentResult.success("explainer", Map.of("explanation", "ok"))));

        StepVerifier.create(handler.streamTurn(request, taskId))
                .expectNextCount(4)
                .verifyComplete();

        ArgumentCaptor<AgentContext> captor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("explainer"), captor.capture());
        Map<String, Object> payload = captor.getValue().payload();
        assertThat(payload)
                .containsEntry("question", "Explain HTTP 500 for QA triage")
                .containsEntry("message", "Explain HTTP 500 for QA triage")
                .containsEntry("userMessage", "Explain HTTP 500 for QA triage");
        assertThat(payload.get("context")).isInstanceOf(Map.class);
        assertConversationSave(savedCommand.get(), acceptedTurn, taskId);
        assertThat(savedCommand.get().assistant().content())
                .contains("explanation")
                .contains("ok");
    }

    @Test
    void directAccessibilityInvocationExtractsHtmlContent() {
        DirectInvocationUseCase handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AssistantTurnRequest request = request(
                "/accessibility-auditor analyze html: <button></button><input id=\"email\">. Return issues.",
                sessionId
        );
        AcceptedUserTurn acceptedTurn = stubAcceptedTurn(request);
        AtomicReference<SaveTurnCommand> savedCommand = stubWriter();
        when(orchestratorService.runSingleAgent(eq("accessibility-auditor"), any(AgentContext.class)))
                .thenReturn(Mono.just(AgentResult.success("accessibility-auditor", Map.of("summary", "ok"))));

        StepVerifier.create(handler.streamTurn(request, taskId))
                .expectNextCount(3)
                .verifyComplete();

        ArgumentCaptor<AgentContext> captor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("accessibility-auditor"), captor.capture());
        assertThat(captor.getValue().payload().get("htmlContent"))
                .isEqualTo("<button></button><input id=\"email\">");
        assertConversationSave(savedCommand.get(), acceptedTurn, taskId);
        assertThat(savedCommand.get().assistant().content()).isEqualTo("ok");
    }

    @Test
    void commandAndSeparatorHelpersCoverBoundaryForms() {
        DirectInvocationUseCase handler = handler();

        assertThat(handler.intent()).isEqualTo(com.svedentsov.qa.agent.routing.QueryIntent.DIRECT_INVOCATION);
        assertThat((String) invoke(handler, "trimSeparators", new Class<?>[]{String.class}, (Object) null))
                .isEqualTo("");
        assertThat((String) invoke(handler, "trimSeparators", new Class<?>[]{String.class}, ""))
                .isEqualTo("");
        assertThat((String) invoke(handler, "trimSeparators", new Class<?>[]{String.class}, "plain"))
                .isEqualTo("plain");
        assertThat((String) invoke(handler, "trimSeparators", new Class<?>[]{String.class}, " \t\u00a0plain\u2003 "))
                .isEqualTo("plain");
        assertThat((Integer) invoke(handler, "findFirstSeparator", new Class<?>[]{String.class}, "agent"))
                .isEqualTo(-1);
        assertThat((Integer) invoke(handler, "findFirstSeparator", new Class<?>[]{String.class}, "agent\u00a0goal"))
                .isEqualTo(5);

        Object commandOnly = invoke(handler, "parseDirectCommand", new Class<?>[]{String.class}, "/agent");
        assertThat(recordValue(commandOnly, "agentName")).isEqualTo("agent");
        assertThat(recordValue(commandOnly, "userGoal")).isEqualTo("");

        Object commandWithGoal = invoke(
                handler,
                "parseDirectCommand",
                new Class<?>[]{String.class},
                "/\u00a0agent\t goal text \u2003"
        );
        assertThat(recordValue(commandWithGoal, "agentName")).isEqualTo("agent");
        assertThat(recordValue(commandWithGoal, "userGoal")).isEqualTo("goal text");
    }

    @Test
    void directContextAndHtmlExtractionCoverOptionalInputs() {
        DirectInvocationUseCase handler = handler();

        assertThat((String) invoke(handler, "extractHtmlContent", new Class<?>[]{String.class}, (Object) null))
                .isEqualTo("");
        assertThat((String) invoke(handler, "extractHtmlContent", new Class<?>[]{String.class}, "   "))
                .isEqualTo("");
        assertThat((String) invoke(handler, "extractHtmlContent", new Class<?>[]{String.class}, "prefix <p>x</p> suffix"))
                .isEqualTo("<p>x</p>");
        assertThat((String) invoke(handler, "extractHtmlContent", new Class<?>[]{String.class}, "prefix <p"))
                .isEqualTo("prefix <p");
        assertThat((String) invoke(handler, "extractHtmlContent", new Class<?>[]{String.class}, "no html"))
                .isEqualTo("no html");

        AssistantTurnRequest emptyContextRequest = request("/agent", UUID.randomUUID(), "  ", null);
        Map<String, Object> emptyContext = invoke(
                handler,
                "directRequestContext",
                new Class<?>[]{AssistantTurnRequest.class, String.class, String.class, String.class},
                emptyContextRequest,
                "/agent",
                "agent",
                ""
        );
        assertThat(emptyContext)
                .containsEntry("mode", null)
                .doesNotContainKey("context");

        AssistantTurnRequest populatedRequest = request(
                "/agent goal", UUID.randomUUID(), "workspace", AssistantInteractionMode.AGENT);
        Map<String, Object> populatedContext = invoke(
                handler,
                "directRequestContext",
                new Class<?>[]{AssistantTurnRequest.class, String.class, String.class, String.class},
                populatedRequest,
                "/agent goal",
                "agent",
                "goal"
        );
        assertThat(populatedContext)
                .containsEntry("mode", "AGENT")
                .containsEntry("context", "workspace");

        AgentContext accessibilityContext = invoke(
                handler,
                "buildDirectContext",
                new Class<?>[]{AssistantTurnRequest.class, String.class, String.class, String.class},
                populatedRequest,
                "/accessibility-auditor",
                "accessibility-auditor",
                ""
        );
        assertThat(accessibilityContext.payload())
                .containsEntry("htmlContent", "")
                .containsEntry("context", "workspace");
    }

    @Test
    void jsonPayloadMergingCoversArgumentsRootAndMalformedPayloads() {
        DirectInvocationUseCase handler = handler();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("existing", "before");

        invoke(handler, "mergeJsonPayload", new Class<?>[]{String.class, Map.class}, null, payload);
        invoke(handler, "mergeJsonPayload", new Class<?>[]{String.class, Map.class}, "plain text", payload);
        invoke(handler, "mergeJsonPayload", new Class<?>[]{String.class, Map.class}, "{broken}", payload);
        assertThat(payload).containsOnly(Map.entry("existing", "before"));

        invoke(
                handler,
                "mergeJsonPayload",
                new Class<?>[]{String.class, Map.class},
                " {\"arguments\":{\"alpha\":1,\"existing\":\"after\"}} ",
                payload
        );
        assertThat(payload)
                .containsEntry("alpha", 1)
                .containsEntry("existing", "after");

        invoke(
                handler,
                "mergeJsonPayload",
                new Class<?>[]{String.class, Map.class},
                "{\"arguments\":42,\"root\":true}",
                payload
        );
        assertThat(payload)
                .containsEntry("arguments", 42)
                .containsEntry("root", true);

        invoke(handler, "mergeJsonPayload", new Class<?>[]{String.class, Map.class}, "{}", payload);
    }

    @Test
    void primaryTextCoversTypedMappedAndNestedSkillResults() {
        DirectInvocationUseCase handler = handler();

        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", AgentSkillResult.success("skill", Map.of("response", "typed response"))
        )), "typed response");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", AgentSkillResult.success("skill", Map.of("summary", "typed summary"))
        )), "typed summary");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", AgentSkillResult.success("skill", Map.of("message", "typed message"))
        )), "typed message");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", AgentSkillResult.failure("typed failure")
        )), "typed failure");

        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", Map.of("data", Map.of("response", "mapped response"))
        )), "mapped response");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", Map.of("data", Map.of("summary", "mapped summary"))
        )), "mapped summary");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", Map.of("data", Map.of("message", "mapped message"))
        )), "mapped message");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", Map.of("errorMessage", "mapped failure")
        )), "mapped failure");

        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("response", "direct response")
        )), "direct response");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("summary", "direct summary")
        )), "direct summary");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("message", "direct message")
        )), "direct message");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("results", Map.of(
                        "ignored", "not a map",
                        "skill", Map.of("skillResult", Map.of("errorMessage", "nested failure"))
                ))
        )), "nested failure");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("results", Map.of(
                        "nested", Map.of("data", Map.of("results", Map.of(
                                "deep", Map.of("data", Map.of("message", "recursive message"))
                        )))
                ))
        )), "recursive message");

        assertPrimaryText(handler, AgentResult.success("agent", Map.of("response", "response text")), "response text");
        assertPrimaryText(handler, AgentResult.success("agent", Map.of("summary", "summary text")), "summary text");
        assertPrimaryText(handler, new AgentResult("agent", AgentResult.Status.PENDING, "status text", null), "status text");
        assertPrimaryText(handler, new AgentResult("agent", AgentResult.Status.SUCCESS, "fallback", Map.of(
                "skillResult", AgentSkillResult.success("skill", null),
                "data", List.of("not a map"),
                "response", " ",
                "summary", 42
        )), "fallback");
    }

    @Test
    void formattedContentRendersSpecialPreviewCodeAndRemainingDetails() {
        DirectInvocationUseCase handler = handler();
        ConversationalAgentResponse conversationalResponse = ConversationalAgentResponse.builder()
                .dataPreview(List.of(Map.of("id", 1)))
                .build();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("summary", "primary");
        details.put("bugReportSummary", Map.of("title", "bug"));
        details.put("testData", List.of(Map.of("value", 1)));
        details.put("response", conversationalResponse);
        details.put("generatedTestCode", "class Generated {}");
        details.put("language", "kotlin");
        details.put("structured", Map.of("nested", true));
        details.put("textDetail", "visible");
        details.put("blankDetail", " ");
        details.put("numberDetail", 7);
        details.put("booleanDetail", true);
        details.put("characterDetail", 'x');
        details.put("enumDetail", InteractionMode.AGENT);
        details.put("nullDetail", null);

        String content = invoke(
                handler,
                "formatAssistantContent",
                new Class<?>[]{AgentResult.class},
                new AgentResult("agent", AgentResult.Status.SUCCESS, "fallback", details)
        );

        assertThat(content)
                .startsWith("primary")
                .contains("\"title\" : \"bug\"")
                .contains("\"id\" : 1")
                .contains("\"structured\"")
                .contains("\"textDetail\" : \"visible\"")
                .doesNotContain("blankDetail", "numberDetail", "booleanDetail", "characterDetail", "enumDetail", "nullDetail")
                .contains("```kotlin\nclass Generated {}\n```");

        String blankCode = invoke(
                handler,
                "formatAssistantContent",
                new Class<?>[]{AgentResult.class},
                AgentResult.success("agent", Map.of("code", " "))
        );
        assertThat(blankCode).doesNotContain("```");
    }

    @Test
    void streamMappingCoversCodeReportsStructuredDetailsAndBothPreviewTypes() {
        DirectInvocationUseCase handler = handler();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("response", Map.of("dataPreview", List.of(Map.of("row", 1))));
        details.put("generatedTestCode", "code");
        details.put("bugReportSummary", Map.of("bug", true));
        details.put("testData", List.of("data"));
        details.put("extra", List.of("structured"));

        Flux<AssistantStreamEvent> stream = invoke(
                handler,
                "mapResultToStream",
                new Class<?>[]{AgentResult.class},
                AgentResult.success("agent", details)
        );
        List<AssistantStreamEvent> events = stream.collectList().block();

        assertThat(events).isNotNull().hasSize(7);
        assertThat(events.get(0)).isInstanceOf(AssistantStreamEvent.Content.class);
        assertThat(events.get(1)).isEqualTo(new AssistantStreamEvent.Code("code", "java", null));
        assertThat(events.get(events.size() - 1)).isInstanceOf(AssistantStreamEvent.Done.class);

        ConversationalAgentResponse objectResponse = ConversationalAgentResponse.builder()
                .dataPreview(List.of())
                .build();
        Flux<AssistantStreamEvent> noPreview = invoke(
                handler,
                "mapResultToStream",
                new Class<?>[]{AgentResult.class},
                AgentResult.success("agent", Map.of("response", objectResponse, "code", "fallback-code", "language", "groovy"))
        );
        List<AssistantStreamEvent> noPreviewEvents = noPreview.collectList().block();
        assertThat(noPreviewEvents).isNotNull().hasSize(3);
        assertThat(noPreviewEvents.get(0)).isEqualTo(new AssistantStreamEvent.Content(
                AgentResult.success("agent", Map.of()).summary()
        ));
        assertThat(noPreviewEvents.get(1)).isEqualTo(new AssistantStreamEvent.Code("fallback-code", "groovy", null));
        assertThat(noPreviewEvents.get(2)).isInstanceOf(AssistantStreamEvent.Done.class);
        assertThat(((AssistantStreamEvent.Done) noPreviewEvents.get(2)).message()).contains("agent");

        Flux<AssistantStreamEvent> nullDetails = invoke(
                handler,
                "mapResultToStream",
                new Class<?>[]{AgentResult.class},
                new AgentResult("agent", AgentResult.Status.SUCCESS, "empty", null)
        );
        assertThat(nullDetails.collectList().block()).hasSize(2);
    }

    @Test
    void residualHelperBranchesFallBackWithoutProducingExtraContent() {
        DirectInvocationUseCase handler = handler();

        assertThat((String) invoke(handler, "trimSeparators", new Class<?>[]{String.class}, " \t\u00a0"))
                .isEmpty();

        Map<String, Object> payload = new LinkedHashMap<>();
        invoke(handler, "mergeJsonPayload", new Class<?>[]{String.class, Map.class}, "{", payload);
        assertThat(payload).isEmpty();

        String nullDetails = invoke(
                handler,
                "formatAssistantContent",
                new Class<?>[]{AgentResult.class},
                new AgentResult("agent", AgentResult.Status.SUCCESS, "fallback", null)
        );
        assertThat(nullDetails).isEqualTo("fallback");
        String nonStringCode = invoke(
                handler,
                "formatAssistantContent",
                new Class<?>[]{AgentResult.class},
                AgentResult.success("agent", Map.of("code", 42))
        );
        assertThat(nonStringCode).doesNotContain("```");

        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("results", List.of("not a map"))
        )), AgentResult.success("agent", Map.of()).summary());
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("results", Map.of("ignored", "not a map"))
        )), AgentResult.success("agent", Map.of()).summary());
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "data", Map.of("results", Map.of(
                        "empty", Map.of("skillResult", Map.of(), "data", Map.of())
                ))
        )), AgentResult.success("agent", Map.of()).summary());
        assertPrimaryText(handler, AgentResult.success("agent", Map.of(
                "skillResult", AgentSkillResult.builder().success(true).data(null).build()
        )), AgentResult.success("agent", Map.of()).summary());

        StringBuilder content = new StringBuilder("base");
        invoke(
                handler,
                "appendConversationalPreview",
                new Class<?>[]{StringBuilder.class, Object.class},
                content,
                Map.of("dataPreview", List.of())
        );
        invoke(
                handler,
                "appendConversationalPreview",
                new Class<?>[]{StringBuilder.class, Object.class},
                content,
                "not a response"
        );
        assertThat(content).hasToString("base");
    }

    private DirectInvocationUseCase handler() {
        return new DirectInvocationUseCase(
                orchestratorService,
                new ObjectMapper(),
                conversationSessionService,
                turnAcceptanceService,
                turnWriter
        );
    }

    private void assertPrimaryText(DirectInvocationUseCase handler, AgentResult result, String expected) {
        assertThat((String) invoke(handler, "primaryText", new Class<?>[]{AgentResult.class}, result)).isEqualTo(expected);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(Object target, String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = DirectInvocationUseCase.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(target, arguments);
        } catch (InvocationTargetException exception) {
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private Object recordValue(Object record, String accessorName) {
        try {
            Method accessor = record.getClass().getDeclaredMethod(accessorName);
            accessor.setAccessible(true);
            return accessor.invoke(record);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private AcceptedUserTurn stubAcceptedTurn(AssistantTurnRequest request) {
        ChatSession session = ChatSession.builder().sessionId(request.sessionId()).build();
        UUID userMessageId = UUID.randomUUID();
        AcceptedUserTurn acceptedTurn = new AcceptedUserTurn(
                request.sessionId(),
                userMessageId,
                request.query(),
                request.mode()
        );
        when(conversationSessionService.findOrCreateSession(request.sessionId()))
                .thenReturn(Mono.just(session));
        when(turnAcceptanceService.accept(any(AcceptTurnCommand.class)))
                .thenReturn(Mono.just(acceptedTurn));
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
            UUID taskId
    ) {
        assertThat(command).isNotNull();
        assertThat(command.acceptedTurn()).isSameAs(acceptedTurn);
        assertThat(command.taskId()).isEqualTo(taskId);
        assertThat(command.assistant().modelUsage().modelName()).isNull();
        assertThat(command.assistant().workflowTrace()).isEmpty();
        assertThat(command.commitMode()).isInstanceOf(TurnCommitMode.Conversation.class);
        TurnCommitMode.Conversation commitMode = (TurnCommitMode.Conversation) command.commitMode();
        assertThat(commitMode.sourceCitations()).isEmpty();
    }

    private AssistantTurnRequest request(String query, UUID sessionId) {
        return request(query, sessionId, null, AssistantInteractionMode.AGENT);
    }

    private AssistantTurnRequest request(
            String query,
            UUID sessionId,
            String context,
            AssistantInteractionMode mode
    ) {
        UUID clientTurnId = UUID.randomUUID();
        return new AssistantTurnRequest(
                query,
                sessionId,
                null,
                context,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                mode,
                clientTurnId
        );
    }
}
