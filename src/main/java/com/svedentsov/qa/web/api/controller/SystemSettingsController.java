package com.svedentsov.qa.web.api.controller;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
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
import java.util.Locale;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
@Tag(name = "Системная конфигурация", description = "API для управления динамическими настройками приложения")
public class SystemSettingsController {

    private final SystemSettingsService settingsService;
    private final PermissionDecisionService permissionDecisionService;

    @GetMapping
    @Operation(summary = "Получить все системные настройки (YAML + DB)")
    public Mono<Map<String, String>> getSettings() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_VIEW)
                .then(settingsService.getAllSettings())
                .map(this::maskSensitiveValues);
    }

    @PutMapping
    @Operation(summary = "Обновить значение настройки")
    public Mono<Void> updateSetting(@RequestBody @Valid UpdateSettingRequest request) {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
                .then(settingsService.updateSetting(request.key(), request.value()));
    }

    @PostMapping("/reset")
    @Operation(summary = "Сбросить все настройки к заводским")
    public Mono<Void> factoryReset() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
                .then(settingsService.factoryReset());
    }

    @PostMapping("/test-llm")
    @Operation(summary = "Проверить соединение с моделью Ollama")
    public Mono<ResponseEntity<Void>> testLlmConnection() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_VIEW)
                .then(settingsService.checkLlmConnectivity())
                .thenReturn(ResponseEntity.ok().build());
    }

    private Map<String, String> maskSensitiveValues(Map<String, String> settings) {
        return settings.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey,
                entry -> isSensitive(entry.getKey()) ? "********" : entry.getValue()
        ));
    }

    private boolean isSensitive(String key) {
        String normalized = key.toLowerCase(Locale.ROOT);
        return normalized.contains("password")
                || normalized.contains("secret")
                || normalized.contains("token")
                || normalized.contains("credential")
                || normalized.endsWith(".key")
                || normalized.contains("encryption-key");
    }

    public record UpdateSettingRequest(@NotBlank String key, @NotBlank String value) {
    }
}
