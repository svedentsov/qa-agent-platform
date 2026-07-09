package com.svedentsov.qa.dependency;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"dependency", "graph", "maven", "neo4j"})
@RequiredArgsConstructor
public class DependencyGraphAgent implements ToolAgent {

    private static final Pattern DEP_PATTERN = Pattern.compile("([\\w.\\-]+):([\\w.\\-]+):([^:\\s]+):([^:\\s]+)(?::([^\\s]+))?");
    private static final Pattern QUOTED_PROJECT_PATH_PATTERN = Pattern.compile("\"project_path\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern ASSIGNMENT_PROJECT_PATH_PATTERN = Pattern.compile("project_path\\s*[:=]\\s*([^\\s,}\\n]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DRY_RUN_PATTERN = Pattern.compile("\"dryRun\"\\s*:\\s*(true|false)|dryRun\\s*[:=]\\s*(true|false)", Pattern.CASE_INSENSITIVE);
    private static final List<String> TEXT_KEYS = List.of("query", "task", "userQuery", "question", "prompt", "text", "input");

    private final GraphStorageService graphStorageService;

    @Override
    public String getName() {
        return "dependency-graph";
    }

    @Override
    public String getDescription() {
        return "Анализирует pom.xml, строит граф зависимостей проекта в Neo4j.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        String text = collectText(context.payload()).toLowerCase();
        return resolveProjectPath(context.payload()).isPresent()
                || text.contains("dependency-graph")
                || text.contains("граф зависим");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Optional<String> resolvedPath = resolveProjectPath(context.payload());
        if (resolvedPath.isEmpty()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Не указан обязательный параметр project_path для построения графа зависимостей.",
                    Map.of("requiredParameter", "project_path")
            ));
        }

        String projectPath = resolvedPath.get();
        String projectNodeId = "project:" + new File(projectPath).getName();
        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: Maven dependency tree and graph persistence skipped.",
                    Map.of(
                            "projectNodeId", projectNodeId,
                            "projectPath", projectPath,
                            "wouldRunMaven", true,
                            "wouldPersistGraph", true,
                            "dryRun", true
                    )
            ));
        }

        return Mono.fromCallable(() -> resolveDependencyTree(projectPath))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(source -> parseAndStoreGraph(source.tree(), projectNodeId)
                        .map(summary -> new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                String.format("Граф зависимостей для проекта '%s' успешно построен/обновлен.", projectNodeId),
                                Map.of(
                                        "projectNodeId", projectNodeId,
                                        "projectPath", projectPath,
                                        "persistenceSource", source.source(),
                                        "nodesPersisted", summary.nodesPersisted(),
                                        "relationshipsPersisted", summary.relationshipsPersisted()
                                )
                        )))
                .onErrorResume(e -> Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.FAILURE,
                        "Не удалось построить граф: " + e.getMessage(),
                        Map.of()
                )));
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value != null) {
            return Boolean.parseBoolean(String.valueOf(value));
        }

        Matcher matcher = DRY_RUN_PATTERN.matcher(collectText(payload));
        if (matcher.find()) {
            String parsed = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            return Boolean.parseBoolean(parsed);
        }
        return false;
    }

    protected String runMavenDependencyTree(String projectPath) throws IOException, InterruptedException {
        ProcessBuilder processBuilder = new ProcessBuilder("mvn", "dependency:tree", "-DoutputType=text");
        processBuilder.directory(new File(projectPath));
        processBuilder.redirectErrorStream(true);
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

    private DependencyTreeSource resolveDependencyTree(String projectPath) throws Exception {
        try {
            return new DependencyTreeSource(runMavenDependencyTree(projectPath), "maven-dependency-tree");
        } catch (IOException e) {
            log.warn("Maven dependency tree is unavailable for '{}'. Falling back to direct pom.xml parsing.", projectPath, e);
            return new DependencyTreeSource(readPomDependencyTree(projectPath), "pom-xml-fallback");
        }
    }

    private String readPomDependencyTree(String projectPath) throws Exception {
        File pomFile = new File(projectPath, "pom.xml");
        if (!pomFile.isFile()) {
            throw new IOException("В каталоге проекта не найден pom.xml, а Maven CLI недоступен.");
        }

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        setXmlAttributeIfSupported(factory, XMLConstants.ACCESS_EXTERNAL_DTD, "");
        setXmlAttributeIfSupported(factory, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");

        Element root = factory.newDocumentBuilder().parse(pomFile).getDocumentElement();
        Map<String, String> properties = readPomProperties(root);

        StringBuilder tree = new StringBuilder();
        tree.append("[INFO] ")
                .append(readText(root, "groupId").orElse("local"))
                .append(":")
                .append(readText(root, "artifactId").orElse(new File(projectPath).getName()))
                .append(":jar:")
                .append(readText(root, "version").orElse("local"))
                .append(System.lineSeparator());

        var dependencies = root.getElementsByTagName("dependency");
        for (int i = 0; i < dependencies.getLength(); i++) {
            Node node = dependencies.item(i);
            if (!(node instanceof Element dependency) || !isDirectProjectDependency(dependency)) {
                continue;
            }

            Optional<String> groupId = readText(dependency, "groupId");
            Optional<String> artifactId = readText(dependency, "artifactId");
            if (groupId.isEmpty() || artifactId.isEmpty()) {
                continue;
            }

            String version = resolveProperty(readText(dependency, "version").orElse("unspecified"), properties);
            String type = readText(dependency, "type").orElse("jar");
            String scope = readText(dependency, "scope").orElse("compile");
            tree.append("[INFO] +- ")
                    .append(resolveProperty(groupId.get(), properties))
                    .append(":")
                    .append(resolveProperty(artifactId.get(), properties))
                    .append(":")
                    .append(type)
                    .append(":")
                    .append(version)
                    .append(":")
                    .append(scope)
                    .append(System.lineSeparator());
        }

        return tree.toString();
    }

    private Mono<PersistenceSummary> parseAndStoreGraph(String tree, String projectNodeId) {
        GraphNode projectNode = new GraphNode(projectNodeId, "Project", Map.of("entityId", projectNodeId));
        List<Mono<Void>> writes = new ArrayList<>();
        writes.add(graphStorageService.createNode(projectNode));

        Map<Integer, GraphNode> levelMap = new HashMap<>();
        levelMap.put(-1, projectNode);
        Counter nodes = new Counter(1);
        Counter relationships = new Counter(0);

        tree.lines().forEach(line -> {
            Optional<ParsedDependency> parsed = parseDependencyLine(line);
            if (parsed.isEmpty()) {
                return;
            }

            ParsedDependency dependency = parsed.get();
            String nodeId = String.format("%s:%s:%s", dependency.groupId(), dependency.artifactId(), dependency.version());
            Map<String, Object> props = Map.of(
                    "entityId", nodeId,
                    "groupId", dependency.groupId(),
                    "artifactId", dependency.artifactId(),
                    "version", dependency.version()
            );

            GraphNode depNode = new GraphNode(nodeId, "Library", props);
            writes.add(graphStorageService.createNode(depNode));
            nodes.increment();

            GraphNode parentNode = levelMap.get(dependency.level() - 1);
            if (parentNode != null) {
                writes.add(graphStorageService.createRelationship(parentNode, depNode, "DEPENDS_ON"));
                relationships.increment();
            }
            levelMap.put(dependency.level(), depNode);
        });

        return Flux.concat(writes).then(Mono.just(new PersistenceSummary(nodes.value(), relationships.value())));
    }

    private Optional<ParsedDependency> parseDependencyLine(String line) {
        String withoutInfo = line.replaceFirst("^\\[INFO]\\s*", "");
        Matcher matcher = DEP_PATTERN.matcher(withoutInfo);
        if (!matcher.find()) {
            return Optional.empty();
        }

        String prefix = withoutInfo.substring(0, matcher.start());
        if (!prefix.contains("+-") && !prefix.contains("\\-")) {
            return Optional.empty();
        }

        return Optional.of(new ParsedDependency(
                dependencyLevel(prefix),
                matcher.group(1),
                matcher.group(2),
                matcher.group(4)
        ));
    }

    private int dependencyLevel(String prefix) {
        int treeMarker = Math.max(prefix.lastIndexOf("+-"), prefix.lastIndexOf("\\-"));
        String indent = treeMarker >= 0 ? prefix.substring(0, treeMarker) : prefix;
        return Math.max(0, indent.length() / 3);
    }

    private Optional<String> resolveProjectPath(Map<String, Object> payload) {
        Object direct = payload.get("project_path");
        if (direct instanceof String path && !path.isBlank()) {
            return Optional.of(path.trim());
        }

        String text = collectText(payload);
        Matcher quoted = QUOTED_PROJECT_PATH_PATTERN.matcher(text);
        if (quoted.find()) {
            return Optional.of(unescapeJsonString(quoted.group(1)).trim()).filter(value -> !value.isBlank());
        }

        Matcher assignment = ASSIGNMENT_PROJECT_PATH_PATTERN.matcher(text);
        if (assignment.find()) {
            return Optional.of(assignment.group(1).trim()).filter(value -> !value.isBlank());
        }

        return Optional.empty();
    }

    private String collectText(Map<String, Object> payload) {
        StringBuilder builder = new StringBuilder();
        TEXT_KEYS.forEach(key -> appendText(builder, payload.get(key)));
        payload.values().forEach(value -> appendText(builder, value));
        return builder.toString();
    }

    private void appendText(StringBuilder builder, Object value) {
        if (value instanceof String text && !text.isBlank()) {
            builder.append(' ').append(text);
        } else if (value instanceof Map<?, ?> map) {
            map.values().forEach(nested -> appendText(builder, nested));
        } else if (value instanceof Iterable<?> iterable) {
            iterable.forEach(nested -> appendText(builder, nested));
        }
    }

    private String unescapeJsonString(String value) {
        return value.replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\/", "/");
    }

    private Map<String, String> readPomProperties(Element root) {
        Map<String, String> properties = new HashMap<>();
        readText(root, "groupId").ifPresent(value -> properties.put("project.groupId", value));
        readText(root, "artifactId").ifPresent(value -> properties.put("project.artifactId", value));
        readText(root, "version").ifPresent(value -> properties.put("project.version", value));

        var propertyNodes = root.getElementsByTagName("properties");
        for (int i = 0; i < propertyNodes.getLength(); i++) {
            if (propertyNodes.item(i) instanceof Element propertiesElement && propertiesElement.getParentNode() == root) {
                var children = propertiesElement.getChildNodes();
                for (int j = 0; j < children.getLength(); j++) {
                    if (children.item(j) instanceof Element property) {
                        properties.put(property.getTagName(), property.getTextContent().trim());
                    }
                }
            }
        }

        return properties;
    }

    private void setXmlAttributeIfSupported(DocumentBuilderFactory factory, String attribute, String value) {
        try {
            factory.setAttribute(attribute, value);
        } catch (IllegalArgumentException e) {
            log.debug("XML parser does not support attribute '{}'.", attribute);
        }
    }

    private Optional<String> readText(Element parent, String tagName) {
        var nodes = parent.getElementsByTagName(tagName);
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getParentNode() == parent) {
                String text = node.getTextContent() == null ? "" : node.getTextContent().trim();
                if (!text.isBlank()) {
                    return Optional.of(text);
                }
            }
        }
        return Optional.empty();
    }

    private boolean isDirectProjectDependency(Element dependency) {
        Node parent = dependency.getParentNode();
        Node grandParent = parent == null ? null : parent.getParentNode();
        return parent instanceof Element parentElement
                && "dependencies".equals(parentElement.getTagName())
                && grandParent instanceof Element grandParentElement
                && "project".equals(grandParentElement.getTagName());
    }

    private String resolveProperty(String value, Map<String, String> properties) {
        if (value == null) {
            return "unspecified";
        }

        Matcher matcher = Pattern.compile("^\\$\\{(.+)}$").matcher(value.trim());
        if (matcher.matches()) {
            return properties.getOrDefault(matcher.group(1), value.trim());
        }
        return value.trim();
    }

    private record DependencyTreeSource(String tree, String source) {
    }

    private record ParsedDependency(int level, String groupId, String artifactId, String version) {
    }

    private record PersistenceSummary(int nodesPersisted, int relationshipsPersisted) {
    }

    private static final class Counter {
        private int value;

        private Counter(int value) {
            this.value = value;
        }

        private void increment() {
            this.value++;
        }

        private int value() {
            return value;
        }
    }
}
