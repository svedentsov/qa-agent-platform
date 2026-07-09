package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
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

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Component
@RequiredArgsConstructor
public class AutonomousDeveloperAgent implements ToolAgent {

    private static final String FILE_SYSTEM_AGENT = "file-system";
    private static final String COMPILER_AGENT = "compiler";
    private static final String GIT_COMMIT_AGENT = "git-commit";

    private final ObjectProvider<AgentPipelineExecutionService> orchestratorServiceProvider;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "autonomous-developer";
    }

    @Override
    public String getDescription() {
        return "Coordinates a safe autonomous development workflow: write generated files, build, and record a commit action.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Object files = context.payload().get("generated_files");
        return files instanceof List<?> list && !list.isEmpty()
                && context.payload().containsKey("user_story");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        AgentPipelineExecutionService orchestratorService = orchestratorServiceProvider.getObject();
        List<GeneratedFile> generatedFiles = toGeneratedFiles(context.payload().get("generated_files"));
        String userStory = text(context.payload().get("user_story"), "Generated feature");
        String branchName = buildBranchName(userStory);
        boolean dryRun = isDryRun(context.payload());
        boolean repositoryMutationAllowed = repositoryMutationAllowed(context.payload());
        String mode = repositoryMutationAllowed ? "repository" : "local-sandbox";
        String sandboxRoot = sandboxRoot(userStory, generatedFiles);
        List<String> targetFilePaths = generatedFiles.stream()
                .map(file -> targetFilePath(file, sandboxRoot, repositoryMutationAllowed))
                .toList();

        if (dryRun) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run completed. Autonomous development plan prepared: mode=%s, plannedFileCount=%d"
                            .formatted(mode, generatedFiles.size()),
                    Map.of(
                            "dryRun", true,
                            "mode", mode,
                            "plannedBranchName", branchName,
                            "plannedFilePaths", targetFilePaths,
                            "plannedFileCount", generatedFiles.size()
                    )
            ));
        }

        List<FileWritePlan> fileWritePlans = writePlans(generatedFiles, targetFilePaths);
        return Flux.fromIterable(fileWritePlans)
                .concatMap(plan -> orchestratorService.runSingleAgent(FILE_SYSTEM_AGENT, new AgentContext(Map.of(
                        "operation", "write",
                        "path", plan.targetPath(),
                        "content", plan.file().content() == null ? "" : plan.file().content()
                ))))
                .collectList()
                .flatMap(writeResults -> {
                    if (hasFailures(writeResults)) {
                        return Mono.just(workflowFailure(
                                userStory,
                                mode,
                                targetFilePaths,
                                writeResults,
                                List.of(),
                                "file-write"
                        ));
                    }
                    return orchestratorService.runSingleAgent(COMPILER_AGENT, new AgentContext(Map.of()))
                            .flatMap(compileResult -> {
                                if (compileResult.status() == AgentResult.Status.FAILURE) {
                                    return Mono.just(workflowFailure(
                                            userStory,
                                            mode,
                                            targetFilePaths,
                                            writeResults,
                                            List.of(compileResult),
                                            "compile"
                                    ));
                                }
                                return commit(orchestratorService, branchName, userStory, targetFilePaths, mode, repositoryMutationAllowed)
                                        .map(commitResult -> workflowSuccess(
                                                userStory,
                                                mode,
                                                sandboxRoot,
                                                targetFilePaths,
                                                writeResults,
                                                compileResult,
                                                commitResult
                                        ));
                            });
                });
    }

    private Mono<AgentResult> commit(
            AgentPipelineExecutionService orchestratorService,
            String branchName,
            String userStory,
            List<String> targetFilePaths,
            String mode,
            boolean repositoryMutationAllowed
    ) {
        Map<String, Object> commitPayload = new LinkedHashMap<>();
        commitPayload.put("branch_name", branchName);
        commitPayload.put("commit_message", "feat: scaffold feature based on story - '" + userStory + "'");
        commitPayload.put("file_paths", targetFilePaths);
        if (!repositoryMutationAllowed) {
            commitPayload.put("localOutbox", true);
            commitPayload.put("mode", mode);
        }
        return orchestratorService.runSingleAgent(GIT_COMMIT_AGENT, new AgentContext(commitPayload));
    }

    private AgentResult workflowSuccess(
            String userStory,
            String mode,
            String sandboxRoot,
            List<String> targetFilePaths,
            List<AgentResult> writeResults,
            AgentResult compileResult,
            AgentResult commitResult
    ) {
        List<AgentResult> workflowResults = concat(writeResults, List.of(compileResult, commitResult));
        List<String> failedChildren = failures(workflowResults);
        if (!failedChildren.isEmpty()) {
            return workflowFailure(userStory, mode, targetFilePaths, writeResults, List.of(compileResult, commitResult), "commit");
        }

        Object commitDetails = commitResult.details().get("gitCommitResult");
        Object commitSource = commitResult.details().getOrDefault("source", "unknown");
        String summary = "Autonomous development workflow completed: mode=%s, fileCount=%d, buildStatus=%s, commitSource=%s, files=%s"
                .formatted(mode, targetFilePaths.size(), compileResult.status(), commitSource, targetFilePaths);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("mode", mode);
        details.put("userStory", userStory);
        details.put("sandboxRoot", sandboxRoot);
        details.put("targetFilePaths", targetFilePaths);
        details.put("commitSource", commitSource);
        details.put("gitCommitResult", commitDetails == null ? Map.of() : commitDetails);
        details.put("failedChildren", failedChildren);
        details.put("workflowResults", workflowResults);
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private AgentResult workflowFailure(
            String userStory,
            String mode,
            List<String> targetFilePaths,
            List<AgentResult> writeResults,
            List<AgentResult> laterResults,
            String failedStage
    ) {
        List<AgentResult> workflowResults = concat(writeResults, laterResults);
        List<String> failedChildren = failures(workflowResults);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("mode", mode);
        details.put("userStory", userStory);
        details.put("targetFilePaths", targetFilePaths);
        details.put("failedStage", failedStage);
        details.put("failedChildren", failedChildren);
        details.put("workflowResults", workflowResults);
        return new AgentResult(
                getName(),
                AgentResult.Status.FAILURE,
                "Autonomous development workflow failed: mode=%s, failedStage=%s, failures=%s"
                        .formatted(mode, failedStage, failedChildren),
                details
        );
    }

    private List<GeneratedFile> toGeneratedFiles(Object rawFiles) {
        if (!(rawFiles instanceof List<?> files) || files.isEmpty()) {
            throw new ProcessingException("generated_files must be a non-empty list.");
        }
        return files.stream()
                .map(file -> file instanceof GeneratedFile generatedFile
                        ? generatedFile
                        : objectMapper.convertValue(file, GeneratedFile.class))
                .toList();
    }

    private List<FileWritePlan> writePlans(List<GeneratedFile> generatedFiles, List<String> targetFilePaths) {
        return java.util.stream.IntStream.range(0, generatedFiles.size())
                .mapToObj(index -> new FileWritePlan(generatedFiles.get(index), targetFilePaths.get(index)))
                .toList();
    }

    private String targetFilePath(GeneratedFile file, String sandboxRoot, boolean repositoryMutationAllowed) {
        if (repositoryMutationAllowed) {
            return file.filePath();
        }
        return Path.of(sandboxRoot, sanitizeRelativePath(file.filePath())).toString().replace('\\', '/');
    }

    private String sanitizeRelativePath(String rawPath) {
        String path = rawPath == null || rawPath.isBlank() ? "generated-file.txt" : rawPath.trim().replace('\\', '/');
        path = path.replaceFirst("^[A-Za-z]:", "");
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        path = path.replace("..", "_");
        path = path.replaceAll("[^a-zA-Z0-9_./-]", "_");
        path = path.replaceAll("/+", "/");
        if (path.isBlank() || path.endsWith("/")) {
            path = path + "generated-file.txt";
        }
        return path;
    }

    private String sandboxRoot(String userStory, List<GeneratedFile> generatedFiles) {
        String slug = slug(userStory);
        int suffix = Math.floorMod(Objects.hash(userStory, generatedFiles), 900000) + 100000;
        return Path.of("build", "autonomous-developer-workspaces", slug + "-" + Integer.toHexString(suffix))
                .toString()
                .replace('\\', '/');
    }

    private String buildBranchName(String userStory) {
        return "feature/autogen-" + slug(userStory);
    }

    private String slug(String value) {
        String sanitized = value == null ? "" : value.replaceAll("[^a-zA-Z0-9-]", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "")
                .toLowerCase(Locale.ROOT);
        if (sanitized.isBlank()) {
            sanitized = "story";
        }
        return sanitized.substring(0, Math.min(sanitized.length(), 24));
    }

    private boolean repositoryMutationAllowed(Map<String, Object> payload) {
        return parseBoolean(payload.get("allowRepositoryMutation"))
                || parseBoolean(payload.get("allowRepositoryWrites"))
                || parseBoolean(payload.get("allowGitCommit"));
    }

    private boolean hasFailures(List<AgentResult> results) {
        return results.stream().anyMatch(result -> result.status() == AgentResult.Status.FAILURE);
    }

    private List<String> failures(List<AgentResult> results) {
        return results.stream()
                .filter(result -> result.status() == AgentResult.Status.FAILURE)
                .map(result -> result.agentName() + ": " + result.summary())
                .toList();
    }

    private List<AgentResult> concat(List<AgentResult> first, List<AgentResult> second) {
        return java.util.stream.Stream.concat(first.stream(), second.stream()).toList();
    }

    private boolean isDryRun(Map<String, Object> payload) {
        return parseBoolean(payload.get("dryRun"));
    }

    private boolean parseBoolean(Object value) {
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private String text(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim();
    }

    private record FileWritePlan(GeneratedFile file, String targetPath) {
    }
}
