package com.example.ragollama.iac;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Реализация "Классной доски" (Blackboard) на основе in-memory Sinks.Many.
 * Является центральной шиной для обмена событиями между всеми автономными агентами.
 */
@Slf4j
@Service
public class BlackboardService {

    /**
     * Потокобезопасный, многоадресный "горячий" источник, который ретранслирует
     * все опубликованные события всем активным подписчикам.
     */
    private final Sinks.Many<BlackboardEvent> eventBus = Sinks.many().multicast().onBackpressureBuffer();

    /**
     * Публикует новое событие на "Классную доску".
     *
     * @param event Событие для публикации.
     */
    public void postEvent(BlackboardEvent event) {
        log.debug("Публикация события на Blackboard: {} от {}", event.getClass().getSimpleName(), event.sourceAgent());
        eventBus.tryEmitNext(event);
    }

    /**
     * Предоставляет реактивный поток (Flux) всех событий на "Классной доске".
     * Агенты могут подписываться на этот поток и фильтровать его по интересующим их типам событий.
     *
     * @return "Горячий" Flux со всеми событиями.
     */
    public Flux<BlackboardEvent> getEvents() {
        return eventBus.asFlux();
    }
}
