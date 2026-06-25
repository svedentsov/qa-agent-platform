package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.shared.exception.ProcessingException;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class WorkflowGraphScheduler {

    public ComputableGraph schedule(ComputableGraph graph) {
        List<ComputableGraph.Node> nodes = graph == null || graph.nodes() == null ? List.of() : graph.nodes();
        if (nodes.isEmpty()) {
            return new ComputableGraph(List.of());
        }

        Map<String, ComputableGraph.Node> nodesById = indexNodes(nodes);
        List<ComputableGraph.Node> ordered = new ArrayList<>(nodes.size());
        Set<String> visiting = new LinkedHashSet<>();
        Set<String> visited = new LinkedHashSet<>();
        ArrayDeque<String> path = new ArrayDeque<>();

        for (String nodeId : nodesById.keySet()) {
            visit(nodeId, nodesById, visiting, visited, path, ordered);
        }

        return new ComputableGraph(ordered);
    }

    private Map<String, ComputableGraph.Node> indexNodes(List<ComputableGraph.Node> nodes) {
        Map<String, ComputableGraph.Node> nodesById = new LinkedHashMap<>();
        for (int i = 0; i < nodes.size(); i++) {
            ComputableGraph.Node node = nodes.get(i);
            if (node == null) {
                throw new ProcessingException("Workflow graph contains null step at index " + i + ".");
            }
            String nodeId = text(node.id());
            if (nodeId == null) {
                throw new ProcessingException("Workflow graph contains step with blank id at index " + i + ".");
            }
            if (nodesById.putIfAbsent(nodeId, node) != null) {
                throw new ProcessingException("Workflow graph contains duplicate step id '" + nodeId + "'.");
            }
        }
        return nodesById;
    }

    private void visit(
            String nodeId,
            Map<String, ComputableGraph.Node> nodesById,
            Set<String> visiting,
            Set<String> visited,
            ArrayDeque<String> path,
            List<ComputableGraph.Node> ordered
    ) {
        if (visited.contains(nodeId)) {
            return;
        }
        if (visiting.contains(nodeId)) {
            path.addLast(nodeId);
            throw new ProcessingException("Workflow dependency cycle detected: " + String.join(" -> ", path));
        }

        ComputableGraph.Node node = nodesById.get(nodeId);
        if (node == null) {
            throw new ProcessingException("Workflow graph references missing step '" + nodeId + "'.");
        }

        visiting.add(nodeId);
        path.addLast(nodeId);
        for (String rawDependency : dependencies(node)) {
            String dependency = text(rawDependency);
            if (dependency == null) {
                throw new ProcessingException("Workflow step '" + nodeId + "' contains blank dependency id.");
            }
            if (!nodesById.containsKey(dependency)) {
                throw new ProcessingException("Workflow step '" + nodeId + "' references missing dependency '" + dependency + "'.");
            }
            visit(dependency, nodesById, visiting, visited, path, ordered);
        }
        path.removeLast();
        visiting.remove(nodeId);
        visited.add(nodeId);
        ordered.add(node);
    }

    private List<String> dependencies(ComputableGraph.Node node) {
        return node.dependencies() == null ? List.of() : node.dependencies();
    }

    private String text(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
