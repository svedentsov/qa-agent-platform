package com.example.ragollama.genesis.dto;

/**
 * DTO для ответа от сервиса анализа, отправляемого по WebSocket.
 *
 * @param type    Тип сообщения (e.g., "VIOLATION", "SUGGESTION").
 * @param message Описание нарушения или предложения.
 * @param context Зависимость или фрагмент кода, вызвавший срабатывание.
 */
public record AdherenceAnalysisResponse(
        String type,
        String message,
        String context
) {
}
