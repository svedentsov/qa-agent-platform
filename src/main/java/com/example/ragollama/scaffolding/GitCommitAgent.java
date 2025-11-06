package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.scaffolding.dto.GitCommitResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.web.FileManagerProperties;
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

/**
 * L2 Агент-Инструмент ("фиксатор" Гефеста) для взаимодействия с локальным Git-репозиторием.
 * <p>
 * Выполняет операции по созданию веток, добавлению файлов и созданию коммитов,
 * позволяя системе сохранять результаты своей работы в системе контроля версий.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class GitCommitAgent implements ToolAgent {

    private final FileManagerProperties properties;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "git-commit-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Создает новую ветку, добавляет указанные файлы и делает коммит с заданным сообщением.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("branch_name") &&
                context.payload().containsKey("commit_message") &&
                context.payload().containsKey("file_paths");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Создание коммитов является операцией, изменяющей состояние репозитория,
     * и по умолчанию должно требовать утверждения.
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
        return Mono.fromCallable(() -> {
            String branchName = (String) context.payload().get("branch_name");
            String commitMessage = (String) context.payload().get("commit_message");
            List<String> filePaths = (List<String>) context.payload().get("file_paths");
            Path projectRoot = Path.of(properties.getProjectRootDir()).toAbsolutePath();

            try (Git git = Git.open(projectRoot.toFile())) {
                log.info("GitCommitAgent: Создание ветки '{}'...", branchName);
                git.checkout().setCreateBranch(true).setName(branchName).call();

                log.info("Добавление {} файлов в индекс...", filePaths.size());
                for (String filePath : filePaths) {
                    // JGit требует пути относительно корня репозитория
                    String relativePath = projectRoot.relativize(Path.of(filePath).toAbsolutePath()).toString().replace('\\', '/');
                    git.add().addFilepattern(relativePath).call();
                }

                log.info("Создание коммита с сообщением: '{}'", commitMessage);
                RevCommit commit = git.commit().setMessage(commitMessage).call();
                String commitHash = commit.getId().getName();

                // Возвращаемся на основную ветку (опционально, но хорошая практика)
                git.checkout().setName("main").call();

                String summary = "Коммит " + commitHash.substring(0, 7) + " успешно создан в ветке " + branchName;
                GitCommitResult result = new GitCommitResult(branchName, commitHash, filePaths);
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("gitCommitResult", result));

            } catch (IOException | GitAPIException e) {
                throw new ProcessingException("Ошибка при выполнении Git-операции.", e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }
}
