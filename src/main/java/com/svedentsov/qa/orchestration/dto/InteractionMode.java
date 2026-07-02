package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Режим обработки сообщения: обычный чат или агентский рабочий процесс")
public enum InteractionMode {
    CHAT,
    AGENT
}
