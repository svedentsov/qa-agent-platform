package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.scaffolding.dto.CompilationResult;
import com.svedentsov.qa.scaffolding.dto.GitCommitResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AutonomousDeveloperAgentTest {

    @Mock
    private ObjectProvider<AgentPipelineExecutionService> provider;

    @Mock
    private AgentPipelineExecutionService pipelineExecutionService;

    private AutonomousDeveloperAgent agent;

    @BeforeEach
    void setUp() {
        when(provider.getObject()).thenReturn(pipelineExecutionService);
        agent = new AutonomousDeveloperAgent(provider, new ObjectMapper().findAndRegisterModules());
    }

    @Test
    void nonDryRunUsesSandboxFilesCompilerAndLocalOutboxCommit() {
        when(pipelineExecutionService.runSingleAgent(eq("file-system"), any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult("file-system", AgentResult.Status.SUCCESS,
                        "File written", Map.of("path", "sandbox/file.txt"))));
        when(pipelineExecutionService.runSingleAgent(eq("compiler"), any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult("compiler", AgentResult.Status.SUCCESS,
                        "Build passed", Map.of("compilationResult", new CompilationResult(true, "ok")))));
        when(pipelineExecutionService.runSingleAgent(eq("git-commit"), any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult("git-commit", AgentResult.Status.SUCCESS,
                        "Commit recorded", Map.of(
                                "source", "local-outbox",
                                "gitCommitResult", new GitCommitResult("feature/autogen-story", "local-git-123", List.of("sandbox/file.txt"))
                        ))));

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "dryRun", false,
                "user_story", "Русский ретест автономного разработчика",
                "generated_files", List.of(Map.of(
                        "filePath", "src/main/java/com/example/UnsafeWrite.java",
                        "content", "class UnsafeWrite {}"
                ))
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("mode=local-sandbox")
                .contains("commitSource=local-outbox");

        ArgumentCaptor<AgentContext> fileContext = ArgumentCaptor.forClass(AgentContext.class);
        verify(pipelineExecutionService).runSingleAgent(eq("file-system"), fileContext.capture());
        assertThat(fileContext.getValue().payload())
                .containsEntry("operation", "write")
                .containsKey("content");
        assertThat((String) fileContext.getValue().payload().get("path"))
                .startsWith("build/autonomous-developer-workspaces/")
                .contains("src/main/java/com/example/UnsafeWrite.java");

        ArgumentCaptor<AgentContext> commitContext = ArgumentCaptor.forClass(AgentContext.class);
        verify(pipelineExecutionService).runSingleAgent(eq("git-commit"), commitContext.capture());
        assertThat(commitContext.getValue().payload())
                .containsEntry("localOutbox", true)
                .containsKey("file_paths");
    }
}
