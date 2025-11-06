package com.example.ragollama.dependency;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.knowledgegraph.domain.GraphStorageService;
import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * L3 Агент-Специалист, который анализирует `pom.xml` и строит
 * граф зависимостей проекта в Neo4j.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class DependencyGraphAgent implements ToolAgent {

    private final GraphStorageService graphStorageService;
    private final static Pattern DEP_PATTERN = Pattern.compile("([^:]+):([^:]+):([^:]+):([^:]+):([^:]+)");

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "dependency-graph-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Анализирует pom.xml, строит граф зависимостей проекта в Neo4j.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        // В реальной системе мы бы получали путь к файлу
        return context.payload().containsKey("project_path");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String projectPath = (String) context.payload().get("project_path");
        String projectNodeId = "project:" + new File(projectPath).getName();

        return Mono.fromCallable(() -> runMavenDependencyTree(projectPath))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(dependencyTreeOutput -> {
                    parseAndStoreGraph(dependencyTreeOutput, projectNodeId);
                    String summary = String.format("Граф зависимостей для проекта '%s' успешно построен/обновлен.", projectNodeId);
                    return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("projectNodeId", projectNodeId)));
                })
                .onErrorResume(e -> Mono.just(new AgentResult(getName(), AgentResult.Status.FAILURE, "Не удалось построить граф: " + e.getMessage(), Map.of())));
    }

    private String runMavenDependencyTree(String projectPath) throws IOException, InterruptedException {
        ProcessBuilder processBuilder = new ProcessBuilder("mvn", "dependency:tree", "-DoutputType=text");
        processBuilder.directory(new File(projectPath));
        Process process = processBuilder.start();

        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append(System.lineSeparator());
            }
        }

        int exitCode = process.waitFor();
        if (exitCode != 0) {
            log.error("Maven process exited with code: {}", exitCode);
            throw new IOException("Ошибка выполнения Maven. Убедитесь, что 'mvn' доступен в PATH.");
        }
        return output.toString();
    }

    private void parseAndStoreGraph(String tree, String projectNodeId) {
        GraphNode projectNode = new GraphNode(projectNodeId, "Project", Map.of("entityId", projectNodeId));
        graphStorageService.createNode(projectNode);

        Map<Integer, GraphNode> levelMap = new HashMap<>();
        levelMap.put(-1, projectNode);

        tree.lines()
                .filter(line -> line.contains(" - "))
                .forEach(line -> {
                    int level = (line.indexOf("- ") - line.indexOf("[INFO]")) / 3;
                    String depString = line.substring(line.indexOf("] ") + 2);

                    Matcher matcher = DEP_PATTERN.matcher(depString);
                    if (matcher.find()) {
                        String groupId = matcher.group(1);
                        String artifactId = matcher.group(2);
                        String version = matcher.group(4);
                        String nodeId = String.format("%s:%s:%s", groupId, artifactId, version);

                        Map<String, Object> props = Map.of(
                                "entityId", nodeId,
                                "groupId", groupId,
                                "artifactId", artifactId,
                                "version", version
                        );

                        GraphNode depNode = new GraphNode(nodeId, "Library", props);
                        graphStorageService.createNode(depNode);

                        GraphNode parentNode = levelMap.get(level - 1);
                        if (parentNode != null) {
                            graphStorageService.createRelationship(parentNode, depNode, "DEPENDS_ON");
                        }
                        levelMap.put(level, depNode);
                    }
                });
    }
}
