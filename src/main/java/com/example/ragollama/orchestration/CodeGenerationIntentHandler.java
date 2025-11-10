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

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Обработчик для намерения "Генерация кода", полностью адаптированный
 * для асинхронной и потоковой работы в реактивном стеке.
 * <p>
 * Отвечает за оркестрацию полного цикла генерации кода:
 * 1. Управление состоянием диалога через {@link DialogManager}.
 * 2. Вызов специализированного сервиса {@link CodeGenerationService}.
 * 3. Сохранение результата в историю чата.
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
     * Реализует настоящую потоковую передачу сгенерированного кода, корректно
     * обрабатывая типы в реактивном потоке.
     */
    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return dialogManager.startTurn(request.sessionId(), request.query(), MessageRole.USER)
                .flatMapMany(turnContext -> {
                    final StringBuilder fullResponseBuilder = new StringBuilder();

                    // 1. Получаем "горячий" поток сгенерированного кода
                    Flux<UniversalResponse> sharedStream = codeGenerationService.generateCodeStream(request.toCodeGenerationRequest())
                            .doOnNext(fullResponseBuilder::append)
                            // Явно приводим тип к родительскому интерфейсу, чтобы исправить ошибку компиляции
                            .map(text -> (UniversalResponse) new UniversalResponse.Content(text))
                            .share();

                    // 2. В фоне подписываемся на завершение потока для сохранения результата
                    sharedStream
                            .doFinally(signalType -> {
                                String fullResponse = fullResponseBuilder.toString();
                                if (!fullResponse.isBlank()) {
                                    // В этой реализации мы не знаем finalPrompt до завершения,
                                    // поэтому для простоты передаем null. Он будет записан в аудит лог.
                                    dialogManager.endTurn(turnContext.sessionId(), turnContext.userMessageId(), fullResponse, MessageRole.ASSISTANT, taskId, null)
                                            .subscribe(null, error -> log.error("Ошибка при сохранении сгенерированного кода", error));
                                }
                            })
                            .subscribe();

                    // 3. Возвращаем "горячий" поток клиенту, добавив в конец событие 'Done'
                    return Flux.concat(
                            sharedStream,
                            Flux.just(new UniversalResponse.Done("Генерация кода завершена."))
                    );
                });
    }
}
