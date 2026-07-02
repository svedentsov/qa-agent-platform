package com.svedentsov.qa.web.api.controller;

import com.svedentsov.qa.shared.config.SystemSettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
@Tag(name = "Системная конфигурация", description = "API для управления динамическими настройками приложения")
public class SystemSettingsController {

    private final SystemSettingsService settingsService;

    @GetMapping
    @Operation(summary = "Получить все системные настройки (YAML + DB)")
    public Mono<Map<String, String>> getSettings() {
        return settingsService.getAllSettings();
    }

    @PutMapping
    @Operation(summary = "Обновить значение настройки")
    public Mono<Void> updateSetting(@RequestBody @Valid UpdateSettingRequest request) {
        return settingsService.updateSetting(request.key(), request.value());
    }

    @PostMapping("/reset")
    @Operation(summary = "Сбросить все настройки к заводским")
    public Mono<Void> factoryReset() {
        return settingsService.factoryReset();
    }

    @PostMapping("/test-llm")
    @Operation(summary = "Проверить соединение с моделью Ollama")
    public Mono<ResponseEntity<Void>> testLlmConnection() {
        return settingsService.checkLlmConnectivity()
                .thenReturn(ResponseEntity.ok().build());
    }

    public record UpdateSettingRequest(@NotBlank String key, @NotBlank String value) {
    }
}
