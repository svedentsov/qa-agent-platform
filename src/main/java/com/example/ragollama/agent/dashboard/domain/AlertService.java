package com.example.ragollama.agent.dashboard.domain;

import com.example.ragollama.agent.dashboard.model.AlertDto;
import com.example.ragollama.agent.dashboard.model.AlertDto.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Сервис для управления алертами агентов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertService {

    // In-memory хранилище активных алертов
    private final Map<String, AlertDto> activeAlerts = new ConcurrentHashMap<>();
    
    // In-memory хранилище правил алертов
    private final Map<String, AlertRuleDto> alertRules = new ConcurrentHashMap<>();

    /**
     * Создание нового алерта
     */
    public Mono<AlertDto> createAlert(AlertRequest request) {
        return Mono.fromCallable(() -> {
            AlertDto alert = AlertDto.builder()
                    .id(UUID.randomUUID().toString())
                    .alertType(request.getAlertType())
                    .severity(request.getSeverity())
                    .agentId(request.getAgentId())
                    .agentName(request.getAgentName())
                    .title(request.getTitle())
                    .message(request.getMessage())
                    .details(request.getDetails())
                    .metricName(request.getMetricName())
                    .metricValue(request.getMetricValue())
                    .thresholdValue(request.getThresholdValue())
                    .status(AlertDto.AlertStatus.ACTIVE)
                    .triggeredAt(Instant.now())
                    .build();

            activeAlerts.put(alert.getId(), alert);
            
            // Проверка правил и отправка уведомлений
            checkAndNotify(alert);
            
            log.info("Alert created: {} - {}", alert.getId(), alert.getTitle());
            return alert;
        }).subscribeOn(Schedulers.boundedElastic());
    }

    /**
     * Получение списка алертов
     */
    public Mono<AlertListResponse> getAlerts(AlertStatus status, Severity severity, 
                                             String agentId, int limit) {
        return Mono.fromCallable(() -> {
            List<AlertDto> alerts = activeAlerts.values().stream()
                    .filter(a -> status == null || a.getStatus() == status)
                    .filter(a -> severity == null || a.getSeverity() == severity)
                    .filter(a -> agentId == null || agentId.equals(a.getAgentId()))
                    .sorted((a, b) -> b.getTriggeredAt().compareTo(a.getTriggeredAt()))
                    .limit(limit)
                    .collect(Collectors.toList());

            int activeCount = (int) activeAlerts.values().stream()
                    .filter(a -> a.getStatus() == AlertStatus.ACTIVE)
                    .count();
            int criticalCount = (int) activeAlerts.values().stream()
                    .filter(a -> a.getStatus() == AlertStatus.ACTIVE && a.getSeverity() == Severity.CRITICAL)
                    .count();
            int warningCount = (int) activeAlerts.values().stream()
                    .filter(a -> a.getStatus() == AlertStatus.ACTIVE && a.getSeverity() == Severity.WARNING)
                    .count();

            return AlertListResponse.builder()
                    .alerts(alerts)
                    .totalCount(activeAlerts.size())
                    .activeCount(activeCount)
                    .criticalCount(criticalCount)
                    .warningCount(warningCount)
                    .build();
        });
    }

    /**
     * Подтверждение алерта
     */
    public Mono<AlertDto> acknowledgeAlert(String alertId, String acknowledgedBy) {
        return Mono.fromCallable(() -> {
            AlertDto alert = activeAlerts.get(alertId);
            if (alert == null) {
                throw new IllegalArgumentException("Alert not found: " + alertId);
            }

            alert.setStatus(AlertDto.AlertStatus.ACKNOWLEDGED);
            alert.setAcknowledgedAt(Instant.now());
            alert.setAcknowledgedBy(acknowledgedBy);
            alert.setUpdatedAt(Instant.now());

            log.info("Alert acknowledged: {} by {}", alertId, acknowledgedBy);
            return alert;
        });
    }

    /**
     * Разрешение алерта
     */
    public Mono<AlertDto> resolveAlert(String alertId) {
        return Mono.fromCallable(() -> {
            AlertDto alert = activeAlerts.get(alertId);
            if (alert == null) {
                throw new IllegalArgumentException("Alert not found: " + alertId);
            }

            alert.setStatus(AlertDto.AlertStatus.RESOLVED);
            alert.setResolvedAt(Instant.now());
            alert.setUpdatedAt(Instant.now());

            log.info("Alert resolved: {}", alertId);
            return alert;
        });
    }

    /**
     * Создание правила алерта
     */
    public Mono<AlertRuleDto> createAlertRule(AlertRuleRequest request) {
        return Mono.fromCallable(() -> {
            AlertRuleDto rule = AlertRuleDto.builder()
                    .id(UUID.randomUUID().toString())
                    .name(request.getName())
                    .description(request.getDescription())
                    .agentId(request.getAgentId())
                    .metricName(request.getMetricName())
                    .operator(request.getOperator())
                    .thresholdValue(request.getThresholdValue())
                    .durationSeconds(request.getDurationSeconds())
                    .severity(request.getSeverity())
                    .titleTemplate(request.getTitleTemplate())
                    .messageTemplate(request.getMessageTemplate())
                    .notifyWebsocket(request.isNotifyWebsocket())
                    .notifyEmail(request.isNotifyEmail())
                    .emailRecipients(request.getEmailRecipients())
                    .isEnabled(true)
                    .createdAt(Instant.now())
                    .build();

            alertRules.put(rule.getId(), rule);
            
            log.info("Alert rule created: {} - {}", rule.getId(), rule.getName());
            return rule;
        });
    }

    /**
     * Получение списка правил
     */
    public Mono<List<AlertRuleDto>> getAlertRules(String agentId) {
        return Mono.fromCallable(() -> alertRules.values().stream()
                .filter(r -> agentId == null || agentId.equals(r.getAgentId()))
                .collect(Collectors.toList()));
    }

    /**
     * Обновление правила
     */
    public Mono<AlertRuleDto> updateAlertRule(String ruleId, AlertRuleRequest request) {
        return Mono.fromCallable(() -> {
            AlertRuleDto rule = alertRules.get(ruleId);
            if (rule == null) {
                throw new IllegalArgumentException("Alert rule not found: " + ruleId);
            }

            rule.setName(request.getName());
            rule.setDescription(request.getDescription());
            rule.setAgentId(request.getAgentId());
            rule.setMetricName(request.getMetricName());
            rule.setOperator(request.getOperator());
            rule.setThresholdValue(request.getThresholdValue());
            rule.setDurationSeconds(request.getDurationSeconds());
            rule.setSeverity(request.getSeverity());
            rule.setTitleTemplate(request.getTitleTemplate());
            rule.setMessageTemplate(request.getMessageTemplate());
            rule.setNotifyWebsocket(request.isNotifyWebsocket());
            rule.setNotifyEmail(request.isNotifyEmail());
            rule.setEmailRecipients(request.getEmailRecipients());
            rule.setUpdatedAt(Instant.now());

            return rule;
        });
    }

    /**
     * Удаление правила
     */
    public Mono<Void> deleteAlertRule(String ruleId) {
        return Mono.fromRunnable(() -> {
            alertRules.remove(ruleId);
            log.info("Alert rule deleted: {}", ruleId);
        });
    }


    /**
     * Проверка и отправка уведомлений
     */
    private void checkAndNotify(AlertDto alert) {
        // Фильтрация по включенным правилам
        alertRules.values().stream()
                .filter(AlertRuleDto::isEnabled)
                .filter(r -> r.getAgentId() == null || r.getAgentId().equals(alert.getAgentId()))
                .filter(r -> r.getMetricName() == null || r.getMetricName().equals(alert.getMetricName()))
                .forEach(rule -> {
                    if (shouldNotify(rule, alert)) {
                        sendNotification(rule, alert);
                    }
                });
    }

    /**
     * Определение необходимости отправки уведомления
     */
    private boolean shouldNotify(AlertRuleDto rule, AlertDto alert) {
        if (rule.getThresholdValue() == null || alert.getMetricValue() == null) {
            return true;
        }

        double threshold = rule.getThresholdValue();
        double value = alert.getMetricValue();

        return switch (rule.getOperator()) {
            case "GT" -> value > threshold;
            case "GTE" -> value >= threshold;
            case "LT" -> value < threshold;
            case "LTE" -> value <= threshold;
            case "EQ" -> value == threshold;
            case "NEQ" -> value != threshold;
            default -> false;
        };
    }

    /**
     * Отправка уведомления
     */
    private void sendNotification(AlertRuleDto rule, AlertDto alert) {
        if (rule.isNotifyWebsocket()) {
            log.info("Sending WebSocket notification for alert: {}", alert.getId());
            // WebSocket уведомление будет отправлено через отдельный сервис
        }

        if (rule.isNotifyEmail() && rule.getEmailRecipients() != null) {
            log.info("Sending email notification for alert: {} to {}", 
                    alert.getId(), rule.getEmailRecipients());
            // Email уведомление будет отправлено через отдельный сервис
        }
    }

    /**
     * Получение статистики алертов
     */
    public Mono<Map<String, Object>> getAlertStats() {
        return Mono.fromCallable(() -> {
            Map<String, Object> stats = new HashMap<>();
            
            stats.put("total", activeAlerts.size());
            stats.put("active", activeAlerts.values().stream()
                    .filter(a -> a.getStatus() == AlertStatus.ACTIVE)
                    .count());
            stats.put("acknowledged", activeAlerts.values().stream()
                    .filter(a -> a.getStatus() == AlertStatus.ACKNOWLEDGED)
                    .count());
            stats.put("resolved", activeAlerts.values().stream()
                    .filter(a -> a.getStatus() == AlertStatus.RESOLVED)
                    .count());
            stats.put("critical", activeAlerts.values().stream()
                    .filter(a -> a.getSeverity() == Severity.CRITICAL && a.getStatus() == AlertStatus.ACTIVE)
                    .count());
            stats.put("warning", activeAlerts.values().stream()
                    .filter(a -> a.getSeverity() == Severity.WARNING && a.getStatus() == AlertStatus.ACTIVE)
                    .count());
            
            return stats;
        });
    }
}
