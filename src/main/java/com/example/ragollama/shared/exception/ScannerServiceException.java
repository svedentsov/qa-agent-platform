package com.example.ragollama.shared.exception;

/**
 * Исключение, выбрасываемое при сбое взаимодействия с внешним сервисом-сканером.
 * <p>
 * Это кастомное, непроверяемое (unchecked) исключение используется для того, чтобы
 * явно сигнализировать о проблемах на уровне интеграции, позволяя вышестоящим
 * компонентам (агентам) корректно обрабатывать такие сценарии.
 */
public class ScannerServiceException extends ProcessingException {

    /**
     * Конструктор с сообщением и причиной.
     *
     * @param message Детальное описание ошибки.
     * @param cause   Исходное исключение-причина, например, от WebClient.
     */
    public ScannerServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
