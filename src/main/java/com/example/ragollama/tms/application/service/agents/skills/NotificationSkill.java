package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Skill для отправки уведомлений через различные каналы.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки данных тест-кейсов для включения в уведомления
 * - Внешние сервисы для отправки (Email, Slack, Webhook)
 */
@Slf4j
@Component
public class NotificationSkill implements AgentSkill<NotificationSkill.Context, NotificationSkill.Result> {

    public static final String NAME = "notification";

    // Симулированные настройки интеграций (в реальном приложении - из БД или конфигурации)
    private static final Map<String, String> EMAIL_CONFIG = Map.of(
            "smtpHost", "smtp.example.com",
            "smtpPort", "587",
            "fromAddress", "noreply@example.com"
    );

    private static final Map<String, String> SLACK_CONFIG = Map.of(
            "webhookUrl", "https://hooks.slack.com/services/XXX",
            "defaultChannel", "#test-results"
    );

    private static final Map<String, String> WEBHOOK_CONFIG = Map.of(
            "timeout", "5000",
            "retryCount", "3"
    );

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Отправляет уведомления через Email, Slack или Webhook";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return switch (context.operation()) {
            case SEND_EMAIL -> sendEmail(context, loaderTool);
            case SEND_SLACK -> sendSlack(context, loaderTool);
            case SEND_WEBHOOK -> sendWebhook(context, loaderTool);
        };
    }

    private Mono<Result> sendEmail(Context context, TestCaseLoaderTool loaderTool) {
        // Загружаем данные о тест-кейсах если указаны
        return loadTestCaseData(context, loaderTool)
                .map(testCases -> {
                    // Формируем email
                    String subject = context.subject() != null ? context.subject() :
                            "Уведомление о тестировании";

                    String body = buildEmailBody(context, testCases);

                    // Симуляция отправки email
                    log.info("Sending email to: {}", context.recipients());
                    log.info("Email subject: {}", subject);

                    // В реальном приложении здесь был бы вызов SMTP сервера
                    String messageId = UUID.randomUUID().toString();
                    boolean success = simulateEmailSend(context.recipients(), subject, body);

                    return new Result(
                            success,
                            success ? null : "Failed to send email",
                            context.operation().name(),
                            context.channel(),
                            messageId,
                            OffsetDateTime.now(),
                            context.recipients(),
                            Map.of("subject", subject, "body", body),
                            testCases != null ? testCases.size() : 0
                    );
                });
    }

    private Mono<Result> sendSlack(Context context, TestCaseLoaderTool loaderTool) {
        return loadTestCaseData(context, loaderTool)
                .map(testCases -> {
                    // Формируем Slack сообщение
                    String message = buildSlackMessage(context, testCases);

                    // Симуляция отправки в Slack
                    log.info("Sending Slack message to channel: {}", context.channel());
                    log.info("Slack message: {}", message);

                    // В реальном приложении здесь был бы вызов Slack API
                    String messageId = "slack-" + UUID.randomUUID().toString();
                    boolean success = simulateSlackSend(context.channel(), message);

                    return new Result(
                            success,
                            success ? null : "Failed to send Slack message",
                            context.operation().name(),
                            context.channel(),
                            messageId,
                            OffsetDateTime.now(),
                            List.of(context.channel()),
                            Map.of("message", message, "attachments", buildSlackAttachments(context, testCases)),
                            testCases != null ? testCases.size() : 0
                    );
                });
    }

    private Mono<Result> sendWebhook(Context context, TestCaseLoaderTool loaderTool) {
        return loadTestCaseData(context, loaderTool)
                .map(testCases -> {
                    // Формируем payload для webhook
                    Map<String, Object> payload = buildWebhookPayload(context, testCases);

                    // Симуляция отправки webhook
                    log.info("Sending webhook to URL: {}", context.webhookUrl());
                    log.info("Webhook payload: {}", payload);

                    // В реальном приложении здесь был бы HTTP запрос
                    String requestId = "webhook-" + UUID.randomUUID().toString();
                    boolean success = simulateWebhookSend(context.webhookUrl(), payload);

                    return new Result(
                            success,
                            success ? null : "Failed to send webhook",
                            context.operation().name(),
                            context.webhookUrl(),
                            requestId,
                            OffsetDateTime.now(),
                            List.of(context.webhookUrl()),
                            payload,
                            testCases != null ? testCases.size() : 0
                    );
                });
    }

    private Mono<List<Map<String, Object>>> loadTestCaseData(Context context, TestCaseLoaderTool loaderTool) {
        if (context.projectId() == null) {
            return Mono.just(List.of());
        }

        return loaderTool.execute(TestCaseLoaderTool.Input.byProject(context.projectId()))
                .map(output -> {
                    if (!output.success() || output.testCases() == null) {
                        return List.of();
                    }

                    return output.testCases().stream()
                            .limit(10) // Ограничиваем для уведомления
                            .map(tc -> Map.<String, Object>of(
                                    "id", tc.getId().toString(),
                                    "name", tc.getTitle() != null ? tc.getTitle() : "Unnamed",
                                    "status", tc.getStatus() != null ? tc.getStatus().name() : "UNKNOWN"
                            ))
                            .toList();
                });
    }

    private String buildEmailBody(Context context, List<Map<String, Object>> testCases) {
        StringBuilder body = new StringBuilder();

        if (context.message() != null) {
            body.append(context.message()).append("\n\n");
        }

        body.append("---").append("\n");
        body.append("Уведомление отправлено: ").append(
                OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)).append("\n");

        if (context.projectId() != null) {
            body.append("Проект: ").append(context.projectId()).append("\n");
        }

        if (testCases != null && !testCases.isEmpty()) {
            body.append("\nСвязанные тест-кейсы:\n");
            testCases.forEach(tc ->
                    body.append("- ").append(tc.get("name")).append("\n")
            );
        }

        return body.toString();
    }

    private String buildSlackMessage(Context context, List<Map<String, Object>> testCases) {
        StringBuilder message = new StringBuilder();

        // Заголовок
        message.append("*").append(context.title() != null ? context.title() : "Уведомление").append("*\n");

        // Основное сообщение
        if (context.message() != null) {
            message.append(context.message()).append("\n");
        }

        // Дополнительная информация
        if (context.projectId() != null) {
            message.append("\n📁 Project: `").append(context.projectId()).append("`\n");
        }

        // Статистика тестов
        if (testCases != null && !testCases.isEmpty()) {
            message.append("\n📊 Связанные тест-кейсы (").append(testCases.size()).append("):\n");
            testCases.forEach(tc ->
                    message.append("• ").append(tc.get("name")).append("\n")
            );
        }

        // Кнопки действий (в реальном Slack это были бы actions)
        if (context.actionUrl() != null) {
            message.append("\n<").append(context.actionUrl()).append("|Открыть в TMS>");
        }

        return message.toString();
    }

    private List<Map<String, Object>> buildSlackAttachments(Context context, List<Map<String, Object>> testCases) {
        List<Map<String, Object>> attachments = new ArrayList<>();

        Map<String, Object> attachment = new HashMap<>();
        attachment.put("color", determineColor(context.severity()));
        attachment.put("title", context.title() != null ? context.title() : "Уведомление");

        if (context.message() != null) {
            attachment.put("text", context.message());
        }

        List<String> fields = new ArrayList<>();
        if (context.projectId() != null) {
            fields.add("Project: " + context.projectId());
        }
        if (testCases != null) {
            fields.add("Test Cases: " + testCases.size());
        }
        fields.add("Time: " + OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));

        attachment.put("fields", fields);
        attachments.add(attachment);

        return attachments;
    }

    private Map<String, Object> buildWebhookPayload(Context context, List<Map<String, Object>> testCases) {
        Map<String, Object> payload = new HashMap<>();

        payload.put("event", "test_notification");
        payload.put("timestamp", OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));

        if (context.title() != null) {
            payload.put("title", context.title());
        }
        if (context.message() != null) {
            payload.put("message", context.message());
        }
        if (context.projectId() != null) {
            payload.put("projectId", context.projectId().toString());
        }

        payload.put("severity", context.severity() != null ? context.severity() : "INFO");

        if (testCases != null && !testCases.isEmpty()) {
            payload.put("testCases", testCases);
            payload.put("testCaseCount", testCases.size());
        }

        // Дополнительные данные
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", "TMS-NotificationSkill");
        metadata.put("channel", context.operation().name());
        payload.put("metadata", metadata);

        return payload;
    }

    private String determineColor(String severity) {
        if (severity == null) {
            return "#36a64f"; // green
        }
        return switch (severity.toUpperCase()) {
            case "CRITICAL", "ERROR" -> "#ff0000"; // red
            case "WARNING", "WARN" -> "#ffcc00"; // yellow
            case "INFO" -> "#36a64f"; // green
            default -> "#36a64f";
        };
    }

    // Симуляторы отправки (в реальном приложении - интеграции)

    private boolean simulateEmailSend(List<String> recipients, String subject, String body) {
        // Симуляция успешной отправки
        log.debug("Simulating email send to {} with subject '{}'", recipients, subject);
        return true;
    }

    private boolean simulateSlackSend(String channel, String message) {
        log.debug("Simulating Slack send to channel {} with message", channel);
        return true;
    }

    private boolean simulateWebhookSend(String url, Map<String, Object> payload) {
        log.debug("Simulating webhook send to URL {}", url);
        return true;
    }

    // ==================== Context & Result ====================

    /**
     * Контекст отправки уведомления.
     */
    public record Context(
            Operation operation,
            String channel,
            String webhookUrl,
            List<String> recipients,
            String subject,
            String title,
            String message,
            String severity,
            String actionUrl,
            UUID projectId
    ) {
        /**
         * Создаёт контекст для отправки email.
         */
        public static Context email(List<String> recipients, String subject, String message) {
            return new Context(Operation.SEND_EMAIL, null, null, recipients, subject, null, message, "INFO", null, null);
        }

        /**
         * Создаёт контекст для отправки Slack сообщения.
         */
        public static Context slack(String channel, String title, String message) {
            return new Context(Operation.SEND_SLACK, channel, null, null, null, title, message, "INFO", null, null);
        }

        /**
         * Создаёт контекст для отправки webhook.
         */
        public static Context webhook(String url, String title, String message) {
            return new Context(Operation.SEND_WEBHOOK, null, url, null, null, title, message, "INFO", null, null);
        }

        /**
         * Создаёт контекст для отправки с проектом.
         */
        public Context withProject(UUID projectId) {
            return new Context(operation, channel, webhookUrl, recipients, subject, title, message, severity, actionUrl, projectId);
        }

        /**
         * Создаёт контекст с severity.
         */
        public Context withSeverity(String severity) {
            return new Context(operation, channel, webhookUrl, recipients, subject, title, message, severity, actionUrl, projectId);
        }

        /**
         * Создаёт контекст с action URL.
         */
        public Context withActionUrl(String actionUrl) {
            return new Context(operation, channel, webhookUrl, recipients, subject, title, message, severity, actionUrl, projectId);
        }
    }

    /**
     * Результат отправки уведомления.
     */
    public record Result(
            boolean success,
            String error,
            String operation,
            String channel,
            String messageId,
            OffsetDateTime sentAt,
            List<String> recipients,
            Map<String, Object> content,
            int testCaseCount
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, null, null, null, List.of(), Map.of(), 0);
        }

        /**
         * Проверяет, успешно ли отправлено.
         */
        public boolean isSent() {
            return success;
        }

        /**
         * Возвращает ID отправленного сообщения.
         */
        public String getMessageId() {
            return messageId;
        }
    }

    /**
     * Операции уведомлений.
     */
    public enum Operation {
        SEND_EMAIL,
        SEND_SLACK,
        SEND_WEBHOOK
    }
}
