package com.example.ragollama.consciousness;

import com.example.ragollama.agent.AgentContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Планировщик для периодического запуска агента саморефлексии.
 * <p>
 * Активируется свойством {@code app.consciousness.scheduler.enabled=true}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.consciousness.scheduler.enabled", havingValue = "true")
public class ReflectionScheduler {

    private final ReflectionAgent reflectionAgent;

    /**
     * Запускает цикл саморефлексии по расписанию.
     */
    @Scheduled(cron = "${app.consciousness.scheduler.cron}")
    public void runScheduledReflection() {
        reflectionAgent.execute(new AgentContext(Map.of()))
                .subscribe(
                        result -> log.debug("Плановый цикл рефлексии успешно завершен."),
                        error -> log.error("Ошибка во время планового цикла рефлексии.", error)
                );
    }
}
