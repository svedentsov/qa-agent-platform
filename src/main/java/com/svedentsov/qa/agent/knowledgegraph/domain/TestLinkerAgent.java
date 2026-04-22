package com.svedentsov.qa.agent.knowledgegraph.domain;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.KNOWLEDGE,
        tags = {"traceability", "test-linking", "knowledge-graph"},
        promptTemplateName = "traceability-analysis"
)
@RequiredArgsConstructor
public class TestLinkerAgent implements ToolAgent {

    private final GraphStorageService graphStorageService;
    private final GitApiClient gitApiClient;
    private final JavaParser javaParser = new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));


    @Override
    public String getName() {
        return "test-linker";
    }

    @Override
    public String getDescription() {
        return "Связывает тестовые классы с классами производственного кода на основе анализа импортов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("filePath") &&
                ((String) context.payload().get("filePath")).contains("src/test/java");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String testFilePath = (String) context.payload().get("filePath");
        String ref = (String) context.payload().get("ref");

        return gitApiClient.getFileContent(testFilePath, ref)
                .map(content -> {
                    GraphNode testNode = new GraphNode(testFilePath, "TestCase", Map.of("path", testFilePath));
                    graphStorageService.createNode(testNode);

                    javaParser.parse(content).getResult().ifPresent(cu -> {
                        cu.getImports().forEach(imp -> {
                            String importedClass = imp.getNameAsString();
                            if (importedClass.startsWith("com.svedentsov.qa") && !importedClass.contains(".qaagent.")) {
                                String sourceFilePath = "src/main/java/" + importedClass.replace('.', '/') + ".java";
                                GraphNode sourceNode = new GraphNode(sourceFilePath, "CodeFile", Map.of("path", sourceFilePath));
                                graphStorageService.createNode(sourceNode);
                                graphStorageService.createRelationship(testNode, sourceNode, "TESTS");
                            }
                        });
                    });
                    String summary = "Анализ связей для теста " + testFilePath + " завершен.";
                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of());
                })
                .subscribeOn(Schedulers.boundedElastic());
    }
}
