package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.SystemStateEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * L7 Сервис-транслятор ("Шина Состояний").
 * <p>
 * Является центральной точкой для публикации событий об изменении внутреннего
 * состояния системы. UI и другие подписчики могут слушать этот поток для
 * получения обновлений в реальном времени.
 */
@Slf4j
@Service
public class SystemStateBroadcaster {

    private final Sinks.Many<SystemStateEvent> eventBus = Sinks.many().multicast().onBackpressureBuffer();

    /**
     * Публикует новое событие состояния.
     *
     * @param event Событие для трансляции.
     */
    public void publish(SystemStateEvent event) {
        log.trace("Публикация события состояния: {}", event.getClass().getSimpleName());
        eventBus.tryEmitNext(event);
    }

    /**
     * Предоставляет поток всех событий состояния.
     *
     * @return "Горячий" Flux со всеми событиями.
     */
    public Flux<SystemStateEvent> getEvents() {
        return eventBus.asFlux();
    }
}
