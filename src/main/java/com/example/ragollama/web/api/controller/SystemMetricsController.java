package com.example.ragollama.web.api.controller;

import com.example.ragollama.shared.SystemMetricsService;
import com.example.ragollama.web.api.dto.SystemMetricsResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * REST-контроллер для получения метрик системы.
 */
@RestController
@RequestMapping("/api/v1/system")
@RequiredArgsConstructor
public class SystemMetricsController {

    private final SystemMetricsService systemMetricsService;

    /**
     * Возвращает текущие метрики системы: CPU, Memory, GPU.
     */
    @GetMapping("/metrics")
    public Mono<SystemMetricsResponse> getMetrics() {
        return Mono.fromCallable(systemMetricsService::getMetrics).subscribeOn(Schedulers.boundedElastic());
    }
}
