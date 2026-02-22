package com.example.ragollama.agent.integrations.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Результат отправки сообщения в Slack.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SlackNotificationResult {
    
    /**
     * ID отправленного сообщения.
     */
    private String messageId;
    
    /**
     * Канал, в который отправлено сообщение.
     */
    private String channel;
    
    /**
     * Timestamp сообщения.
     */
    private String timestamp;
    
    /**
     * Текст сообщения.
     */
    private String text;
    
    /**
     * Статус отправки.
     */
    private boolean success;
    
    /**
     * Сообщение об ошибке (если есть).
     */
    private String errorMessage;
}