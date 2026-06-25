package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.scaffolding.dto.CompilationResult;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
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

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INFRASTRUCTURE, tags = {"compiler", "build", "gradle"})
@RequiredArgsConstructor
public class CompilerAgent implements ToolAgent {

    private final FileManagerProperties properties;

    @Override
    public String getName() {
        return "compiler";
    }

    @Override
    public String getDescription() {
        return "Запускает процесс сборки проекта (./gradlew build) и возвращает результат компиляции.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true; // Не требует специфического контекста
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
                    if (Boolean.TRUE.equals(context.payload().get("dryRun"))) {
                        File projectDir = new File(properties.getProjectRootDir()).getAbsoluteFile();
                        CompilationResult result = new CompilationResult(true, "Dry run: gradlew build -x test was not executed.");
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Dry run completed. Build command was not executed.",
                                Map.of(
                                        "dryRun", true,
                                        "projectDir", projectDir.getAbsolutePath(),
                                        "command", "gradlew build -x test",
                                        "compilationResult", result
                                )
                        );
                    }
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
