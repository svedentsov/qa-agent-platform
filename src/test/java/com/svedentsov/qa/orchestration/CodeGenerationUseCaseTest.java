package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.codegeneration.api.dto.CodeGenerationRequest;
import com.svedentsov.qa.agent.codegeneration.api.dto.CodeGenerationResponse;
import com.svedentsov.qa.agent.codegeneration.domain.CodeGenerationService;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CodeGenerationUseCaseTest {

    @Mock private CodeGenerationService codeGenerationService;
    @Mock private ConversationSessionService sessionService;
    @Mock private TurnAcceptanceService acceptanceService;
    @Mock private TurnWriter turnWriter;

    private CodeGenerationUseCase useCase;
    private UUID sessionId;
    private UUID taskId;
    private AcceptedUserTurn acceptedTurn;

    @BeforeEach
    void setUp() {
        useCase = new CodeGenerationUseCase(
            codeGenerationService, sessionService, acceptanceService, turnWriter);
        sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        taskId = UUID.randomUUID();
        acceptedTurn = new AcceptedUserTurn(
            sessionId, turnId, branchId, turnId, "generate a boundary test", InteractionMode.AGENT);
        when(sessionService.findOrCreateSession(sessionId))
            .thenReturn(Mono.just(ChatSession.builder().sessionId(sessionId).build()));
        when(acceptanceService.accept(any(AcceptTurnCommand.class)))
            .thenReturn(Mono.just(acceptedTurn));
    }

    @Test
    void executeAcceptsExactClientTurnBeforeCommittingCode() {
        UUID clientTurnId = UUID.randomUUID();
        AssistantTurnRequest request = request(clientTurnId);
        when(codeGenerationService.generateCode(codeRequest()))
            .thenReturn(Mono.just(new CodeGenerationResponse(
                "```java\nclass BoundaryTest {}\n```", "java", "rendered prompt")));
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
        });

        StepVerifier.create(useCase.execute(request, taskId)).verifyComplete();

        ArgumentCaptor<AcceptTurnCommand> accepted = ArgumentCaptor.forClass(AcceptTurnCommand.class);
        verify(acceptanceService).accept(accepted.capture());
        assertThat(accepted.getValue().clientTurnId()).isEqualTo(clientTurnId);
        assertThat(accepted.getValue().userContent()).isEqualTo(request.query());
        assertThat(accepted.getValue().interactionMode()).isEqualTo(AssistantInteractionMode.AGENT);

        ArgumentCaptor<SaveTurnCommand> saved = ArgumentCaptor.forClass(SaveTurnCommand.class);
        verify(turnWriter).save(saved.capture());
        assertThat(saved.getValue().acceptedTurn()).isEqualTo(acceptedTurn);
        assertThat(saved.getValue().assistant().content()).contains("BoundaryTest");
        assertThat(saved.getValue().assistant().finalPrompt()).isEqualTo("rendered prompt");
    }

    @Test
    void streamEmitsCompletedCodeOnlyAfterWriterCommit() {
        AssistantTurnRequest request = request(UUID.randomUUID());
        Prompt prompt = new Prompt("rendered prompt");
        when(codeGenerationService.createPrompt(codeRequest())).thenReturn(Mono.just(prompt));
        when(codeGenerationService.generateCodeStream(prompt))
            .thenReturn(Flux.just("```java\n", "class StreamTest {}\n```"));
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
        });

        StepVerifier.create(useCase.streamTurn(request, taskId))
            .expectNext(new AssistantStreamEvent.Content("```java\n"))
            .expectNext(new AssistantStreamEvent.Content("class StreamTest {}\n```"))
            .assertNext(event -> {
                assertThat(event).isInstanceOf(AssistantStreamEvent.Code.class);
                assertThat(((AssistantStreamEvent.Code) event).generatedCode()).contains("StreamTest");
            })
            .verifyComplete();

        verify(turnWriter).save(any(SaveTurnCommand.class));
    }

    @Test
    void emptyGeneratedStreamFailsClosedInsteadOfClaimingCompletion() {
        AssistantTurnRequest request = request(UUID.randomUUID());
        Prompt prompt = new Prompt("rendered prompt");
        when(codeGenerationService.createPrompt(codeRequest())).thenReturn(Mono.just(prompt));
        when(codeGenerationService.generateCodeStream(prompt)).thenReturn(Flux.empty());

        StepVerifier.create(useCase.streamTurn(request, taskId))
            .expectErrorMatches(error -> error instanceof IllegalArgumentException
                && error.getMessage().contains("assistant content must not be blank"))
            .verify();

        verify(turnWriter, never()).save(any());
    }

    private AssistantTurnRequest request(UUID clientTurnId) {
        return new AssistantTurnRequest(
            "generate a boundary test", sessionId, null, "JUnit 5", List.of(), null, null,
            List.of(), List.of(), List.of(), List.of(), null, AssistantInteractionMode.AGENT, clientTurnId);
    }

    private CodeGenerationRequest codeRequest() {
        return new CodeGenerationRequest("generate a boundary test", "JUnit 5");
    }
}
