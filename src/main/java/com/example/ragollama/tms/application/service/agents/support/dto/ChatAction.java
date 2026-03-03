package com.example.ragollama.tms.application.service.agents.support.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Действие в чат-ответе.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ChatAction {
    private String actionId;
    private String label;
    private String type;
}