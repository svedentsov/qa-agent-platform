package com.svedentsov.qa.web.api.controller;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.SystemMetricsService;
import com.svedentsov.qa.web.api.dto.SystemMetricsResponse;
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
    private final PermissionDecisionService permissionDecisionService;

    /**
     * Возвращает текущие метрики системы: CPU, Memory, GPU.
     */
    @GetMapping("/metrics")
    public Mono<SystemMetricsResponse> getMetrics() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_VIEW)
                .then(Mono.fromCallable(systemMetricsService::getMetrics)
                        .subscribeOn(Schedulers.boundedElastic()));
    }
}
