package com.svedentsov.rag.shared.exception;

/**
 * Исключение, выбрасываемое когда Ollama сервис недоступен.
 * Используется для graceful degradation при отсутствии подключения к Ollama.
 */
public class OllamaUnavailableException extends RuntimeException {

    public OllamaUnavailableException(String message) {
        super(message);
    }

    public OllamaUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
