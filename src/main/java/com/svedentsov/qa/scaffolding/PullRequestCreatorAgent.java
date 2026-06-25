package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.git.tool.GitHubApiClient;
import com.svedentsov.qa.scaffolding.dto.GitCommitResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"pull-request", "github", "git"})
@RequiredArgsConstructor
public class PullRequestCreatorAgent implements ToolAgent {

    private final GitHubApiClient gitHubApiClient;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "pull-request-creator";
    }

    @Override
    public String getDescription() {
        return "Создает Pull Request в GitHub из указанной ветки в 'main'.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("gitCommitResult") &&
                context.payload().containsKey("pullRequestDescription");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        // --- ЛОГИКА-ЗАГЛУШКА ---
        return Mono.fromCallable(() -> {
            GitCommitResult commitResult = toGitCommitResult(context.payload().get("gitCommitResult"));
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

    private GitCommitResult toGitCommitResult(Object value) {
        if (value instanceof GitCommitResult result) {
            return result;
        }
        return objectMapper.convertValue(value, GitCommitResult.class);
    }
}
