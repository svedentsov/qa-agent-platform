package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileComparisonResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationProfileComparisonService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/evaluation-profiles")
@RequiredArgsConstructor
@Tag(name = "Профили оценки AgentOps", description = "Сравнение профилей политик оценки AgentOps")
public class EvaluationProfileComparisonController {

    private final EvaluationProfileComparisonService comparisonService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/compare")
    @Operation(summary = "Сравнить 2-3 профиля оценки и при необходимости пересчитать один запуск")
    public Mono<ResponseEntity<EvaluationProfileComparisonResponse>> compareProfiles(
            @Parameter(description = "Необязательный идентификатор проекта для поиска запусков и проектных моделей.")
            @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Идентификаторы выбранных версий модели оценки. Передайте параметр 2-3 раза.")
            @RequestParam List<UUID> modelVersionIds,
            @Parameter(description = "Идентификатор эталонной версии. По умолчанию используется первая выбранная версия.")
            @RequestParam(required = false) UUID baselineModelVersionId,
            @Parameter(description = "Необязательный идентификатор запуска для пересчета оценки профиля.")
            @RequestParam(required = false) UUID runId,
            @Parameter(description = "Необязательный код переопределения окружения.")
            @RequestParam(required = false) String environment,
            @Parameter(description = "Показывать только строки с отличающимися значениями.")
            @RequestParam(defaultValue = "false") boolean differencesOnly,
            @Parameter(description = "Разрешить архивные профили в сравнении.")
            @RequestParam(defaultValue = "false") boolean includeInactive
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(comparisonService.compare(
                        projectId,
                        modelVersionIds,
                        baselineModelVersionId,
                        runId,
                        environment,
                        differencesOnly,
                        includeInactive
                ))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
