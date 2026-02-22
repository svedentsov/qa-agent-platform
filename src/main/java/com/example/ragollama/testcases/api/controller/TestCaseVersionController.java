package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseVersion;
import com.example.ragollama.testcases.application.service.TestCaseVersionService;
import com.example.ragollama.testcases.application.service.TestCaseVersionService.VersionDiff;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для управления версиями тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/test-cases/{testCaseId}/versions")
@RequiredArgsConstructor
@Tag(name = "Test Case Versions", description = "API для управления версиями тест-кейсов")
public class TestCaseVersionController {

    private final TestCaseVersionService versionService;

    @GetMapping
    @Operation(summary = "Получить историю версий тест-кейса")
    public Flux<TestCaseVersion> getVersionHistory(@PathVariable UUID testCaseId) {
        return versionService.getVersionHistory(testCaseId);
    }

    @GetMapping("/{versionNumber}")
    @Operation(summary = "Получить конкретную версию тест-кейса")
    public Mono<ResponseEntity<TestCaseVersion>> getVersion(
            @PathVariable UUID testCaseId,
            @PathVariable Integer versionNumber) {
        return versionService.getVersion(testCaseId, versionNumber)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/latest")
    @Operation(summary = "Получить последнюю версию тест-кейса")
    public Mono<ResponseEntity<TestCaseVersion>> getLatestVersion(@PathVariable UUID testCaseId) {
        return versionService.getLatestVersion(testCaseId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/first")
    @Operation(summary = "Получить первую версию тест-кейса")
    public Mono<ResponseEntity<TestCaseVersion>> getFirstVersion(@PathVariable UUID testCaseId) {
        return versionService.getFirstVersion(testCaseId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/count")
    @Operation(summary = "Получить количество версий тест-кейса")
    public Mono<ResponseEntity<Long>> getVersionCount(@PathVariable UUID testCaseId) {
        return versionService.getVersionCount(testCaseId)
                .map(ResponseEntity::ok);
    }

    // ==================== Version Comparison ====================

    @GetMapping("/compare")
    @Operation(summary = "Сравнить две версии тест-кейса")
    public Mono<ResponseEntity<VersionDiff>> compareVersions(
            @PathVariable UUID testCaseId,
            @RequestParam Integer version1,
            @RequestParam Integer version2) {
        return versionService.compareVersions(testCaseId, version1, version2)
                .map(ResponseEntity::ok);
    }

    // ==================== Restore ====================

    @PostMapping("/{versionNumber}/restore")
    @Operation(summary = "Восстановить версию тест-кейса")
    public Mono<ResponseEntity<TestCase>> restoreVersion(
            @PathVariable UUID testCaseId,
            @PathVariable Integer versionNumber,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return versionService.restoreVersion(testCaseId, versionNumber, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Navigation ====================

    @GetMapping("/{versionNumber}/previous")
    @Operation(summary = "Получить предыдущую версию")
    public Mono<ResponseEntity<TestCaseVersion>> getPreviousVersion(
            @PathVariable UUID testCaseId,
            @PathVariable Integer versionNumber) {
        return versionService.getPreviousVersion(testCaseId, versionNumber)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/{versionNumber}/next")
    @Operation(summary = "Получить следующую версию")
    public Mono<ResponseEntity<TestCaseVersion>> getNextVersion(
            @PathVariable UUID testCaseId,
            @PathVariable Integer versionNumber) {
        return versionService.getNextVersion(testCaseId, versionNumber)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }
}