package com.example.ragollama.orchestration;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.handlers.ConversationContinuityHandler;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Высокоуровневый фасад, являющийся единой точкой входа для всех универсальных запросов.
 * Теперь он также отвечает за выбор правильного обработчика и обогащение запроса историей.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UniversalFacade {

    private final IntentRouter intentRouter;
    private final TaskOrchestrator taskOrchestrator;
    private final List<IntentHandler> handlers;
    private final ConversationContinuityHandler continuityHandler;
    private final DialogManager dialogManager; // Добавлена зависимость
    private final Map<QueryIntent, IntentHandler> handlerMap = new EnumMap<>(QueryIntent.class);

    /**
     * Инициализирует сервис, создавая карту обработчиков для быстрого доступа.
     */
    @PostConstruct
    public void init() {
        handlers.forEach(handler -> {
            if (handler.canHandle() != null) {
                handlerMap.put(handler.canHandle(), handler);
            }
            if (handler.fallbackIntent() != null) {
                handlerMap.put(handler.fallbackIntent(), handler);
            }
        });
        log.info("UniversalFacade: {} обработчиков намерений зарегистрировано.", handlerMap.size());
    }


    /**
     * Обрабатывает запрос в асинхронном режиме "запрос-ответ", возвращая Mono.
     *
     * @param request Универсальный запрос от пользователя.
     * @return {@link Mono} с ответом, содержащим ID созданной задачи для отслеживания.
     */
    public Mono<TaskSubmissionResponse> processAsync(UniversalRequest request) {
        log.info("UniversalFacade: получен асинхронный запрос.");
        return findHandler(request)
                .flatMap(handler -> taskOrchestrator.executeAsync(request, handler));
    }

    /**
     * Обрабатывает запрос в потоковом режиме (SSE).
     *
     * @param request Универсальный запрос от пользователя.
     * @return Поток событий с ответом.
     */
    public Flux<UniversalResponse> processStream(UniversalRequest request) {
        log.info("UniversalFacade: получен потоковый запрос.");
        return findHandler(request)
                .flatMapMany(handler -> taskOrchestrator.executeStream(request, handler));
    }

    private Mono<IntentHandler> findHandler(UniversalRequest request) {
        // Шаг 1: Обогащаем запрос историей сообщений
        return dialogManager.getHistoryForRequest(request)
                .flatMap(history -> {
                    // Создаем новый, обогащенный запрос с историей
                    UniversalRequest enrichedRequest = new UniversalRequest(
                            request.query(), request.sessionId(), request.context(), history,
                            request.ragOptions(), request.openApiSource(), request.fileIds()
                    );

                    // Шаг 2: Приоритетная проверка на продолжение диалога с использованием AI-классификатора
                    return continuityHandler.isConversational(enrichedRequest)
                            .flatMap(isConversational -> {
                                if (isConversational) {
                                    return Mono.just(continuityHandler);
                                }
                                // Шаг 3: Если не продолжение, запускаем стандартную маршрутизацию
                                return intentRouter.determineIntent(enrichedRequest)
                                        .map(this::getHandlerForIntent);
                            });
                });
    }

    private IntentHandler getHandlerForIntent(QueryIntent intent) {
        IntentHandler handler = handlerMap.get(intent);
        if (handler == null) {
            log.error("Для намерения '{}' не найден обработчик.", intent);
            throw new IllegalStateException("Нет обработчика для: " + intent);
        }
        log.info("Маршрутизация запроса с намерением: {}. Выбран обработчик: {}", intent, handler.getClass().getSimpleName());
        return handler;
    }
}
