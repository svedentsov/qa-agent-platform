package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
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
import java.util.Objects;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"git", "commit", "version-control"})
@RequiredArgsConstructor
public class GitCommitAgent implements ToolAgent {

    private static final String LOCAL_OUTBOX_SOURCE = "local-outbox";

    private final FileManagerProperties properties;

    @Override
    public String getName() {
        return "git-commit";
    }

    @Override
    public String getDescription() {
        return "Creates a branch, stages files, and commits them, or records the commit action in a local outbox.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("branch_name")
                && context.payload().containsKey("commit_message")
                && context.payload().containsKey("file_paths");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            String branchName = String.valueOf(context.payload().get("branch_name"));
            String commitMessage = String.valueOf(context.payload().get("commit_message"));
            List<String> filePaths = (List<String>) context.payload().get("file_paths");
            Path projectRoot = Path.of(properties.getProjectRootDir()).toAbsolutePath();

            if (isDryRun(context.payload())) {
                GitCommitResult result = new GitCommitResult(branchName, "dry-run", filePaths);
                return new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Dry run: branch creation, staging and commit skipped.",
                        Map.of(
                                "source", "dry-run",
                                "gitCommitResult", result,
                                "commitMessage", commitMessage,
                                "projectRoot", projectRoot.toString(),
                                "dryRun", true
                        )
                );
            }

            if (isLocalOutbox(context.payload())) {
                return localOutboxResult(branchName, commitMessage, filePaths, projectRoot);
            }

            try (Git git = Git.open(projectRoot.toFile())) {
                log.info("GitCommitAgent: creating branch '{}'", branchName);
                git.checkout().setCreateBranch(true).setName(branchName).call();

                log.info("GitCommitAgent: adding {} files", filePaths.size());
                for (String filePath : filePaths) {
                    String relativePath = projectRoot.relativize(Path.of(filePath).toAbsolutePath()).toString().replace('\\', '/');
                    git.add().addFilepattern(relativePath).call();
                }

                log.info("GitCommitAgent: committing '{}'", commitMessage);
                RevCommit commit = git.commit().setMessage(commitMessage).call();
                String commitHash = commit.getId().getName();

                git.checkout().setName("main").call();

                GitCommitResult result = new GitCommitResult(branchName, commitHash, filePaths);
                return new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Git commit created: source=git, branchName=%s, commitHash=%s"
                                .formatted(branchName, commitHash.substring(0, 7)),
                        Map.of(
                                "source", "git",
                                "gitCommitResult", result,
                                "commitMessage", commitMessage,
                                "projectRoot", projectRoot.toString()
                        )
                );

            } catch (IOException | GitAPIException e) {
                throw new ProcessingException("Error while executing Git operation.", e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private AgentResult localOutboxResult(
            String branchName,
            String commitMessage,
            List<String> filePaths,
            Path projectRoot
    ) {
        int suffix = Math.floorMod(Objects.hash(branchName, commitMessage, filePaths), 900000) + 100000;
        String commitHash = "local-git-" + Integer.toHexString(suffix);
        GitCommitResult result = new GitCommitResult(branchName, commitHash, filePaths);
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Git commit recorded: source=%s, branchName=%s, commitHash=%s"
                        .formatted(LOCAL_OUTBOX_SOURCE, branchName, commitHash),
                Map.of(
                        "source", LOCAL_OUTBOX_SOURCE,
                        "gitCommitResult", result,
                        "commitMessage", commitMessage,
                        "projectRoot", projectRoot.toString(),
                        "localOutbox", true
                )
        );
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private boolean isLocalOutbox(Map<String, Object> payload) {
        Object value = payload.get("localOutbox");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
