package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.git.tool.GitHubApiClient;
import com.example.ragollama.scaffolding.dto.GitCommitResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Агент-Инструмент (часть вектора CI/CD интеграции) для создания Pull Request.
 * <p>
 * ВАЖНО: В текущей реализации это заглушка, которая не выполняет реальных
 * API-вызовов, а лишь имитирует результат для демонстрации конвейера.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class PullRequestCreatorAgent implements ToolAgent {

    private final GitHubApiClient gitHubApiClient; // Зависимость для будущей реализации

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "pull-request-creator-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Создает Pull Request в GitHub из указанной ветки в 'main'.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("gitCommitResult") &&
                context.payload().containsKey("pullRequestDescription");
    }

    /**
     * {@inheritDoc}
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
        // --- ЛОГИКА-ЗАГЛУШКА ---
        return Mono.fromCallable(() -> {
            GitCommitResult commitResult = (GitCommitResult) context.payload().get("gitCommitResult");
            String description = (String) context.payload().get("pullRequestDescription");
            String branchName = commitResult.branchName();

            int prNumber = 100 + new java.util.Random().nextInt(900);
            String prUrl = "https://github.com/example/repo/pull/" + prNumber;

            log.warn("ЗАГЛУШКА: Имитация создания Pull Request для ветки '{}'. URL: {}", branchName, prUrl);
            log.warn("Тело PR:\n{}", description);

            String summary = "Pull Request #" + prNumber + " успешно создан.";
            return new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    summary,
                    Map.of("pullRequestUrl", prUrl, "pullRequestNumber", prNumber)
            );
        });
    }
}
