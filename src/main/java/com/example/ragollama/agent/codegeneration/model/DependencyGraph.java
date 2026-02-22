package com.example.ragollama.agent.codegeneration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Модель графа зависимостей проекта.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DependencyGraph {
    
    private List<Dependency> directDependencies;
    private List<Dependency> transitiveDependencies;
    private Map<String, List<Dependency>> dependencyTree;
    private List<DependencyConflict> conflicts;
    private List<OutdatedDependency> outdatedDependencies;
    private List<VulnerabilityInfo> vulnerabilities;
    private int totalCount;
    private long sizeBytes;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Dependency {
        private String groupId;
        private String artifactId;
        private String version;
        private String scope;
        private String type;
        private List<Dependency> dependencies;
        private boolean isDirect;
        private String license;
        private long sizeBytes;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DependencyConflict {
        private String groupId;
        private String artifactId;
        private String resolvedVersion;
        private String requestedVersion;
        private List<String> paths;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OutdatedDependency {
        private String groupId;
        private String artifactId;
        private String currentVersion;
        private String latestVersion;
        private String latestStableVersion;
        private boolean isMajorUpdate;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VulnerabilityInfo {
        private String cveId;
        private String groupId;
        private String artifactId;
        private String version;
        private String severity;
        private String description;
        private String fixedInVersion;
        private String recommendation;
    }
}