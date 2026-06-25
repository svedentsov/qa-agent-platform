package com.svedentsov.qa.agent.testanalysis.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.knowledgegraph.model.CodeAnalysisResult;
import com.svedentsov.qa.agent.testanalysis.model.GeneratedTestFile;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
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
        CodeAnalysisResult codeAnalysis = toCodeAnalysisResult(context.payload().get("codeAnalysis"));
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

    private CodeAnalysisResult toCodeAnalysisResult(Object value) {
        if (value instanceof CodeAnalysisResult result) {
            return result;
        }
        return objectMapper.convertValue(value, CodeAnalysisResult.class);
    }
}
