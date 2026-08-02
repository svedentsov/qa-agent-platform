package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushApiContractArchitectureTest {

    private static final Path CONTRACT = Path.of(
            "src/main/resources/openapi/push-quality-v1.json"
    );
    private static final Path GENERATED_TYPES = Path.of(
            "src/main/resources/frontend/src/features/push-quality/"
                    + "pushQualityApiContract.generated.ts"
    );
    private static final Path API_SOURCE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/api"
    );
    private static final List<Class<?>> CONTROLLERS = List.of(
            PushRunController.class,
            PushRowController.class,
            PushExportController.class,
            PushMetricsController.class,
            PushProfileBuilderController.class,
            PushProfilePromptController.class,
            PushProfileLifecycleController.class,
            PushProfileCalibrationController.class,
            PushProfilePreviewController.class,
            PushScoreExplanationController.class
    );
    private static final Map<String, String> SUCCESS_STATUSES = Map.ofEntries(
            Map.entry("uploadPushEvaluation", "201"),
            Map.entry("startPushEvaluation", "202"),
            Map.entry("deletePushEvaluation", "204"),
            Map.entry("rescorePushEvaluation", "202"),
            Map.entry("retryPushEvaluation", "202"),
            Map.entry("createCorrectedPushRun", "202"),
            Map.entry("createPushRowEvaluation", "202"),
            Map.entry("retryPushRowEvaluation", "202"),
            Map.entry("createPushCorrectedExport", "202"),
            Map.entry("createPushEvaluationProfileDraft", "201"),
            Map.entry("startPushProfileDevelopmentCheck", "202"),
            Map.entry("startPushProfileCalibration", "202")
    );

    @Test
    void splitControllersOwnExactlyOneMandatoryConstructionSurface()
            throws IOException {
        assertThat(API_SOURCE.resolve("PushEvaluationController.java"))
                .doesNotExist();
        assertThat(CONTROLLERS).allSatisfy(controller -> {
            assertThat(Modifier.isFinal(controller.getModifiers())).isTrue();
            Constructor<?>[] constructors = controller.getDeclaredConstructors();
            assertThat(constructors).hasSize(1);
            assertThat(Modifier.isPublic(constructors[0].getModifiers()))
                    .isTrue();
            assertThat(Arrays.stream(constructors[0].getParameterTypes()))
                    .noneMatch(type -> type == java.util.Optional.class);
            assertThat(Arrays.stream(controller.getDeclaredFields())
                    .filter(field -> !field.isSynthetic()))
                    .allSatisfy(field -> {
                        assertThat(Modifier.isPrivate(field.getModifiers()))
                                .isTrue();
                        assertThat(Modifier.isFinal(field.getModifiers()))
                                .isTrue();
                    });
            Path source = API_SOURCE.resolve(
                    controller.getSimpleName() + ".java"
            );
            String text;
            try {
                text = Files.readString(source, StandardCharsets.UTF_8);
            } catch (IOException error) {
                throw new AssertionError(error);
            }
            assertThat(text).doesNotContain("@Nullable");
            try {
                assertThat(Files.readAllLines(source, StandardCharsets.UTF_8))
                        .hasSizeLessThanOrEqualTo(350);
            } catch (IOException error) {
                throw new AssertionError(error);
            }
        });
    }

    @Test
    void versionedOpenApiMatchesEveryControllerRouteAndMediaContract() {
        OpenAPI openApi = parsedContract();
        Map<RouteKey, ControllerRoute> controllerRoutes = controllerRoutes();
        Map<RouteKey, OpenApiRoute> contractRoutes = contractRoutes(openApi);

        assertThat(controllerRoutes).hasSize(49);
        assertThat(contractRoutes).hasSize(49);
        assertThat(contractRoutes.keySet())
                .containsExactlyInAnyOrderElementsOf(controllerRoutes.keySet());
        assertThat(contractRoutes.values())
                .extracting(OpenApiRoute::operationId)
                .doesNotHaveDuplicates();

        controllerRoutes.forEach((key, controller) -> {
            OpenApiRoute contract = contractRoutes.get(key);
            assertThat(contract.operationId()).isEqualTo(
                    controller.operationId()
            );
            assertThat(contract.responseMediaTypes()).isEqualTo(
                    controller.produces()
            );
            assertThat(contract.requestMediaTypes()).isEqualTo(
                    controller.consumes()
            );
            assertThat(contract.successStatus()).isEqualTo(
                    SUCCESS_STATUSES.getOrDefault(
                            controller.operationId(),
                            "200"
                    )
            );
            assertThat(contract.errorStatuses())
                    .contains("401", "403");
        });
    }

    @Test
    void openApiAndGeneratedTypesShareLimitsStatusesAndSecurity()
            throws IOException {
        OpenAPI openApi = parsedContract();

        assertThat(openApi.getInfo().getVersion()).isEqualTo("1.10.0");
        assertThat(openApi.getSecurity()).hasSize(2);
        assertThat(openApi.getComponents().getSecuritySchemes().keySet())
                .containsExactlyInAnyOrder("sessionCookie", "bearerAuth");
        assertThat(openApi.getTags())
                .extracting(io.swagger.v3.oas.models.tags.Tag::getName)
                .containsExactlyInAnyOrder(
                        "Push Quality Runs",
                        "Push Quality Rows",
                        "Push Quality Exports",
                        "Push Quality Metrics",
                        "Push Quality Profile Builder",
                        "Push Quality Score Explanation"
                );

        Schema<?> historySize = openApi.getComponents().getParameters()
                .get("HistorySize").getSchema();
        Schema<?> rowsSize = openApi.getComponents().getParameters()
                .get("RowsSize").getSchema();
        assertThat(historySize.getDefault()).isEqualTo(
                PushEvaluationPageLimits.HISTORY_DEFAULT_PAGE_SIZE
        );
        assertThat(historySize.getMaximum()).isEqualByComparingTo(
                BigDecimal.valueOf(PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE)
        );
        assertThat(rowsSize.getDefault()).isEqualTo(
                PushEvaluationPageLimits.ROWS_DEFAULT_PAGE_SIZE
        );
        assertThat(rowsSize.getMaximum()).isEqualByComparingTo(
                BigDecimal.valueOf(PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE)
        );
        var familyParameters = openApi.getPaths()
                .get("/api/v1/projects/{projectId}"
                        + "/push-evaluation-profile-families")
                .getGet()
                .getParameters();
        var versionParameters = openApi.getPaths()
                .get("/api/v1/projects/{projectId}"
                        + "/push-evaluation-profile-families/{familyId}"
                        + "/versions")
                .getGet()
                .getParameters();
        var familyLimit = familyParameters.stream()
                .filter(parameter -> "limit".equals(parameter.getName()))
                .findFirst()
                .orElseThrow()
                .getSchema();
        var familyOffset = familyParameters.stream()
                .filter(parameter -> "offset".equals(parameter.getName()))
                .findFirst()
                .orElseThrow()
                .getSchema();
        var versionLimit = versionParameters.stream()
                .filter(parameter -> "limit".equals(parameter.getName()))
                .findFirst()
                .orElseThrow()
                .getSchema();
        assertThat(familyLimit.getDefault()).isEqualTo(200);
        assertThat(familyLimit.getMaximum())
                .isEqualByComparingTo(BigDecimal.valueOf(200));
        assertThat(familyOffset.getDefault()).isEqualTo(0);
        assertThat(versionLimit.getDefault()).isEqualTo(25);
        assertThat(versionLimit.getMaximum())
                .isEqualByComparingTo(BigDecimal.valueOf(200));

        assertSchemaEnum(openApi, "PushRunStatus", names(RunStatus.values()));
        assertPropertyEnum(
                openApi,
                "PushRowEvaluationRequest",
                "mode",
                names(EvaluationMode.values())
        );
        assertPropertyEnum(
                openApi,
                "PushRowEvaluationRequest",
                "semanticCachePolicy",
                names(SemanticCachePolicy.values())
        );
        assertPropertyEnum(
                openApi,
                "PushRowReviewRequest",
                "action",
                names(ReviewAction.values())
        );
        Schema<?> sourceRow = openApi.getComponents().getSchemas()
                .get("PushEvaluationRow");
        assertThat(sourceRow.getRequired())
                .contains("maskedUserId", "content", "contentVisibility");
        assertPropertyEnum(
                openApi,
                "PushEvaluationRow",
                "contentVisibility",
                List.of("FULL", "MASKED", "EXPIRED")
        );
        String generated = Files.readString(
                GENERATED_TYPES,
                StandardCharsets.UTF_8
        );
        assertThat(generated)
                .contains("PUSH_QUALITY_API_VERSION = \"1.10.0\"")
                .contains("\"profileFamilies\"")
                .contains("\"profileVersions\"")
                .contains("content: PushSourceRowContent | null;")
                .contains("\"serverDefault\": 20")
                .contains("\"max\": 200");
        contractRoutes(openApi).values().forEach(route ->
                assertThat(generated).contains(route.operationId())
        );
    }

    private static OpenAPI parsedContract() {
        OpenAPI openApi = new OpenAPIV3Parser().read(CONTRACT.toString());
        assertThat(openApi).isNotNull();
        return openApi;
    }

    private static Map<RouteKey, ControllerRoute> controllerRoutes() {
        Map<RouteKey, ControllerRoute> routes = new LinkedHashMap<>();
        for (Class<?> controller : CONTROLLERS) {
            RequestMapping root = controller.getAnnotation(
                    RequestMapping.class
            );
            String prefix = first(root.value());
            for (Method method : controller.getDeclaredMethods()) {
                io.swagger.v3.oas.annotations.Operation operation =
                        method.getAnnotation(
                                io.swagger.v3.oas.annotations.Operation.class
                        );
                if (operation == null) {
                    continue;
                }
                GetMapping get = method.getAnnotation(GetMapping.class);
                PostMapping post = method.getAnnotation(PostMapping.class);
                PatchMapping patch = method.getAnnotation(
                        PatchMapping.class
                );
                PutMapping put = method.getAnnotation(PutMapping.class);
                DeleteMapping delete = method.getAnnotation(
                        DeleteMapping.class
                );
                ControllerRoute route;
                if (get != null) {
                    route = new ControllerRoute(
                            operation.operationId(),
                            Set.of(get.produces()),
                            Set.of(get.consumes())
                    );
                    putUnique(routes, new RouteKey(
                            "GET",
                            prefix + first(get.value())
                    ), route);
                } else if (post != null) {
                    route = new ControllerRoute(
                            operation.operationId(),
                            Set.of(post.produces()),
                            Set.of(post.consumes())
                    );
                    putUnique(routes, new RouteKey(
                            "POST",
                            prefix + first(post.value())
                    ), route);
                } else if (patch != null) {
                    route = new ControllerRoute(
                            operation.operationId(),
                            Set.of(patch.produces()),
                            Set.of(patch.consumes())
                    );
                    putUnique(routes, new RouteKey(
                            "PATCH",
                            prefix + first(patch.value())
                    ), route);
                } else if (put != null) {
                    route = new ControllerRoute(
                            operation.operationId(),
                            Set.of(put.produces()),
                            Set.of(put.consumes())
                    );
                    putUnique(routes, new RouteKey(
                            "PUT",
                            prefix + first(put.value())
                    ), route);
                } else if (delete != null) {
                    route = new ControllerRoute(
                            operation.operationId(),
                            Set.of(delete.produces()),
                            Set.of(delete.consumes())
                    );
                    putUnique(routes, new RouteKey(
                            "DELETE",
                            prefix + first(delete.value())
                    ), route);
                }
            }
        }
        return routes;
    }

    private static Map<RouteKey, OpenApiRoute> contractRoutes(
            OpenAPI openApi
    ) {
        Map<RouteKey, OpenApiRoute> routes = new LinkedHashMap<>();
        openApi.getPaths().forEach((path, item) ->
                item.readOperationsMap().forEach((method, operation) -> {
                    Map.Entry<String, io.swagger.v3.oas.models.responses
                            .ApiResponse> success = operation.getResponses()
                            .entrySet().stream()
                            .filter(entry -> entry.getKey().matches("2\\d\\d"))
                            .findFirst()
                            .orElseThrow();
                    Set<String> responseMedia = success.getValue().getContent()
                            == null
                            ? Set.of()
                            : new LinkedHashSet<>(
                                    success.getValue().getContent().keySet()
                            );
                    Set<String> requestMedia = operation.getRequestBody() == null
                            || operation.getRequestBody().getContent() == null
                            ? Set.of()
                            : new LinkedHashSet<>(operation.getRequestBody()
                                    .getContent().keySet());
                    Set<String> errors = operation.getResponses().keySet()
                            .stream()
                            .filter(status -> !status.matches("2\\d\\d"))
                            .collect(java.util.stream.Collectors.toCollection(
                                    LinkedHashSet::new
                            ));
                    putUnique(routes, new RouteKey(
                            method.name(),
                            path
                    ), new OpenApiRoute(
                            operation.getOperationId(),
                            success.getKey(),
                            responseMedia,
                            requestMedia,
                            errors
                    ));
                })
        );
        return routes;
    }

    private static <T> void putUnique(
            Map<RouteKey, T> routes,
            RouteKey key,
            T route
    ) {
        assertThat(routes.putIfAbsent(key, route))
                .as("route conflict for %s", key)
                .isNull();
    }

    private static void assertSchemaEnum(
            OpenAPI openApi,
            String schemaName,
            List<String> expected
    ) {
        Schema<?> schema = openApi.getComponents().getSchemas().get(schemaName);
        assertThat(schema.getEnum().stream().map(String::valueOf).toList())
                .containsExactlyElementsOf(expected);
    }

    private static void assertPropertyEnum(
            OpenAPI openApi,
            String schemaName,
            String propertyName,
            List<String> expected
    ) {
        Schema<?> owner = openApi.getComponents().getSchemas().get(schemaName);
        Schema<?> property = (Schema<?>) owner.getProperties().get(propertyName);
        assertThat(property.getEnum().stream().map(String::valueOf).toList())
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    private static String first(String[] values) {
        return values.length == 0 ? "" : values[0];
    }

    private record RouteKey(String method, String path) {
    }

    private record ControllerRoute(
            String operationId,
            Set<String> produces,
            Set<String> consumes
    ) {
    }

    private record OpenApiRoute(
            String operationId,
            String successStatus,
            Set<String> responseMediaTypes,
            Set<String> requestMediaTypes,
            Set<String> errorStatuses
    ) {
    }
}
