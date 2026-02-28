package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.orchestration.model.Notification;
import com.example.ragollama.testcases.application.service.TestCaseNotificationService;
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
 * REST контроллер для управления уведомлениями.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/notifications")
@RequiredArgsConstructor
@Tag(name = "Notification Management", description = "API для управления уведомлениями")
public class NotificationController {

    private final TestCaseNotificationService notificationService;

    @GetMapping
    @Operation(summary = "Получить уведомления пользователя")
    public Flux<Notification> getNotifications(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.getUserNotifications(userName);
    }

    @GetMapping("/unread")
    @Operation(summary = "Получить непрочитанные уведомления")
    public Flux<Notification> getUnreadNotifications(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.getUnreadNotifications(userName);
    }

    @GetMapping("/unread/count")
    @Operation(summary = "Подсчитать непрочитанные уведомления")
    public Mono<ResponseEntity<Long>> countUnreadNotifications(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.countUnreadNotifications(userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{notificationId}/read")
    @Operation(summary = "Пометить уведомление как прочитанное")
    public Mono<ResponseEntity<Notification>> markNotificationAsRead(
            @PathVariable UUID notificationId) {
        return notificationService.markAsRead(notificationId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/read-all")
    @Operation(summary = "Пометить все уведомления как прочитанные")
    public Mono<ResponseEntity<Long>> markAllNotificationsAsRead(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.markAllAsRead(userName)
                .map(ResponseEntity::ok);
    }
}