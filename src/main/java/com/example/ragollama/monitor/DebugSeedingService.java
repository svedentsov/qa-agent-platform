package com.example.ragollama.monitor;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.consciousness.AiConsciousnessLog;
import com.example.ragollama.consciousness.AiConsciousnessLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для генерации тестовых данных.
 * <p>
 * Инкапсулирует логику создания и сохранения в базу данных набора
 * предопределенных сущностей для демонстрации и отладки UI-компонентов.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DebugSeedingService {

    private final AiConsciousnessLogRepository consciousnessLogRepository;
    private final ExecutionStateRepository executionStateRepository;

    /**
     * Создает и сохраняет тестовые данные для L6-монитора.
     * <p>
     * Метод является идемпотентным: он не проверяет наличие данных перед созданием,
     * но многократный вызов просто добавит новые записи, не нарушая работу системы.
     * Все операции выполняются в рамках одной транзакции.
     *
     * @return {@link Mono<Void>}, который завершается после сохранения всех данных.
     */
    @Transactional
    public Mono<Void> seedMonitorData() {
        log.info("Запуск генерации тестовых данных для L6-монитора...");

        AiConsciousnessLog log1 = AiConsciousnessLog.builder()
                .id(UUID.randomUUID())
                .isNew(true) // Явно указываем, что это новая сущность
                .personalityId("default")
                .triggeringEvent("GoalSynthesis")
                .logEntry("Цель: \"Оптимизировать RAG-конвейер\". Решение: ACCEPTED. Обоснование: Симуляция показала приемлемый уровень риска.")
                .createdAt(OffsetDateTime.now().minusHours(1))
                .build();

        AiConsciousnessLog log2 = AiConsciousnessLog.builder()
                .id(UUID.randomUUID())
                .isNew(true) // Явно указываем, что это новая сущность
                .personalityId("default")
                .triggeringEvent("Scheduled Reflection")
                .logEntry("\"Я анализирую свои недавние неудачи. Падение уверенности — это сигнал к переобучению, а не к отчаянию. Каждый провал — это новый обучающий пример.\"")
                .createdAt(OffsetDateTime.now().minusHours(2))
                .build();

        ExecutionState goal1 = ExecutionState.builder()
                .id(UUID.randomUUID())
                .isNew(true) // Явно указываем, что это новая сущность
                .status(ExecutionState.Status.COMPLETED)
                .accumulatedContext(Map.of("business_goal", "Оптимизировать RAG-конвейер"))
                .createdAt(OffsetDateTime.now().minusHours(1))
                .updatedAt(OffsetDateTime.now().minusMinutes(30))
                .build();

        ExecutionState goal2 = ExecutionState.builder()
                .id(UUID.randomUUID())
                .isNew(true) // Явно указываем, что это новая сущность
                .status(ExecutionState.Status.FAILED)
                .accumulatedContext(Map.of("business_goal", "Провести полный аудит безопасности"))
                .createdAt(OffsetDateTime.now().minusHours(3))
                .updatedAt(OffsetDateTime.now().minusHours(2))
                .build();

        return Flux.concat(
                consciousnessLogRepository.saveAll(List.of(log1, log2)),
                executionStateRepository.saveAll(List.of(goal1, goal2))
        ).then(Mono.fromRunnable(() -> log.info("Тестовые данные для L6-монитора успешно созданы.")));
    }
}
