package com.svedentsov.qa.agent.knowledgegraph.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.knowledgegraph.model.CodeAnalysisResult;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import com.svedentsov.qa.agent.knowledgegraph.model.MethodDetails;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class CodeGraphBuilderAgent implements ToolAgent {

    private final GraphStorageService graphStorageService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "code-graph-builder";
    }

    @Override
    public String getDescription() {
        return "Обновляет граф знаний узлами и связями на основе анализа кода (файлы, методы, коммиты).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("codeAnalysis");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
                    CodeAnalysisResult analysisResult = toCodeAnalysisResult(context.payload().get("codeAnalysis"));
                    String filePath = analysisResult.filePath();

                    if (Boolean.TRUE.equals(context.payload().get("dryRun"))) {
                        int methodCount = analysisResult.methods() != null ? analysisResult.methods().size() : 0;
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Dry run completed. Code graph update was prepared but not persisted.",
                                Map.of(
                                        "dryRun", true,
                                        "filePath", filePath,
                                        "methodsProcessed", methodCount
                                )
                        );
                    }

                    GraphNode fileNode = new GraphNode(filePath, "CodeFile", Map.of("path", filePath));
                    graphStorageService.createNode(fileNode);

                    int methodsProcessed = 0;
                    for (MethodDetails method : analysisResult.methods()) {
                        String methodId = filePath + "#" + method.methodName();
                        GraphNode methodNode = new GraphNode(methodId, "Method", Map.of("name", method.methodName(), "startLine", method.startLine()));
                        graphStorageService.createNode(methodNode);
                        graphStorageService.createRelationship(fileNode, methodNode, "CONTAINS");

                        if (method.lastCommitInfo() != null) {
                            var commitInfo = method.lastCommitInfo();
                            GraphNode commitNode = new GraphNode(commitInfo.commitHash(), "Commit", Map.of(
                                    "message", commitInfo.commitMessage(),
                                    "author", commitInfo.authorName(),
                                    "timestamp", commitInfo.commitTime().toString()
                            ));
                            graphStorageService.createNode(commitNode);
                            graphStorageService.createRelationship(commitNode, methodNode, "MODIFIES");
                        }
                        methodsProcessed++;
                    }

                    String summary = String.format("Граф знаний обновлен для файла %s. Обработано %d методов.", filePath, methodsProcessed);
                    log.info(summary);
                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of());
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    private CodeAnalysisResult toCodeAnalysisResult(Object rawAnalysis) {
        if (rawAnalysis instanceof CodeAnalysisResult analysisResult) {
            return analysisResult;
        }
        return objectMapper.convertValue(rawAnalysis, CodeAnalysisResult.class);
    }
}
