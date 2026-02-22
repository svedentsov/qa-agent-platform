package com.example.ragollama.agent.integrations.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Модель сообщения для отправки в Slack.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SlackMessage {
    
    /**
     * ID пользователя-получателя.
     */
    private String userId;
    
    /**
     * Канал для отправки (опционально).
     */
    private String channel;
    
    /**
     * Текст сообщения.
     */
    private String text;
    
    /**
     * Block Kit блоки для форматированного сообщения (опционально).
     */
    private String blocks;
    
    /**
     * Вложения (опционально).
     */
    private String attachments;
    
    /**
     * Имя бота (опционально).
     */
    private String username;
    
    /**
     * URL иконки бота (опционально).
     */
    private String iconUrl;
    
    /**
     * Emoji иконка (опционально).
     */
    private String iconEmoji;
    
    /**
     * Флаг unfurl_links.
     */
    private Boolean unfurlLinks;
    
    /**
     * Флаг unfurl_media.
     */
    private Boolean unfurlMedia;
}