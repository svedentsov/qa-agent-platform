package com.example.ragollama.prometheus;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Планировщик для периодического запуска "Цикла Открытий".
 * <p>
 * Этот компонент отвечает за инициацию проактивного цикла "Интеллектуального Хаоса",
 * запуская конвейер `delphi-provocation-pipeline` по расписанию.
 * Активируется свойством {@code app.prometheus.delphi.enabled=true}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.prometheus.delphi.enabled", havingValue = "true")
public class DiscoveryCycleScheduler {

    private final AgentOrchestratorService orchestratorService;

    /**
     * Запускает цикл генерации провокационного вопроса по расписанию.
     * Расписание настраивается в `application.yml` через свойство
     * `app.prometheus.delphi.cron`.
     */
    @Scheduled(cron = "${app.prometheus.delphi.cron}")
    public void runProvocationCycle() {
        log.info("DiscoveryCycleScheduler: Запуск цикла генерации провокационного вопроса...");
        orchestratorService.invoke("delphi-provocation-pipeline", new AgentContext(Map.of()))
                .subscribe(
                        results -> {
                            if (!results.isEmpty()) {
                                log.warn("ЦИКЛ ОТКРЫТИЙ СГЕНЕРИРОВАЛ НОВЫЙ ВОПРОС. Результат последнего шага: {}", results.getLast().summary());
                            } else {
                                log.info("Цикл 'Открытий' завершен. Новых вопросов не сгенерировано.");
                            }
                        },
                        error -> log.error("Ошибка во время выполнения 'Цикла Открытий'.", error)
                );
    }
}
