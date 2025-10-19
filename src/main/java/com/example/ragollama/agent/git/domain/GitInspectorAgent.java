package com.example.ragollama.agent.git.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.git.tools.GitApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * QA-агент для инспекции Git-репозитория.
 * <p>
 * Основная задача этого агента — получить список файлов, измененных
 * между двумя указанными Git-ссылками (коммитами, ветками или тегами).
 * Он делегирует всю низкоуровневую работу с Git-репозиторием
 * специализированному клиенту {@link GitApiClient}.
 */
@Slf4j
@Component
@Toolbox(name = "GitAnalysisTools", description = "Инструменты для анализа Git-репозиториев: поиск измененных файлов, коммитов, diff'ов.")
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class GitInspectorAgent implements ToolAgent {

    public static final String OLD_REF_KEY = "oldRef";
    public static final String NEW_REF_KEY = "newRef";

    private final GitApiClient gitApiClient;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "git-inspector";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Определяет список измененных файлов между двумя Git-ссылками (коммитами, ветками).";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(OLD_REF_KEY) && context.payload().containsKey(NEW_REF_KEY);
    }

    /**
     * Асинхронно выполняет анализ Git diff.
     *
     * @param context Контекст, содержащий `oldRef` и `newRef`.
     * @return {@link Mono} с результатом, содержащим список измененных файлов.
     */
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
