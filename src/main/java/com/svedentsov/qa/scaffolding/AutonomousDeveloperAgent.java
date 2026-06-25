package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.scaffolding.dto.GeneratedFile;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class AutonomousDeveloperAgent implements ToolAgent {

    private final ObjectProvider<AgentOrchestratorService> orchestratorServiceProvider;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "autonomous-developer";
    }

    @Override
    public String getDescription() {
        return "Оркестрирует полный цикл разработки: запись сгенерированного кода, компиляция, запуск тестов и коммит.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Object files = context.payload().get("generated_files");
        return files instanceof List && !((List<?>) files).isEmpty() &&
                context.payload().containsKey("user_story");
    }


    @SuppressWarnings("unchecked")
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        AgentOrchestratorService orchestratorService = orchestratorServiceProvider.getObject();

        List<GeneratedFile> generatedFiles = toGeneratedFiles(context.payload().get("generated_files"));
        String userStory = (String) context.payload().get("user_story");
        String branchName = buildBranchName(userStory);

        if (isDryRun(context)) {
            List<String> filePaths = generatedFiles.stream().map(GeneratedFile::filePath).collect(Collectors.toList());
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run completed. Autonomous development plan prepared without file writes, compilation, or commit.",
                    Map.of(
                            "dryRun", true,
                            "plannedBranchName", branchName,
                            "plannedFilePaths", filePaths,
                            "plannedFileCount", generatedFiles.size()
                    )
            ));
        }


        // Этап 1: Записать все сгенерированные файлы на диск
        return Flux.fromIterable(generatedFiles)
                .flatMap(file -> {
                    AgentContext writeCtx = new AgentContext(Map.of(
                            "operation", "write",
                            "file_path", file.filePath(),
                            "content", file.content()
                    ));
                    return orchestratorService.invokeSingle("file-system-agent", writeCtx);
                })
                .collectList()
                .flatMap(writeResults -> {
                    log.info("Все {} файлов успешно записаны.", writeResults.size());
                    // Этап 2: Запустить компиляцию
                    return orchestratorService.invokeSingle("compiler-agent", new AgentContext(Map.of()));
                })
                .flatMap(compilationResult -> {
                    if (compilationResult.status() == AgentResult.Status.FAILURE) {
                        log.error("Сборка проекта провалена. Автономная разработка прервана. Вывод компилятора:\n{}",
                                ((Map<String, Object>) compilationResult.details().get("compilationResult")).get("compilerOutput"));
                        return Mono.error(new ProcessingException("Ошибка компиляции сгенерированного кода."));
                    }
                    log.info("Сборка проекта успешно завершена.");
                    // Этап 3 (MVP): Создать коммит
                    List<String> filePaths = generatedFiles.stream().map(GeneratedFile::filePath).collect(Collectors.toList());
                    AgentContext commitCtx = new AgentContext(Map.of(
                            "branch_name", branchName,
                            "commit_message", "feat: Scaffold feature based on story - '" + userStory + "'",
                            "file_paths", filePaths
                    ));
                    return orchestratorService.invokeSingle("git-commit-agent", commitCtx);
                })
                .map(commitResult -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Автономный цикл разработки успешно завершен. Создан коммит.",
                        commitResult.details()
                ));
    }

    private List<GeneratedFile> toGeneratedFiles(Object rawFiles) {
        if (!(rawFiles instanceof List<?> files)) {
            throw new ProcessingException("generated_files must be a non-empty list.");
        }
        return files.stream()
                .map(file -> file instanceof GeneratedFile generatedFile
                        ? generatedFile
                        : objectMapper.convertValue(file, GeneratedFile.class))
                .toList();
    }

    private String buildBranchName(String userStory) {
        String sanitized = userStory == null ? "" : userStory.replaceAll("[^a-zA-Z0-9-]", "").toLowerCase();
        if (sanitized.isBlank()) {
            sanitized = "story";
        }
        return "feature/autogen-" + sanitized.substring(0, Math.min(sanitized.length(), 20));
    }

    private boolean isDryRun(AgentContext context) {
        return Boolean.TRUE.equals(context.payload().get("dryRun"));
    }
}
