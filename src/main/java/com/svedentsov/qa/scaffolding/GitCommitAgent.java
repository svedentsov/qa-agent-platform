package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.scaffolding.dto.GitCommitResult;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.revwalk.RevCommit;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"git", "commit", "version-control"})
@RequiredArgsConstructor
public class GitCommitAgent implements ToolAgent {

    private final FileManagerProperties properties;

    @Override
    public String getName() {
        return "git-commit";
    }

    @Override
    public String getDescription() {
        return "Создает новую ветку, добавляет указанные файлы и делает коммит с заданным сообщением.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("branch_name") &&
                context.payload().containsKey("commit_message") &&
                context.payload().containsKey("file_paths");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            String branchName = (String) context.payload().get("branch_name");
            String commitMessage = (String) context.payload().get("commit_message");
            List<String> filePaths = (List<String>) context.payload().get("file_paths");
            Path projectRoot = Path.of(properties.getProjectRootDir()).toAbsolutePath();
            if (isDryRun(context.payload())) {
                GitCommitResult result = new GitCommitResult(branchName, "dry-run", filePaths);
                return new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Dry run: branch creation, staging and commit skipped.",
                        Map.of(
                                "gitCommitResult", result,
                                "commitMessage", commitMessage,
                                "projectRoot", projectRoot.toString(),
                                "dryRun", true
                        )
                );
            }

            try (Git git = Git.open(projectRoot.toFile())) {
                log.info("GitCommitAgent: Создание ветки '{}'...", branchName);
                git.checkout().setCreateBranch(true).setName(branchName).call();

                log.info("Добавление {} файлов в индекс...", filePaths.size());
                for (String filePath : filePaths) {
                    String relativePath = projectRoot.relativize(Path.of(filePath).toAbsolutePath()).toString().replace('\\', '/');
                    git.add().addFilepattern(relativePath).call();
                }

                log.info("Создание коммита с сообщением: '{}'", commitMessage);
                RevCommit commit = git.commit().setMessage(commitMessage).call();
                String commitHash = commit.getId().getName();

                git.checkout().setName("main").call();

                String summary = "Коммит " + commitHash.substring(0, 7) + " успешно создан в ветке " + branchName;
                GitCommitResult result = new GitCommitResult(branchName, commitHash, filePaths);
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("gitCommitResult", result));

            } catch (IOException | GitAPIException e) {
                throw new ProcessingException("Ошибка при выполнении Git-операции.", e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
