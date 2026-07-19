package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.codegeneration.api.dto.CodeGenerationRequest;
import com.svedentsov.qa.agent.codegeneration.domain.CodeGenerationService;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Typed code-generation use case with durable conversation writes. */
@Service
@Slf4j
@RequiredArgsConstructor
public class CodeGenerationUseCase implements AssistantIntentHandler {

    private static final Pattern CODE_BLOCK_PATTERN = Pattern.compile("^\\s*```(\\w+)");

    private final CodeGenerationService codeGenerationService;
    private final ConversationSessionService conversationSessionService;
    private final TurnAcceptanceService turnAcceptanceService;
    private final TurnWriter turnWriter;

    @Override
    public QueryIntent intent() {
        return QueryIntent.CODE_GENERATION;
    }

    @Override
    public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
        return conversationSessionService.findOrCreateSession(request.sessionId())
            .flatMap(session -> turnAcceptanceService.accept(acceptCommand(session.getSessionId(), request))
                .flatMap(acceptedTurn -> codeGenerationService.generateCode(codeRequest(request))
                    .flatMap(response -> turnWriter.save(SaveTurnCommand.conversation(
                        acceptedTurn,
                        taskId,
                        new AssistantPayload(
                            response.generatedCode(),
                            response.finalPrompt(),
                            ModelUsage.empty(),
                            List.of()
                        ),
                        List.of()
                    )))))
            .then();
    }

    @Override
    public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
        return conversationSessionService.findOrCreateSession(request.sessionId())
            .flatMapMany(session -> turnAcceptanceService.accept(acceptCommand(session.getSessionId(), request))
                .flatMapMany(acceptedTurn -> codeGenerationService.createPrompt(codeRequest(request))
                    .flatMapMany(prompt -> {
                        StringBuilder fullResult = new StringBuilder();
                        String promptContent = prompt.getContents();
                        return codeGenerationService.generateCodeStream(prompt)
                            .doOnNext(fullResult::append)
                            .map(text -> (AssistantStreamEvent) new AssistantStreamEvent.Content(text))
                            .concatWith(Mono.defer(() -> {
                                String code = fullResult.toString();
                                AssistantStreamEvent.Code completed = new AssistantStreamEvent.Code(
                                    code, detectLanguage(code), promptContent);
                                return turnWriter.save(SaveTurnCommand.conversation(
                                    acceptedTurn,
                                    taskId,
                                    new AssistantPayload(
                                        code,
                                        promptContent,
                                        ModelUsage.empty(),
                                        List.of()
                                    ),
                                    List.of()
                                )).thenReturn(completed);
                            }));
                    })));
    }

    private CodeGenerationRequest codeRequest(AssistantTurnRequest request) {
        return new CodeGenerationRequest(request.query(), request.context() == null ? "" : request.context());
    }

    private AcceptTurnCommand acceptCommand(UUID sessionId, AssistantTurnRequest request) {
        return new AcceptTurnCommand(
            sessionId,
            request.clientTurnId(),
            request.parentMessageId(),
            request.query(),
            request.fileIds(),
            request.knowledgePageIds(),
            request.promptUsages(),
            request.mode()
        );
    }

    private String detectLanguage(String code) {
        if (code == null || code.isBlank()) {
            return "java";
        }
        Matcher matcher = CODE_BLOCK_PATTERN.matcher(code);
        return matcher.find() ? matcher.group(1).toLowerCase() : "java";
    }
}
