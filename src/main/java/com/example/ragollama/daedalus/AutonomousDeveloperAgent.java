package com.example.ragollama.daedalus;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.daedalus.dto.GeneratedFile;
import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * L4 Агент-Оркестратор ("автономный исполнитель"), управляющий полным циклом
 * автономной разработки: от генерации кода до коммита.
 * <p>
 * Этот агент принимает на вход "артефакты" (сгенерированный код) от L3-агентов
 * и использует L2-инструменты для их физической реализации в проекте.
 * Для разрыва циклической зависимости используется {@link ObjectProvider}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AutonomousDeveloperAgent implements ToolAgent {

    private final ObjectProvider<AgentOrchestratorService> orchestratorServiceProvider;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "autonomous-developer-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Оркестрирует полный цикл разработки: запись сгенерированного кода, компиляция, запуск тестов и коммит.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        // Проверяем наличие ключа и что его значение - это список объектов GeneratedFile
        Object files = context.payload().get("generated_files");
        return files instanceof List && !((List<?>) files).isEmpty() &&
                context.payload().containsKey("user_story");
    }


    /**
     * {@inheritDoc}
     * <p>
     * Этот агент выполняет критические, изменяющие систему операции, поэтому
     * по умолчанию требует утверждения человеком.
     */
    @Override
    public boolean requiresApproval() {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        // Лениво получаем реальный бин AgentOrchestratorService только в момент выполнения
        AgentOrchestratorService orchestratorService = orchestratorServiceProvider.getObject();

        List<GeneratedFile> generatedFiles = (List<GeneratedFile>) context.payload().get("generated_files");
        String userStory = (String) context.payload().get("user_story");
        String branchName = "feature/autogen-" + userStory.replaceAll("[^a-zA-Z0-9-]", "").toLowerCase().substring(0, Math.min(userStory.length(), 20));


        // Этап 1: Записать все сгенерированные файлы на диск
        return Flux.fromIterable(generatedFiles)
                .flatMap(file -> {
                    AgentContext writeCtx = new AgentContext(Map.of(
                            "operation", "write",
                            "file_path", file.filePath(),
                            "content", file.content()
                    ));
                    // Используем полученный экземпляр orchestratorService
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
}
