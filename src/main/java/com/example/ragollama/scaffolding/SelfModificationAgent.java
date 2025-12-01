package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.web.FileManagerProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * L2 Агент-Инструмент для внесения изменений в собственную кодовую базу.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SelfModificationAgent implements ToolAgent {

    private final FileManagerProperties properties;
    private Path projectRoot;

    @PostConstruct
    public void init() {
        this.projectRoot = Paths.get(properties.getProjectRootDir()).toAbsolutePath().normalize();
    }

    @Override
    public String getName() {
        return "self-modification";
    }

    @Override
    public String getDescription() {
        return "Применяет diff-патч к файлу в исходном коде проекта.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("file_path") &&
                context.payload().containsKey("patch_content");
    }

    /**
     * Критически важная проверка безопасности.
     * Любая модификация кода должна быть одобрена оператором.
     */
    @Override
    public boolean requiresApproval() {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        // Логика "эмоциональной блокировки" удалена.
        // Мы доверяем механизму requiresApproval() и валидации путей.
        return applyPatch(context);
    }

    private Mono<AgentResult> applyPatch(AgentContext context) {
        return Mono.fromCallable(() -> {
            String relativePath = (String) context.payload().get("file_path");
            String patchContent = (String) context.payload().get("patch_content");
            Path targetFile = validateAndResolvePath(relativePath);

            if (!Files.exists(targetFile)) {
                throw new ProcessingException("Файл для применения патча не найден: " + relativePath);
            }

            log.warn("SelfModificationAgent: ПРИМЕНЕНИЕ ПАТЧА К ФАЙЛУ: {}", targetFile);

            // Используем системную утилиту `patch` для надежного применения
            ProcessBuilder processBuilder = new ProcessBuilder("patch", targetFile.toString());
            processBuilder.directory(projectRoot.toFile());

            try {
                Process process = processBuilder.start();
                process.getOutputStream().write(patchContent.getBytes(StandardCharsets.UTF_8));
                process.getOutputStream().close();

                int exitCode = process.waitFor();

                if (exitCode == 0) {
                    String summary = "Патч успешно применен к файлу: " + relativePath;
                    log.info(summary);
                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("modifiedFile", relativePath));
                } else {
                    String errorOutput;
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                        errorOutput = reader.lines().reduce((acc, line) -> acc + "\n" + line).orElse("");
                    }
                    String summary = "Не удалось применить патч. Ошибка: " + errorOutput;
                    log.error(summary);
                    // Возвращаем FAILURE, но не бросаем исключение, чтобы оркестратор мог обработать результат
                    return new AgentResult(getName(), AgentResult.Status.FAILURE, summary, Map.of("errorOutput", errorOutput));
                }
            } catch (IOException | InterruptedException e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new ProcessingException("Системная ошибка при выполнении команды 'patch'.", e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private Path validateAndResolvePath(String relativePath) {
        if (projectRoot == null) {
            throw new IllegalStateException("Корневая директория проекта не была инициализирована.");
        }
        // Защита от Path Traversal
        Path resolvedPath = projectRoot.resolve(relativePath).normalize();
        if (!resolvedPath.startsWith(projectRoot)) {
            throw new SecurityException("Атака Path Traversal заблокирована: " + relativePath);
        }
        return resolvedPath;
    }
}
