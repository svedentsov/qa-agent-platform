package com.svedentsov.qa.orchestration.architecture;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationPublicSurfaceBoundaryTest {

    private static final JavaParser JAVA_PARSER = new JavaParser(
            new ParserConfiguration().setLanguageLevel(
                    ParserConfiguration.LanguageLevel.JAVA_21));

    private static JsonNode surface;
    private static JsonNode ownership;
    private static List<PublicType> publicTypes;

    @BeforeAll
    static void loadReviewedSurface() throws IOException {
        ObjectMapper objectMapper = new ObjectMapper();
        surface = objectMapper.readTree(Path.of(
                "config/architecture/orchestration-public-surface.json"
        ).toFile());
        ownership = objectMapper.readTree(Path.of(
                surface.path("moduleOwnershipManifest").asText()
        ).toFile());
        publicTypes = scanPublicTypes(Path.of(surface.path("sourceRoot").asText()));
    }

    @Test
    void exportedApisHaveExactLogicalOwnersAndReviewedFingerprints() {
        assertThat(surface.path("schemaVersion").asInt()).isEqualTo(2);
        assertThat(ownership.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(surface.path("sourceRoot").asText())
                .isEqualTo(ownership.path("sourceRoot").asText());

        Set<String> moduleNames = fieldNames(ownership.path("modules"));
        JsonNode exports = surface.path("exportedApiOwners");
        assertThat(fieldNames(exports)).containsExactlyInAnyOrderElementsOf(moduleNames);

        for (String moduleName : moduleNames) {
            JsonNode module = ownership.path("modules").path(moduleName);
            JsonNode declared = exports.path(moduleName);
            String projectPath = module.path("projectPath").asText();
            List<PublicType> actual = publicTypes.stream()
                    .filter(type -> moduleName.equals(type.moduleOwner()))
                    .sorted()
                    .toList();

            assertThat(declared.path("projectPath").asText())
                    .as("project owner for %s", moduleName)
                    .isEqualTo(projectPath);
            assertThat(declared.path("teamOwner").asText()).isNotBlank();
            assertThat(declared.path("reviewReason").asText()).isNotBlank();
            assertThat(declared.path("publicTypeCount").asInt())
                    .as("public API count for %s", moduleName)
                    .isEqualTo(actual.size());
            assertThat(declared.path("publicTypeSha256").asText())
                    .as("exact public API fingerprint for %s", moduleName)
                    .isEqualTo(fingerprint(actual));
            assertThat(stringSet(declared.path("packages")))
                    .as("exported packages for %s", moduleName)
                    .containsExactlyInAnyOrderElementsOf(actual.stream()
                            .map(PublicType::packageName)
                            .collect(java.util.stream.Collectors.toSet()));
        }
    }

    @Test
    void j1PublicControllersCoordinatorPublisherAndNestedContractsAreReviewed() {
        assertThat(publicTypes.stream().map(PublicType::qualifiedName).toList())
                .contains(
                        "com.svedentsov.qa.orchestration.runtime.workspace."
                                + "J1WorkspaceJourneyExecutorConfiguration",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "PostgresRequirementTmsPublisher",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$ApprovalState",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$ApprovalDecision",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$RegistrationCommand",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$Registration",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$WaitCommand",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$WaitResult",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$DecisionCommand",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishPauseCoordinator$PauseView",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishApprovalController",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishApprovalController$ScopeRequest",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishApprovalController$RenewRequest",
                        "com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement."
                                + "RequirementPublishApprovalController$DecisionRequest"
                );
    }

    @Test
    void publicBinaryQualifiedNamesAreUnique() {
        assertThat(publicTypes)
                .extracting(PublicType::qualifiedName)
                .doesNotHaveDuplicates();
    }

    @Test
    void rootInternalPublicSurfaceHasSeparateExactBudgets() {
        List<PublicType> rootOwned = publicTypes.stream()
                .filter(type -> type.moduleOwner() == null)
                .filter(type -> type.packageName().startsWith("com.svedentsov.qa.orchestration"))
                .sorted()
                .toList();
        JsonNode groups = surface.path("internalPublicSurface");
        assertThat(fieldNames(groups)).containsExactlyInAnyOrder("root-runtime", "root-application");

        Map<String, List<PublicType>> actualByGroup = new LinkedHashMap<>();
        actualByGroup.put("root-runtime", selectGroup(rootOwned, groups.path("root-runtime")));
        actualByGroup.put("root-application", selectGroup(rootOwned, groups.path("root-application")));

        Set<String> grouped = new LinkedHashSet<>();
        for (Map.Entry<String, List<PublicType>> entry : actualByGroup.entrySet()) {
            String groupName = entry.getKey();
            List<PublicType> actual = entry.getValue();
            JsonNode declared = groups.path(groupName);
            assertThat(declared.path("projectPath").asText()).isEqualTo(":");
            assertThat(declared.path("teamOwner").asText()).isNotBlank();
            assertThat(actual.size())
                    .as("internal public budget for %s", groupName)
                    .isLessThanOrEqualTo(declared.path("maxPublicTypes").asInt());
            assertThat(declared.path("publicTypeCount").asInt())
                    .as("reviewed internal count for %s", groupName)
                    .isEqualTo(actual.size());
            assertThat(declared.path("publicTypeSha256").asText())
                    .as("exact internal fingerprint for %s", groupName)
                    .isEqualTo(fingerprint(actual));
            for (PublicType type : actual) {
                assertThat(grouped.add(type.qualifiedName()))
                        .as("public type belongs to one internal group: %s", type.qualifiedName())
                        .isTrue();
            }
        }

        assertThat(grouped)
                .containsExactlyInAnyOrderElementsOf(rootOwned.stream()
                        .map(PublicType::qualifiedName)
                        .toList());
        assertThat(surface.path("reviewedContext").path("currentOrchestrationPublicTypes").asInt())
                .isEqualTo((int) publicTypes.stream()
                        .filter(type -> type.packageName().startsWith("com.svedentsov.qa.orchestration"))
                        .count());
        assertThat(surface.path("reviewedContext").path("reason").asText()).isNotBlank();
        assertThat(surface.path("reviewedContext").path("changeRule").asText()).isNotBlank();
    }

    private static List<PublicType> scanPublicTypes(Path sourceRoot) throws IOException {
        List<PublicType> result = new ArrayList<>();
        try (var paths = Files.walk(sourceRoot)) {
            for (Path source : paths.filter(path -> path.toString().endsWith(".java")).toList()) {
                ParseResult<CompilationUnit> parsed = JAVA_PARSER.parse(source);
                CompilationUnit unit = parsed.getResult()
                        .filter(ignored -> parsed.isSuccessful())
                        .orElseThrow(() -> new IllegalStateException(
                                "Cannot parse Java source " + source + ": " + parsed.getProblems()));
                String packageName = unit.getPackageDeclaration()
                        .map(declaration -> declaration.getNameAsString())
                        .orElse("");
                if (!packageName.startsWith("com.svedentsov.qa.orchestration")
                        && !packageName.startsWith("com.svedentsov.qa.assistant.contract")) {
                    continue;
                }
                String relative = sourceRoot.relativize(source).toString().replace('\\', '/');
                String moduleOwner = logicalOwner(relative);
                unit.findAll(TypeDeclaration.class).stream()
                        .filter(OrchestrationPublicSurfaceBoundaryTest::isPublicApiType)
                        .map(type -> new PublicType(
                                qualifiedTypeName(packageName, type),
                                packageName,
                                relative,
                                moduleOwner
                        ))
                        .forEach(result::add);
            }
        }
        return List.copyOf(result);
    }

    private static boolean isPublicApiType(TypeDeclaration<?> type) {
        TypeDeclaration<?> current = type;
        while (true) {
            if (!isPublicDeclaration(current)) {
                return false;
            }
            Node parent = current.getParentNode().orElse(null);
            while (parent != null && !(parent instanceof TypeDeclaration<?>)) {
                parent = parent.getParentNode().orElse(null);
            }
            if (!(parent instanceof TypeDeclaration<?> enclosing)) {
                return true;
            }
            current = enclosing;
        }
    }

    private static boolean isPublicDeclaration(TypeDeclaration<?> type) {
        if (type.isPublic()) {
            return true;
        }
        Node parent = type.getParentNode().orElse(null);
        return (parent instanceof ClassOrInterfaceDeclaration declaration
                && declaration.isInterface())
                || parent instanceof AnnotationDeclaration;
    }

    private static String qualifiedTypeName(
            String packageName,
            TypeDeclaration<?> type
    ) {
        ArrayDeque<String> names = new ArrayDeque<>();
        Node current = type;
        while (current != null) {
            if (current instanceof TypeDeclaration<?> declaration) {
                names.addFirst(declaration.getNameAsString());
            }
            current = current.getParentNode().orElse(null);
        }
        return packageName + "." + String.join("$", names);
    }

    private static String logicalOwner(String relativePath) {
        List<String> owners = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> modules = ownership.path("modules").fields();
        while (modules.hasNext()) {
            Map.Entry<String, JsonNode> entry = modules.next();
            JsonNode module = entry.getValue();
            boolean included = stream(module.path("includes"))
                    .anyMatch(pattern -> globMatches(relativePath, pattern));
            boolean excluded = stream(module.path("excludes"))
                    .anyMatch(pattern -> globMatches(relativePath, pattern));
            if (included && !excluded) {
                owners.add(entry.getKey());
            }
        }
        if (owners.size() > 1) {
            throw new IllegalStateException("Several logical owners for " + relativePath + ": " + owners);
        }
        return owners.isEmpty() ? null : owners.getFirst();
    }

    private static List<PublicType> selectGroup(List<PublicType> rootOwned, JsonNode group) {
        String included = group.path("packagePrefix").asText();
        String excluded = group.path("excludedPackagePrefix").asText(null);
        return rootOwned.stream()
                .filter(type -> inPackage(type.packageName(), included))
                .filter(type -> excluded == null || !inPackage(type.packageName(), excluded))
                .sorted()
                .toList();
    }

    private static boolean inPackage(String packageName, String prefix) {
        return packageName.equals(prefix) || packageName.startsWith(prefix + ".");
    }

    private static boolean globMatches(String path, String glob) {
        StringBuilder regex = new StringBuilder("^");
        for (int index = 0; index < glob.length(); index++) {
            char current = glob.charAt(index);
            if (current == '*') {
                boolean doubleStar = index + 1 < glob.length() && glob.charAt(index + 1) == '*';
                regex.append(doubleStar ? ".*" : "[^/]*");
                if (doubleStar) {
                    index++;
                }
            } else if (current == '?') {
                regex.append("[^/]");
            } else {
                if ("\\.[]{}()+-^$|".indexOf(current) >= 0) {
                    regex.append('\\');
                }
                regex.append(current);
            }
        }
        return path.matches(regex.append('$').toString());
    }

    private static String fingerprint(List<PublicType> types) {
        String inventory = types.stream()
                .map(PublicType::qualifiedName)
                .sorted()
                .collect(java.util.stream.Collectors.joining("\n"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(inventory.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static Set<String> fieldNames(JsonNode node) {
        return StreamSupport.stream(
                        ((Iterable<String>) () -> node.fieldNames()).spliterator(),
                        false
                )
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> stringSet(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        node.forEach(value -> result.add(value.asText()));
        return result;
    }

    private static java.util.stream.Stream<String> stream(JsonNode node) {
        return StreamSupport.stream(node.spliterator(), false).map(JsonNode::asText);
    }

    private record PublicType(
            String qualifiedName,
            String packageName,
            String sourcePath,
            String moduleOwner
    ) implements Comparable<PublicType> {
        @Override
        public int compareTo(PublicType other) {
            return qualifiedName.compareTo(other.qualifiedName);
        }
    }
}
