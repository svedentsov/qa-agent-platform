package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlResponse;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * HTTP-интерфейс диагностики и управления агентским режимом.
 *
 * <p>Контроллер оставляет только общую поверхность диагностики и управляющих команд.
 * Фоновые делегации, подтверждения, предложения, контрольные точки и траектории
 * вынесены в узкие контроллеры с тем же базовым адресом.</p>
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Агентский режим", description = "Диагностика агентского режима и управляющие команды")
public class AgentRuntimeController {

    private final AgentRuntimeDiagnosticsService diagnosticsService;
    private final AgentRuntimeControlService controlService;

    @GetMapping("/diagnostics")
    @Operation(summary = "Получить флаги, лимиты, изоляцию и каталог возможностей агентского режима")
    public Mono<AgentRuntimeDiagnosticsResponse> diagnostics(
            @RequestParam(defaultValue = "AGENT") CapabilityProfile profile,
            @RequestParam(required = false) UUID sessionId,
            @RequestParam(required = false) String runtimeModeId
    ) {
        return diagnosticsService.diagnostics(profile, sessionId, runtimeModeId);
    }

    @PostMapping("/catalog/invalidate")
    @Operation(summary = "Сбросить поколение каталога возможностей агентского режима")
    public AgentRuntimeCatalogInvalidationResponse invalidateCatalog() {
        return new AgentRuntimeCatalogInvalidationResponse(diagnosticsService.invalidateCatalog());
    }

    @PostMapping("/control")
    @Operation(summary = "Отправить управляющую команду агентского режима")
    public Mono<AgentRuntimeControlResponse> control(@RequestBody AgentRuntimeControlCommand command) {
        return controlService.handle(command);
    }

    /**
     * Хранит компактный набор данных Agent Runtime Catalog Invalidation Response, передаваемый внутри контура HTTP API agent runtime.
     */
    public record AgentRuntimeCatalogInvalidationResponse(long generation) {
    }
}
