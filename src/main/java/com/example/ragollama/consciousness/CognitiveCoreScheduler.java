package com.example.ragollama.consciousness;

import com.example.ragollama.agent.AgentContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Планировщик для периодического запуска L6 Когнитивного Ядра.
 * <p>
 * Активируется свойством {@code app.consciousness.scheduler.enabled=true}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.consciousness.scheduler.enabled", havingValue = "true")
public class CognitiveCoreScheduler {

    private final CognitiveCoreAgent cognitiveCoreAgent;

    /**
     * Запускает полный когнитивный цикл по расписанию.
     */
    @Scheduled(cron = "${app.consciousness.scheduler.cron}")
    public void runCognitiveCycle() {
        cognitiveCoreAgent.execute(new AgentContext(Map.of()))
                .subscribe(
                        result -> log.debug("Плановый когнитивный цикл успешно завершен."),
                        error -> log.error("Ошибка во время выполнения когнитивного цикла.", error)
                );
    }
}
