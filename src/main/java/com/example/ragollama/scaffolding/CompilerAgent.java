package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.scaffolding.dto.CompilationResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.web.FileManagerProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * L2 Агент-Инструмент ("валидатор" Гефеста) для компиляции и сборки проекта.
 * <p>
 * Запускает внешний процесс сборки (Gradle) и анализирует его результат,
 * предоставляя обратную связь о корректности кода.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class CompilerAgent implements ToolAgent {

    private final FileManagerProperties properties;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "compiler-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Запускает процесс сборки проекта (./gradlew build) и возвращает результат компиляции.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return true; // Не требует специфического контекста
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
                    log.info("CompilerAgent: Запуск сборки проекта...");
                    File projectDir = new File(properties.getProjectRootDir()).getAbsoluteFile();
                    String gradlewExecutable = System.getProperty("os.name").toLowerCase().startsWith("windows") ? "gradlew.bat" : "./gradlew";

                    ProcessBuilder processBuilder = new ProcessBuilder(gradlewExecutable, "build", "-x", "test");
                    processBuilder.directory(projectDir);
                    processBuilder.redirectErrorStream(true); // Объединяем stdout и stderr

                    try {
                        Process process = processBuilder.start();
                        StringBuilder output = new StringBuilder();
                        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                output.append(line).append(System.lineSeparator());
                            }
                        }

                        int exitCode = process.waitFor();
                        boolean success = (exitCode == 0);
                        String summary = success ? "Сборка проекта успешно завершена." : "Сборка проекта провалена.";
                        log.info("CompilerAgent: {}", summary);

                        CompilationResult result = new CompilationResult(success, output.toString());
                        return new AgentResult(
                                getName(),
                                success ? AgentResult.Status.SUCCESS : AgentResult.Status.FAILURE,
                                summary,
                                Map.of("compilationResult", result)
                        );

                    } catch (IOException | InterruptedException e) {
                        Thread.currentThread().interrupt(); // Восстанавливаем флаг прерывания
                        throw new ProcessingException("Ошибка при запуске процесса сборки.", e);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic());
    }
}
