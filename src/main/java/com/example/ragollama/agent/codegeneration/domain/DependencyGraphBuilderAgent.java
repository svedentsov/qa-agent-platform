package com.example.ragollama.agent.codegeneration.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.codegeneration.model.DependencyGraph;
import com.example.ragollama.agent.codegeneration.tools.MavenDependencyParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для построения графа зависимостей проекта.
 * Парсит pom.xml/build.gradle и строит граф зависимостей.
 */
@Slf4j
@Component
@Toolbox(name = "DependencyTools", description = "Инструменты для анализа зависимостей проекта.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.CODE_GENERATION, tags = {"dependencies", "maven", "gradle", "graph"})
@RequiredArgsConstructor
public class DependencyGraphBuilderAgent implements ToolAgent {

    public static final String BUILD_FILE_KEY = "buildFile";
    public static final String BUILD_FILE_PATH_KEY = "buildFilePath";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String INCLUDE_TRANSITIVE_KEY = "includeTransitive";
    public static final String SCOPE_KEY = "scope";

    private final MavenDependencyParser dependencyParser;

    @Override
    public String getName() {
        return "dependency-graph-builder";
    }

    @Override
    public String getDescription() {
        return "Парсит файл сборки (pom.xml/build.gradle) и строит граф зависимостей проекта.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(BUILD_FILE_KEY) || 
               context.payload().containsKey(BUILD_FILE_PATH_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String buildFile = (String) payload.get(BUILD_FILE_KEY);
        String buildFilePath = (String) payload.get(BUILD_FILE_PATH_KEY);
        String projectId = (String) payload.get(PROJECT_ID_KEY);
        Boolean includeTransitive = (Boolean) payload.getOrDefault(INCLUDE_TRANSITIVE_KEY, true);
        String scope = (String) payload.get(SCOPE_KEY);

        log.info("DependencyGraphBuilderAgent: построение графа зависимостей");

        return dependencyParser.parseDependencies(buildFile, buildFilePath, includeTransitive)
                .map(graph -> {
                    String summary = String.format("Граф зависимостей: %d прямых, %d транзитивных, %d конфликтов",
                            graph.getDirectDependencies().size(),
                            graph.getTransitiveDependencies().size(),
                            graph.getConflicts().size());

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "directCount", graph.getDirectDependencies().size(),
                                    "transitiveCount", graph.getTransitiveDependencies().size(),
                                    "directDependencies", graph.getDirectDependencies(),
                                    "transitiveDependencies", graph.getTransitiveDependencies(),
                                    "dependencyTree", graph.getDependencyTree(),
                                    "conflicts", graph.getConflicts(),
                                    "outdated", graph.getOutdatedDependencies(),
                                    "vulnerabilities", graph.getVulnerabilities()
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при построении графа зависимостей: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при построении графа зависимостей: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}