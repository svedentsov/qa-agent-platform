package com.example.ragollama.orchestration;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.agent.routing.RouterAgentService;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Сервис-маршрутизатор, отвечающий за определение намерения пользователя
 * и выбор соответствующего обработчика.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntentRouter {

    private final RouterAgentService routerAgentService;
    private final List<IntentHandler> handlers;
    private final Map<QueryIntent, IntentHandler> handlerMap = new EnumMap<>(QueryIntent.class);

    /**
     * Инициализирует сервис, создавая карту обработчиков для быстрого доступа.
     */
    @PostConstruct
    public void init() {
        handlers.forEach(handler -> {
            handlerMap.put(handler.canHandle(), handler);
            if (handler.fallbackIntent() != null) {
                handlerMap.put(handler.fallbackIntent(), handler);
            }
        });
        log.info("IntentRouter: {} обработчиков зарегистрировано для интентов: {}", handlerMap.size(), handlerMap.keySet());
    }

    /**
     * Определяет намерение и возвращает соответствующий обработчик.
     *
     * @param request Универсальный запрос.
     * @return Mono с найденным обработчиком.
     */
    public Mono<IntentHandler> route(UniversalRequest request) {
        return routerAgentService.route(request.query(), request.context())
                .map(this::findHandler);
    }

    private IntentHandler findHandler(QueryIntent intent) {
        IntentHandler handler = handlerMap.get(intent);
        if (handler == null) {
            log.error("Для намерения '{}' не найден обработчик.", intent);
            throw new IllegalStateException("Нет обработчика для: " + intent);
        }
        log.info("Маршрутизация запроса с намерением: {}. Выбран обработчик: {}", intent, handler.getClass().getSimpleName());
        return handler;
    }
}
