package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.SystemStateEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Slf4j
@Service
public class SystemStateBroadcaster {

    private final Sinks.Many<SystemStateEvent> eventBus = Sinks.many().multicast().onBackpressureBuffer();

    public void publish(SystemStateEvent event) {
        log.trace("Публикация события состояния: {}", event.getClass().getSimpleName());
        eventBus.tryEmitNext(event);
    }

    public Flux<SystemStateEvent> getEvents() {
        return eventBus.asFlux();
    }
}
