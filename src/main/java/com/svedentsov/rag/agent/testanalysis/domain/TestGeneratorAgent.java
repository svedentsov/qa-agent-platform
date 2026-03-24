package com.svedentsov.rag.agent.testanalysis.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.agent.git.tools.GitApiClient;
import com.svedentsov.rag.agent.knowledgegraph.model.CodeAnalysisResult;
import com.svedentsov.rag.agent.testanalysis.model.GeneratedTestFile;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class TestGeneratorAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует JUnit 5/Mockito тесты для измененных публичных методов в Java-классе.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("codeAnalysis") && context.payload().containsKey("ref");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        CodeAnalysisResult codeAnalysis = (CodeAnalysisResult) context.payload().get("codeAnalysis");
        String ref = (String) context.payload().get("ref");
        String filePath = codeAnalysis.filePath();

        return gitApiClient.getFileContent(filePath, ref)
                .flatMapMany(fullCode -> Flux.fromIterable(codeAnalysis.methods())
                        .flatMap(method -> generateTestForMethod(fullCode, method.methodName()))
                )
                .collectList()
                .map(generatedTests -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Генерация тестов завершена. Создано " + generatedTests.size() + " файлов.",
                        Map.of("generatedTestFiles", generatedTests)
                ));
    }

    private Mono<GeneratedTestFile> generateTestForMethod(String fullClassCode, String methodName) {
        return promptService.renderAsync("testGeneratorPrompt", Map.of(
                        "classCode", fullClassCode,
                        "methodName", methodName
                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                .map(tuple -> {
                    String generatedCode = tuple.getT1();
                    String className = fullClassCode.substring(fullClassCode.indexOf("class ") + 6, fullClassCode.indexOf("{")).trim();
                    String testFileName = className + "Test.java";
                    return new GeneratedTestFile(testFileName, generatedCode);
                });
    }
}
