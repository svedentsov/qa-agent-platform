package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.codegeneration.domain.CodeGenerationService;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Описывает вложенный компонент Code Generation Intent Handler, используемый в контуре универсального агентского workflow.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class CodeGenerationIntentHandler implements IntentHandler {

    private final CodeGenerationService codeGenerationService;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;

    private static final Pattern CODE_BLOCK_PATTERN = Pattern.compile("^\\s*```(\\w+)");

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.CODE_GENERATION;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                        .flatMap(history -> codeGenerationService.generateCode(request.toCodeGenerationRequest())
                                .flatMap(response -> {
                                    String lang = detectLanguage(response.generatedCode());
                                    return dialogManager.saveTurn(session, request.query(), response.generatedCode(), taskId, response.finalPrompt(), null, List.of(), List.of(), request.promptUsages(), request.mode())
                                            .thenReturn(new UniversalSyncResponse(null, response.generatedCode(), lang, null, null, response.finalPrompt(), session.getSessionId(), canHandle(), null, null, null, null));
                                })));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                        .flatMapMany(history -> codeGenerationService.createPrompt(request.toCodeGenerationRequest())
                                .flatMapMany(prompt -> {
                                    final StringBuilder fullRes = new StringBuilder();
                                    String promptContent = prompt.getContents();
                                    return codeGenerationService.generateCodeStream(prompt)
                                            .doOnNext(fullRes::append)
                                            .map(text -> (UniversalResponse) new UniversalResponse.Content(text))
                                            .concatWith(Mono.defer(() -> Mono.just(new UniversalResponse.Code(fullRes.toString(), detectLanguage(fullRes.toString()), promptContent))))
                                            .doFinally(signal -> {
                                                if (!fullRes.toString().isBlank()) {
                                                    dialogManager.saveTurn(session, request.query(), fullRes.toString(), taskId, promptContent, null, List.of(), List.of(), request.promptUsages(), request.mode()).subscribe();
                                                }
                                            });
                                })));
    }

    private String detectLanguage(String code) {
        if (code == null || code.isBlank()) return "java";
        Matcher m = CODE_BLOCK_PATTERN.matcher(code);
        return m.find() ? m.group(1).toLowerCase() : "java";
    }
}
