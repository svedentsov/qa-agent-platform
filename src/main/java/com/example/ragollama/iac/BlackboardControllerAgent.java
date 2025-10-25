package com.example.ragollama.iac;

import com.example.ragollama.agent.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * L4-агент-супервизор, который управляет процессом совместного решения задачи на "Классной доске".
 */
@Slf4j
@Component
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L4)
public class BlackboardControllerAgent implements QaAgent {

    private final BlackboardService blackboard;
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    @Override
    public String getName() {
        return "BlackboardControllerAgent";
    }

    @Override
    public String getDescription() {
        return "Инициирует и контролирует совместное решение задачи на 'Классной доске'.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("collaborative_goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("collaborative_goal");
        log.info("BlackboardController: получена новая цель '{}'. Инициализация процесса.", goal);

        // 1. Публикуем начальное событие
        BlackboardEvent.GoalPostedEvent initialEvent = new BlackboardEvent.GoalPostedEvent(
                UUID.randomUUID(), Instant.now(), getName(), goal, context.payload()
        );
        blackboard.postEvent(initialEvent);

        // 2. Подписываемся на финальный результат и устанавливаем таймаут
        return blackboard.getEvents()
                .ofType(BlackboardEvent.FinalAnswerReadyEvent.class)
                .next() // Ждем только первое событие с финальным ответом
                .map(BlackboardEvent.FinalAnswerReadyEvent::finalResult)
                .timeout(TIMEOUT)
                .doOnSuccess(result -> log.info("Процесс для цели '{}' успешно завершен.", goal))
                .onErrorResume(e -> {
                    log.error("Процесс для цели '{}' завершился по таймауту или с ошибкой.", goal, e);
                    return Mono.just(new AgentResult(getName(), AgentResult.Status.FAILURE,
                            "Не удалось достичь цели за установленное время.", Map.of()));
                });
    }
}
