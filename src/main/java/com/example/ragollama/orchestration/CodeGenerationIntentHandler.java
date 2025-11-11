package com.example.ragollama.orchestration;

import com.example.ragollama.agent.codegeneration.domain.CodeGenerationService;
import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Обработчик для намерения "Генерация кода", полностью адаптированный
 * для асинхронной и потоковой работы в реактивном стеке.
 * <p>
 * Отвечает за оркестрацию полного цикла генерации кода:
 * 1. Управление состоянием диалога через {@link DialogManager}.
 * 2. Вызов специализированного сервиса {@link CodeGenerationService}.
 * 3. Гарантированное сохранение результата в историю чата при любом исходе.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class CodeGenerationIntentHandler implements IntentHandler {

    private final CodeGenerationService codeGenerationService;
    private final DialogManager dialogManager;

    /**
     * {@inheritDoc}
     */
    @Override
    public QueryIntent canHandle() {
        return QueryIntent.CODE_GENERATION;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return dialogManager.startTurn(request.sessionId(), request.query(), MessageRole.USER)
                .flatMap(turnContext ->
                        codeGenerationService.generateCode(request.toCodeGenerationRequest())
                                .flatMap(response ->
                                        dialogManager.endTurn(
                                                turnContext.sessionId(),
                                                turnContext.userMessageId(),
                                                response.generatedCode(),
                                                MessageRole.ASSISTANT,
                                                taskId,
                                                response.finalPrompt()
                                        ).thenReturn(UniversalSyncResponse.from(response, canHandle()))
                                )
                ).toFuture();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Реализует настоящую потоковую передачу сгенерированного кода с корректной
     * обработкой отмены и персистентностью частичных результатов.
     */
    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return dialogManager.startTurn(request.sessionId(), request.query(), MessageRole.USER)
                .flatMapMany(turnContext -> {
                    final StringBuilder fullResponseBuilder = new StringBuilder();

                    return codeGenerationService.generateCodeStream(request.toCodeGenerationRequest())
                            .doOnNext(fullResponseBuilder::append)
                            .map(text -> (UniversalResponse) new UniversalResponse.Content(text))
                            // Этот блок гарантированно выполнится при любом завершении потока (complete, error, cancel)
                            .doFinally(signalType -> {
                                if (signalType == SignalType.CANCEL) {
                                    log.warn("Поток генерации кода для задачи {} был отменен клиентом. Сохраняется частичный результат.", taskId);
                                }
                                String fullResponse = fullResponseBuilder.toString();
                                if (!fullResponse.isBlank()) {
                                    // finalPrompt здесь неизвестен, он будет записан в аудит лог на более низком уровне
                                    dialogManager.endTurn(turnContext.sessionId(), turnContext.userMessageId(), fullResponse, MessageRole.ASSISTANT, taskId, null)
                                            .subscribe(null, error -> log.error("Ошибка при сохранении (doFinally) сгенерированного кода", error));
                                }
                            });
                });
    }
}
