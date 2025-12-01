package com.example.ragollama.shared.resilience;

import com.example.ragollama.shared.exception.ProcessingException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;

/**
 * Сервис для защиты приложения от перегрузки по памяти.
 * Работает как программный Circuit Breaker для тяжелых задач.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceGuardService {

    private final MeterRegistry meterRegistry;
    private final MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();

    // Порог свободной памяти в процентах, ниже которого задачи отклоняются
    private static final double CRITICAL_HEAP_FREE_PERCENTAGE = 0.15;

    /**
     * Проверяет доступность ресурсов перед запуском задачи.
     *
     * @param taskName Имя задачи для логирования.
     * @throws ProcessingException если ресурсов недостаточно.
     */
    public void checkResources(String taskName) {
        MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
        long max = heapUsage.getMax();
        long used = heapUsage.getUsed();
        long free = max - used;
        double freePercentage = (double) free / max;

        meterRegistry.gauge("jvm.memory.heap.free_percent", Tags.of("task", taskName), freePercentage);

        if (freePercentage < CRITICAL_HEAP_FREE_PERCENTAGE) {
            String message = String.format(
                    "Отказ в запуске задачи '%s': критически мало памяти (свободно %.2f%%, требуется > %.2f%%).",
                    taskName, freePercentage * 100, CRITICAL_HEAP_FREE_PERCENTAGE * 100
            );
            log.error(message);
            // Опционально: System.gc();
            throw new ProcessingException(message);
        }
    }
}
