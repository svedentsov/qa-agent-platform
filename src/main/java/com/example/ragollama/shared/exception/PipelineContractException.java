package com.example.ragollama.shared.exception;

/**
 * Исключение, выбрасываемое при нарушении контракта между компонентами
 * конвейера AI-агентов.
 * <p>
 * Сигнализирует о том, что один из агентов в цепочке не вернул результат,
 * ожидаемый последующим агентом или вызывающим слоем (например, контроллером).
 * Это указывает на ошибку в конфигурации или логике самого конвейера.
 */
public class PipelineContractException extends IllegalStateException {

    /**
     * Конструктор с сообщением об ошибке.
     *
     * @param message Детальное описание нарушения контракта.
     */
    public PipelineContractException(String message) {
        super(message);
    }
}
