package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.scaffolding.dto.FileOperationResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.web.FileManagerProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * L2 Агент-Инструмент ("руки" Гефеста) для безопасного взаимодействия с файловой системой.
 * <p>
 * Предоставляет атомарные операции для чтения и записи файлов, обеспечивая
 * защиту от атак "Path Traversal" путем валидации всех путей относительно
 * сконфигурированной корневой директории проекта.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileSystemAgent implements ToolAgent {

    private final FileManagerProperties properties;
    private Path projectRoot;

    /**
     * Инициализирует сервис после внедрения зависимостей.
     * Определяет и нормализует корневую директорию проекта для обеспечения безопасности.
     */
    @PostConstruct
    public void init() {
        this.projectRoot = Paths.get(properties.getProjectRootDir()).toAbsolutePath().normalize();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "file-system-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Выполняет безопасные операции чтения и записи файлов в рамках директории проекта.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("operation");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Выполнение файловых операций требует утверждения человеком, так как
     * является потенциально деструктивным действием.
     */
    @Override
    public boolean requiresApproval() {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String operation = (String) context.payload().get("operation");

        return switch (operation.toLowerCase()) {
            case "write" -> writeFile(context);
            case "read" -> readFile(context);
            default -> Mono.error(new IllegalArgumentException("Неизвестная операция: " + operation));
        };
    }

    private Mono<AgentResult> writeFile(AgentContext context) {
        return Mono.fromCallable(() -> {
            String filePath = (String) context.payload().get("file_path");
            String content = (String) context.payload().get("content");
            Path resolvedPath = validateAndResolvePath(filePath);

            try {
                Files.createDirectories(resolvedPath.getParent());
                Files.writeString(resolvedPath, content, StandardCharsets.UTF_8);
                log.info("Файл успешно записан: {}", resolvedPath);
                FileOperationResult opResult = new FileOperationResult(filePath, true, "Файл успешно записан.", (long) content.length());
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, opResult.message(), Map.of("fileOperationResult", opResult));
            } catch (IOException e) {
                throw new ProcessingException("Ошибка записи файла: " + filePath, e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private Mono<AgentResult> readFile(AgentContext context) {
        return Mono.fromCallable(() -> {
            String filePath = (String) context.payload().get("file_path");
            Path resolvedPath = validateAndResolvePath(filePath);
            try {
                String content = Files.readString(resolvedPath, StandardCharsets.UTF_8);
                log.info("Файл успешно прочитан: {}", resolvedPath);
                FileOperationResult opResult = new FileOperationResult(filePath, true, "Файл успешно прочитан.", (long) content.length());
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, opResult.message(), Map.of("fileContent", content, "fileOperationResult", opResult));
            } catch (IOException e) {
                throw new ProcessingException("Ошибка чтения файла: " + filePath, e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private Path validateAndResolvePath(String relativePath) {
        if (projectRoot == null) {
            throw new IllegalStateException("Корневая директория проекта не была инициализирована.");
        }
        Path resolvedPath = projectRoot.resolve(relativePath).normalize();
        if (!resolvedPath.startsWith(projectRoot)) {
            throw new SecurityException("Атака Path Traversal заблокирована. Попытка доступа за пределы корневой директории: " + relativePath);
        }
        return resolvedPath;
    }
}
