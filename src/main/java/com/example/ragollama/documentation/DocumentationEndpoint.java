package com.example.ragollama.documentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Кастомный Actuator-эндпоинт для генерации документации "на лету".
 * <p>
 * Предоставляет HTTP-интерфейс для доступа к автоматически сгенерированному
 * каталогу агентов, делая его доступным для CI/CD и других систем.
 * Использует современное API Actuator с аннотацией {@link Endpoint}.
 */
@Component
@Endpoint(id = "docs")
@RequiredArgsConstructor
@Tag(name = "Documentation", description = "API для генерации документации")
public class DocumentationEndpoint {

    private final DocumentationGeneratorService documentationGeneratorService;

    /**
     * Генерирует и возвращает каталог AI-агентов в формате Markdown.
     *
     * @return {@link Mono} со строкой, содержащей Markdown-документацию.
     */
    @ReadOperation(produces = MediaType.TEXT_MARKDOWN_VALUE)
    @Operation(summary = "Сгенерировать каталог AI-агентов в формате Markdown")
    public Mono<String> generateAgentsDocumentation() {
        return documentationGeneratorService.generateAgentsMarkdown();
    }
}
