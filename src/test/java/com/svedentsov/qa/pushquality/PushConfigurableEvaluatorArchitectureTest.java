package com.svedentsov.qa.pushquality;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the production configurable-evaluator path after retirement of the
 * transitional fixed-five inventory. The assertions intentionally cover the
 * stored-version boundary, ordered execution and metadata-driven UI rather
 * than preserving removed V2/V3 implementation details.
 */
@Tag("push-quality-architecture")
class PushConfigurableEvaluatorArchitectureTest {

    private static final Path INVENTORY = Path.of(
            "src/test/resources/pushquality/"
                    + "configurable-evaluator-inventory-v1.json"
    );
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> LAYERS = Set.of(
            "DOMAIN",
            "APPLICATION",
            "API",
            "INFRASTRUCTURE",
            "CONTRACT",
            "FRONTEND"
    );

    @Test
    void inventoryAnchorsEveryLayerOfTheGenericRuntime() throws IOException {
        JsonNode inventory = inventory();
        JsonNode components = inventory.path("components");
        Set<String> ids = new HashSet<>();
        Set<String> seenLayers = new HashSet<>();

        assertThat(inventory.path("schemaVersion").asText())
                .isEqualTo("pcqg-configurable-evaluator-inventory-v1");
        assertThat(components.isArray()).isTrue();
        assertThat(components.size()).isGreaterThanOrEqualTo(13);

        for (JsonNode component : components) {
            String id = requiredText(component, "id");
            String layer = requiredText(component, "layer");
            Path path = relativePath(component, "path");
            List<String> symbols = textList(
                    component.path("requiredSymbols")
            );

            assertThat(ids.add(id)).as("unique component id %s", id).isTrue();
            assertThat(LAYERS).contains(layer);
            assertThat(path).as("component path for %s", id).isRegularFile();
            assertThat(symbols).as("required symbols for %s", id)
                    .hasSizeGreaterThanOrEqualTo(2);
            assertThat(read(path)).as("architecture symbols for %s", id)
                    .contains(symbols.toArray(String[]::new));
            seenLayers.add(layer);
        }

        assertThat(seenLayers).containsExactlyInAnyOrderElementsOf(LAYERS);
    }

    @Test
    void v1ContractPinsExactVersionsWithoutFixedEvaluatorCodes()
            throws IOException {
        JsonNode inventory = inventory();
        Path openApiPath = relativePath(inventory, "openApiPath");
        Path clientPath = relativePath(inventory, "generatedClientPath");
        String openApiText = read(openApiPath);
        String client = read(clientPath);
        JsonNode openApi = JSON.readTree(openApiText);
        JsonNode schemas = openApi.at("/components/schemas");
        JsonNode requested = schemas.path(
                "PushEvaluatorProfileV1RequestedBinding"
        );
        JsonNode stored = schemas.path(
                "PushEvaluatorProfileV1EvaluatorBinding"
        );
        JsonNode publication = schemas.path(
                "PushEvaluatorProfileV1Publication"
        );

        assertThat(textList(requested.path("required"))).containsExactly(
                "evaluatorCode",
                "evaluatorVersionId"
        );
        assertThat(fieldNames(requested.path("properties")))
                .containsExactlyInAnyOrder(
                        "evaluatorCode",
                        "evaluatorVersionId"
                );
        assertThat(requested.at("/properties/evaluatorCode/type").asText())
                .isEqualTo("string");
        assertThat(requested.at("/properties/evaluatorCode/enum")
                .isMissingNode()).isTrue();
        assertThat(requested.at("/properties/evaluatorVersionId/format")
                .asText()).isEqualTo("uuid");
        assertThat(requested.path("additionalProperties").asBoolean(true))
                .isFalse();

        assertThat(textList(stored.path("required"))).contains(
                "evaluatorCode",
                "familyCode",
                "evaluatorVersionId",
                "evaluatorVersion",
                "definitionDigest",
                "executionConfiguration"
        );
        assertThat(stored.at("/properties/evaluatorCode/enum")
                .isMissingNode()).isTrue();
        assertThat(stored.at("/properties/familyCode/enum")
                .isMissingNode()).isTrue();
        assertThat(stored.at("/properties/evaluatorVersionId/format")
                .asText()).isEqualTo("uuid");
        assertThat(stored.at("/properties/evaluatorVersion/minimum").asInt())
                .isEqualTo(1);
        assertThat(stored.at("/properties/definitionDigest/pattern").asText())
                .isEqualTo("^[0-9a-f]{64}$");

        JsonNode bindings = publication.at("/properties/bindings");
        assertThat(bindings.path("type").asText()).isEqualTo("array");
        assertThat(bindings.path("minItems").asInt()).isEqualTo(1);
        assertThat(bindings.at("/items/$ref").asText()).isEqualTo(
                "#/components/schemas/PushEvaluatorProfileV1EvaluatorBinding"
        );
        assertThat(publication.at("/properties/executionPlanDigest/pattern")
                .asText()).isEqualTo("^[0-9a-f]{64}$");

        List<String> paths = fieldNames(openApi.path("paths"));
        assertThat(paths).isNotEmpty()
                .allMatch(path -> path.startsWith("/api/v1/"));
        assertThat(openApiText).doesNotContain(
                "/api/v3",
                "/api/v4",
                "TOV_",
                "PushProfileCheckType"
        );
        assertThat(client).contains(
                        "evaluatorCode: string;",
                        "evaluatorVersionId: string;",
                        "evaluatorVersion: number;",
                        "familyCode: string;",
                        "bindings: Array<PushEvaluatorProfileV1EvaluatorBinding>;"
                )
                .doesNotContain(
                        "TOV_",
                        "PushProfileCheckType",
                        "/api/v3",
                        "/api/v4",
                        "V3_CATALOG_DRIVEN",
                        "V1_V2_FIXED_FIVE"
                );
    }

    @Test
    void exactBindingsBecomeIndependentSequentialModelCalls()
            throws IOException {
        String selector = read(Path.of(
                "src/main/java/com/svedentsov/qa/pushquality/application/"
                        + "PushConfigurableEvaluatorSelector.java"
        ));
        String executor = read(Path.of(
                "src/main/java/com/svedentsov/qa/pushquality/application/"
                        + "PushConfigurableEvaluatorExecutionService.java"
        ));
        String planner = read(Path.of(
                "src/main/java/com/svedentsov/qa/pushquality/application/"
                        + "PushSemanticStagePlanner.java"
        ));
        String compiler = read(Path.of(
                "src/main/java/com/svedentsov/qa/pushquality/application/"
                        + "PushEvaluatorProfilePublicationCompiler.java"
        ));
        String runtimeSelector = read(Path.of(
                "src/main/java/com/svedentsov/qa/pushquality/application/"
                        + "PushEvaluatorProfileRuntimeSelector.java"
        ));

        assertThat(compiler)
                .contains(
                        "PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan",
                        ".compileBindings(bindings)",
                        "orderedBindings",
                        "plan.digest()"
                )
                .doesNotContain("findLatest", "workingVersion");
        assertThat(runtimeSelector).contains(
                ".flatMap(event -> publications.findById(",
                "event.publicationId()",
                ".hasStandaloneRuntimeConfiguration()"
        );
        assertThat(selector).contains(
                        ".sorted(Comparator.comparing(EvaluatorBinding::evaluatorCode))",
                        "\"evaluator-version:\" + binding.evaluatorVersionId()",
                        "+ \":\" + binding.evaluatorVersion()",
                        "calls.add(new ConfigurableEvaluatorTaskInput(",
                        "One evaluator call must contain exactly one check"
                )
                .doesNotContain("grouped call", "combined prompt");
        assertThat(planner).contains(
                "canonicalEvaluatorInputs(",
                "MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW",
                "StageDependency.CONFIGURABLE_EVALUATOR_CHECK"
        );
        assertThat(executor).contains(
                        "Flux.range(0, materialized.stagePlan().calls().size())",
                        ".concatMap(index -> attempts.execute("
                )
                .doesNotContain(".flatMap(index -> attempts.execute(");
    }

    @Test
    void genericRuntimeAndMetadataUiCannotAddLegacyFamilyBranches()
            throws IOException {
        JsonNode inventory = inventory();
        List<Path> guardedPaths = new ArrayList<>();
        inventory.path("guardedRuntimePaths").forEach(node ->
                guardedPaths.add(relativePath(node.asText())));
        inventory.path("guardedFrontendPaths").forEach(node ->
                guardedPaths.add(relativePath(node.asText())));
        assertThat(guardedPaths).hasSizeGreaterThanOrEqualTo(8);

        guardedPaths.forEach(path -> assertThat(path)
                .as("guarded configurable-runtime path")
                .isRegularFile());
        inventory.path("forbiddenPatterns").forEach(rule -> {
            String id = requiredText(rule, "id");
            Pattern pattern = Pattern.compile(
                    requiredText(rule, "regex"),
                    Pattern.MULTILINE | Pattern.UNICODE_CASE
            );
            guardedPaths.forEach(path -> {
                String source;
                try {
                    source = read(path);
                } catch (IOException error) {
                    throw new AssertionError(error);
                }
                assertThat(pattern.matcher(source).find())
                        .as("forbidden %s in %s", id, path)
                        .isFalse();
            });
        });

        String profileWorkspace = read(Path.of(
                "src/main/resources/frontend/src/features/push-quality/"
                        + "PushProfileWorkspace.tsx"
        ));
        String libraryWorkspace = read(Path.of(
                "src/main/resources/frontend/src/features/push-quality/"
                        + "PushEvaluatorLibraryWorkspace.tsx"
        ));
        assertThat(profileWorkspace).contains(
                        "listPushEvaluators(projectId",
                        "form.evaluatorBindings.map(binding =>",
                        "evaluator.versionRef.evaluatorVersionId",
                        "evaluator.familyCode"
                )
                .doesNotContain("const CHECK_TYPES", "TOV_");
        assertThat(libraryWorkspace).contains(
                        "catalog.data?.items",
                        "catalog.data?.facets.families",
                        "catalog.data?.facets.mechanisms"
                )
                .doesNotContain("const TOV", "TOV_");
    }

    @Test
    void retiredStandaloneProfileScreenAndToneOfVoiceCssCannotReturn()
            throws IOException {
        Path frontend = Path.of(
                "src/main/resources/frontend/src/features/push-quality"
        );
        Path standaloneScreen = frontend.resolve(
                "PushProfileVersionDetail.tsx"
        );
        Path standaloneStyles = frontend.resolve(
                "PushProfileBuilderWorkspace.module.css"
        );

        assertThat(standaloneScreen)
                .as("retired standalone fixed-form profile screen")
                .doesNotExist();
        assertThat(standaloneStyles)
                .as("styles reachable only from the retired screen")
                .doesNotExist();

        String main = read(Path.of(
                "src/main/resources/frontend/src/main.tsx"
        ));
        String lazyPages = read(Path.of(
                "src/main/resources/frontend/src/routing/lazyPages.ts"
        ));
        String profilePage = read(frontend.resolve(
                "PushProfileBuilderPage.tsx"
        ));
        assertThat(main).contains(
                "path: '/ai-agent-testing/push-quality/profiles', "
                        + "PageComponent: PushProfileBuilderPage"
        );
        assertThat(lazyPages).contains(
                "import('../features/push-quality/PushProfileBuilderPage')"
        );
        assertThat(profilePage)
                .contains(
                        "import { PushProfileWorkspace } "
                                + "from './PushProfileWorkspace'",
                        "<PushProfileWorkspace />"
                )
                .doesNotContain(
                        "./PushProfileVersionDetail",
                        "./PushProfileBuilderWorkspace.module.css"
                );

        try (var paths = Files.walk(frontend)) {
            for (Path css : paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .endsWith(".module.css"))
                    .toList()) {
                assertThat(read(css))
                        .as("family-agnostic profile CSS in %s", css)
                        .doesNotContainPattern(
                                "(?m)\\.toneOfVoice[A-Za-z0-9_-]*\\b"
                        );
            }
        }
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> textList(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    private static String requiredText(JsonNode object, String field) {
        String value = object.path(field).asText();
        assertThat(value).as("required text field %s", field).isNotBlank();
        return value;
    }

    private static Path relativePath(JsonNode object, String field) {
        return relativePath(requiredText(object, field));
    }

    private static Path relativePath(String value) {
        Path path = Path.of(value);
        assertThat(path.isAbsolute()).as("repository-relative path %s", value)
                .isFalse();
        assertThat(value).doesNotContain("\\");
        return path;
    }

    private static String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static JsonNode inventory() throws IOException {
        assertThat(INVENTORY).isRegularFile();
        return JSON.readTree(read(INVENTORY));
    }
}
