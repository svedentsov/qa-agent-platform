package com.example.ragollama.shared.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Исключение, выбрасываемое при нарушении контракта между компонентами
 * конвейера AI-агентов.
 * <p>
 * Сигнализирует о том, что один из агентов в цепочке не вернул результат,
 * ожидаемый последующим агентом или вызывающим слоем (например, контроллером).
 * Это указывает на ошибку в конфигурации или логике самого конвейера.
 * Аннотация {@code @ResponseStatus} обеспечивает возврат корректного HTTP-кода 500.
 */
@ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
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
