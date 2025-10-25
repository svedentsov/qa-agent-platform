package com.example.ragollama.iac;

import com.example.ragollama.agent.ToolAgent;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Декоратор, который "оживляет" обычного ToolAgent, позволяя ему
 * участвовать в совместной работе на "Классной доске".
 */
@Slf4j
@RequiredArgsConstructor
public class AutonomousAgentWrapper {

    private final ToolAgent agent;
    private final BlackboardService blackboard;
    private final ActivationStrategy activationStrategy;

    /**
     * Сразу после создания, подписывается на события с "Классной доски"
     * и запускает свой цикл восприятия-действия.
     */
    @PostConstruct
    public void start() {
        log.info("Активация автономной обертки для агента: {}", agent.getName());
        blackboard.getEvents()
                .filter(activationStrategy::shouldActivate)
                .flatMap(event -> {
                    log.debug("Агент '{}' активирован событием {}.", agent.getName(), event.getClass().getSimpleName());
                    return activationStrategy.createContext(event)
                            .flatMap(agent::execute)
                            .map(activationStrategy::createResultEvent)
                            .doOnNext(blackboard::postEvent)
                            .onErrorResume(e -> {
                                log.error("Ошибка при выполнении автономного агента '{}'", agent.getName(), e);
                                return Mono.empty();
                            });
                })
                .subscribeOn(Schedulers.parallel())
                .subscribe();
    }
}
