package com.example.ragollama.agent.git.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.git.tools.GitApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@Toolbox(name = "GitAnalysisTools", description = "Инструменты для анализа Git-репозиториев: поиск измененных файлов, коммитов, diff'ов.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"git", "diff", "changed-files", "commits"})
@RequiredArgsConstructor
public class GitInspectorAgent implements ToolAgent {

    public static final String OLD_REF_KEY = "oldRef";
    public static final String NEW_REF_KEY = "newRef";

    private final GitApiClient gitApiClient;

    @Override
    public String getName() {
        return "git-inspector";
    }

    @Override
    public String getDescription() {
        return "Определяет список измененных файлов между двумя Git-ссылками (коммитами, ветками).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(OLD_REF_KEY) && context.payload().containsKey(NEW_REF_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String oldRef = (String) context.payload().get(OLD_REF_KEY);
        String newRef = (String) context.payload().get(NEW_REF_KEY);

        log.info("GitInspectorAgent: запуск анализа изменений между {} и {}", oldRef, newRef);

        return gitApiClient.getChangedFiles(oldRef, newRef)
                .map(changedFiles -> {
                    String summary = String.format("Анализ завершен. Найдено %d измененных файлов между '%s' и '%s'.",
                            changedFiles.size(), oldRef, newRef);
                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of("changedFiles", changedFiles)
                    );
                });
    }
}
