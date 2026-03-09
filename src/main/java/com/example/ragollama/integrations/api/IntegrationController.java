package com.example.ragollama.integrations.api;

import com.example.ragollama.integrations.api.dto.IntegrationDto;
import com.example.ragollama.integrations.service.IntegrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController("integrationConfigController")
@RequestMapping("/api/v1/integrations-config")
@RequiredArgsConstructor
@Tag(name = "Integrations Config API", description = "CRUD для настроек интеграций")
public class IntegrationController {

    private final IntegrationService integrationService;

    @GetMapping
    public Flux<IntegrationDto> getAll() {
        return integrationService.getAll();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить интеграцию по ID")
    public Mono<ResponseEntity<IntegrationDto>> getById(@PathVariable UUID id) {
        return integrationService.getById(id)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping
    public Mono<IntegrationDto> save(@RequestBody IntegrationDto dto) {
        return integrationService.createOrUpdate(dto);
    }

    @DeleteMapping("/{id}")
    public Mono<Void> delete(@PathVariable UUID id) {
        return integrationService.delete(id);
    }

    @PostMapping("/check")
    @Operation(summary = "Проверить соединение с параметрами")
    public Mono<ResponseEntity<Void>> checkConnection(@RequestBody IntegrationDto dto) {
        return integrationService.checkConnection(dto)
                .map(success -> success ? ResponseEntity.ok().build() : ResponseEntity.badRequest().build());
    }
}
