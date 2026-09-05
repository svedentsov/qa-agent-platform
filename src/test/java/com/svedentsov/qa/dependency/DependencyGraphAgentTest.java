package com.svedentsov.qa.dependency;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.agent.knowledgegraph.model.GraphNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DependencyGraphAgentTest {

    @Mock
    private GraphStorageService graphStorageService;

    @TempDir
    private Path tempDir;

    @Test
    void russianTextWithJsonProjectPathFallsBackToPomAndPersistsGraph() throws Exception {
        Path projectDir = tempDir.resolve("local-operator-dependency-fixture");
        Files.createDirectories(projectDir);
        Files.writeString(projectDir.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId>
                  <artifactId>local-operator-dependency-fixture</artifactId>
                  <version>1.0.0</version>
                  <properties>
                    <junit.version>5.10.2</junit.version>
                  </properties>
                  <dependencies>
                    <dependency>
                      <groupId>org.junit.jupiter</groupId>
                      <artifactId>junit-jupiter-api</artifactId>
                      <version>${junit.version}</version>
                      <scope>test</scope>
                    </dependency>
                    <dependency>
                      <groupId>io.projectreactor</groupId>
                      <artifactId>reactor-core</artifactId>
                      <version>3.6.6</version>
                    </dependency>
                  </dependencies>
                </project>
                """);

        when(graphStorageService.createNode(any(GraphNode.class))).thenReturn(Mono.empty());
        when(graphStorageService.createRelationship(any(GraphNode.class), any(GraphNode.class), eq("DEPENDS_ON")))
                .thenReturn(Mono.empty());

        DependencyGraphAgent agent = new MavenUnavailableDependencyGraphAgent(graphStorageService);
        String escapedPath = projectDir.toString().replace("\\", "\\\\");
        AgentContext context = new AgentContext(Map.of(
                "query",
                "Построй через dependency-graph реальный граф зависимостей. " +
                        "Параметры: {\"project_path\":\"" + escapedPath + "\",\"dryRun\":false}"
        ));

        AgentResult result = agent.execute(context).block();

        assertThat(agent.canHandle(context)).isTrue();
        assertThat(result).isNotNull();
        assertThat(result.status())
                .as(result.summary() + " " + result.details())
                .isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details())
                .containsEntry("persistenceSource", "pom-xml-fallback")
                .containsEntry("nodesPersisted", 3)
                .containsEntry("relationshipsPersisted", 2);

        ArgumentCaptor<GraphNode> nodes = ArgumentCaptor.forClass(GraphNode.class);
        verify(graphStorageService, times(3)).createNode(nodes.capture());
        assertThat(nodes.getAllValues())
                .extracting(GraphNode::entityId)
                .contains(
                        "project:" + projectDir.getFileName(),
                        "org.junit.jupiter:junit-jupiter-api:5.10.2",
                        "io.projectreactor:reactor-core:3.6.6"
                );
        verify(graphStorageService, times(2)).createRelationship(any(GraphNode.class), any(GraphNode.class), eq("DEPENDS_ON"));
    }

    @Test
    void directAgentMentionWithoutProjectPathReturnsActionableFailure() {
        DependencyGraphAgent agent = new MavenUnavailableDependencyGraphAgent(graphStorageService);
        AgentContext context = new AgentContext(Map.of(
                "query",
                "Построй dependency-graph, но путь проекта я не указал."
        ));

        AgentResult result = agent.execute(context).block();

        assertThat(agent.canHandle(context)).isTrue();
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details()).containsEntry("requiredParameter", "project_path");
        verifyNoInteractions(graphStorageService);
    }

    @Test
    void fallbackPersistenceWaitsForNodesBeforeRelationships() throws Exception {
        Path projectDir = tempDir.resolve("local-operator-order-fixture");
        Files.createDirectories(projectDir);
        Files.writeString(projectDir.resolve("pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId>
                  <artifactId>local-operator-order-fixture</artifactId>
                  <version>1.0.0</version>
                  <dependencies>
                    <dependency>
                      <groupId>org.slf4j</groupId>
                      <artifactId>slf4j-api</artifactId>
                      <version>2.0.13</version>
                    </dependency>
                  </dependencies>
                </project>
                """);

        RecordingGraphStorageService storage = new RecordingGraphStorageService();
        DependencyGraphAgent agent = new MavenUnavailableDependencyGraphAgent(storage);

        AgentResult result = agent.execute(new AgentContext(Map.of("project_path", projectDir.toString()))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(storage.relationships).containsExactly("project:" + projectDir.getFileName() + "->org.slf4j:slf4j-api:2.0.13");
        assertThat(storage.orderViolations).isEmpty();
    }

    private static class MavenUnavailableDependencyGraphAgent extends DependencyGraphAgent {
        private MavenUnavailableDependencyGraphAgent(GraphStorageService graphStorageService) {
            super(graphStorageService);
        }

        @Override
        protected String runMavenDependencyTree(String projectPath) throws IOException {
            throw new IOException("mvn missing");
        }
    }

    private static class RecordingGraphStorageService extends GraphStorageService {
        private final Set<String> createdNodes = ConcurrentHashMap.newKeySet();
        private final List<String> relationships = new CopyOnWriteArrayList<>();
        private final List<String> orderViolations = new CopyOnWriteArrayList<>();

        private RecordingGraphStorageService() {
            super(null, null);
        }

        @Override
        public Mono<Void> createNode(GraphNode node) {
            return Mono.delay(Duration.ofMillis(10))
                    .doOnNext(ignored -> createdNodes.add(node.entityId()))
                    .then();
        }

        @Override
        public Mono<Void> createRelationship(GraphNode source, GraphNode target, String relationshipType) {
            return Mono.fromRunnable(() -> {
                String sourceId = source.entityId();
                String targetId = target.entityId();
                if (!createdNodes.contains(sourceId) || !createdNodes.contains(targetId)) {
                    orderViolations.add(sourceId + "->" + targetId);
                }
                relationships.add(sourceId + "->" + targetId);
            });
        }
    }
}
