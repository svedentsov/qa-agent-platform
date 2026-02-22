package com.example.ragollama.agent.codegeneration.tools;

import com.example.ragollama.agent.codegeneration.model.DependencyGraph;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Парсер зависимостей Maven/Gradle.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MavenDependencyParser {

    private static final Pattern DEPENDENCY_PATTERN = Pattern.compile(
            "<dependency>\\s*<groupId>([^<]+)</groupId>\\s*<artifactId>([^<]+)</artifactId>\\s*(?:<version>([^<]*)</version>)?\\s*(?:<scope>([^<]*)</scope>)?",
            Pattern.DOTALL);

    private static final Pattern GRADLE_DEPENDENCY_PATTERN = Pattern.compile(
            "(?:implementation|api|compileOnly|runtimeOnly|testImplementation)\\s*['\"]([^:]+):([^:]+):([^'\"]+)['\"]");

    /**
     * Парсит зависимости из файла сборки.
     */
    public Mono<DependencyGraph> parseDependencies(String buildFileContent, String buildFilePath, boolean includeTransitive) {
        log.debug("Парсинг зависимостей из файла: {}", buildFilePath);

        return Mono.fromCallable(() -> {
            if (buildFileContent == null || buildFileContent.isEmpty()) {
                return generateDemoGraph();
            }

            if (buildFilePath != null && buildFilePath.endsWith(".gradle")) {
                return parseGradleDependencies(buildFileContent);
            }
            return parseMavenDependencies(buildFileContent);
        });
    }

    private DependencyGraph parseMavenDependencies(String content) {
        List<DependencyGraph.Dependency> direct = new ArrayList<>();
        Map<String, List<DependencyGraph.Dependency>> tree = new HashMap<>();

        Matcher matcher = DEPENDENCY_PATTERN.matcher(content);
        while (matcher.find()) {
            String groupId = matcher.group(1);
            String artifactId = matcher.group(2);
            String version = matcher.group(3);
            String scope = matcher.group(4) != null ? matcher.group(4) : "compile";

            DependencyGraph.Dependency dep = DependencyGraph.Dependency.builder()
                    .groupId(groupId)
                    .artifactId(artifactId)
                    .version(version != null ? version : "managed")
                    .scope(scope)
                    .type("jar")
                    .isDirect(true)
                    .build();

            direct.add(dep);
            tree.put(groupId + ":" + artifactId, Collections.emptyList());
        }

        return DependencyGraph.builder()
                .directDependencies(direct)
                .transitiveDependencies(Collections.emptyList())
                .dependencyTree(tree)
                .conflicts(Collections.emptyList())
                .outdatedDependencies(Collections.emptyList())
                .vulnerabilities(Collections.emptyList())
                .totalCount(direct.size())
                .build();
    }

    private DependencyGraph parseGradleDependencies(String content) {
        List<DependencyGraph.Dependency> direct = new ArrayList<>();
        Map<String, List<DependencyGraph.Dependency>> tree = new HashMap<>();

        Matcher matcher = GRADLE_DEPENDENCY_PATTERN.matcher(content);
        while (matcher.find()) {
            String groupId = matcher.group(1);
            String artifactId = matcher.group(2);
            String version = matcher.group(3);

            DependencyGraph.Dependency dep = DependencyGraph.Dependency.builder()
                    .groupId(groupId)
                    .artifactId(artifactId)
                    .version(version)
                    .scope("compile")
                    .type("jar")
                    .isDirect(true)
                    .build();

            direct.add(dep);
            tree.put(groupId + ":" + artifactId, Collections.emptyList());
        }

        return DependencyGraph.builder()
                .directDependencies(direct)
                .transitiveDependencies(Collections.emptyList())
                .dependencyTree(tree)
                .conflicts(Collections.emptyList())
                .outdatedDependencies(Collections.emptyList())
                .vulnerabilities(Collections.emptyList())
                .totalCount(direct.size())
                .build();
    }

    private DependencyGraph generateDemoGraph() {
        List<DependencyGraph.Dependency> direct = Arrays.asList(
                DependencyGraph.Dependency.builder()
                        .groupId("org.springframework.boot")
                        .artifactId("spring-boot-starter-web")
                        .version("3.2.0")
                        .scope("compile")
                        .isDirect(true)
                        .build(),
                DependencyGraph.Dependency.builder()
                        .groupId("org.springframework.boot")
                        .artifactId("spring-boot-starter-data-r2dbc")
                        .version("3.2.0")
                        .scope("compile")
                        .isDirect(true)
                        .build(),
                DependencyGraph.Dependency.builder()
                        .groupId("org.postgresql")
                        .artifactId("r2dbc-postgresql")
                        .version("1.0.4.RELEASE")
                        .scope("runtime")
                        .isDirect(true)
                        .build(),
                DependencyGraph.Dependency.builder()
                        .groupId("org.projectlombok")
                        .artifactId("lombok")
                        .version("1.18.30")
                        .scope("compile")
                        .isDirect(true)
                        .build()
        );

        List<DependencyGraph.Dependency> transitive = Arrays.asList(
                DependencyGraph.Dependency.builder()
                        .groupId("org.springframework")
                        .artifactId("spring-web")
                        .version("6.1.0")
                        .scope("compile")
                        .isDirect(false)
                        .build(),
                DependencyGraph.Dependency.builder()
                        .groupId("io.r2dbc")
                        .artifactId("r2dbc-spi")
                        .version("1.0.0.RELEASE")
                        .scope("compile")
                        .isDirect(false)
                        .build()
        );

        List<DependencyGraph.OutdatedDependency> outdated = Arrays.asList(
                DependencyGraph.OutdatedDependency.builder()
                        .groupId("org.projectlombok")
                        .artifactId("lombok")
                        .currentVersion("1.18.30")
                        .latestVersion("1.18.32")
                        .latestStableVersion("1.18.32")
                        .isMajorUpdate(false)
                        .build()
        );

        List<DependencyGraph.VulnerabilityInfo> vulnerabilities = Arrays.asList(
                DependencyGraph.VulnerabilityInfo.builder()
                        .cveId("CVE-2024-1234")
                        .groupId("com.example")
                        .artifactId("vulnerable-lib")
                        .version("1.0.0")
                        .severity("HIGH")
                        .description("Remote code execution vulnerability")
                        .fixedInVersion("1.1.0")
                        .recommendation("Upgrade to version 1.1.0 or later")
                        .build()
        );

        return DependencyGraph.builder()
                .directDependencies(direct)
                .transitiveDependencies(transitive)
                .dependencyTree(new HashMap<>())
                .conflicts(Collections.emptyList())
                .outdatedDependencies(outdated)
                .vulnerabilities(vulnerabilities)
                .totalCount(direct.size() + transitive.size())
                .build();
    }
}