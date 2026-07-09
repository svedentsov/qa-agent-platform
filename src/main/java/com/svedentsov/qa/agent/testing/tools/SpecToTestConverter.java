package com.svedentsov.qa.agent.testing.tools;

import com.svedentsov.qa.agent.testing.model.GeneratedApiTest;
import com.svedentsov.qa.shared.exception.ProcessingException;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class SpecToTestConverter {

    public Mono<List<GeneratedApiTest>> generateTests(String spec, String specFilePath,
                                                      String framework, String targetPackage) {
        log.debug("Generating API tests from OpenAPI spec: framework={}", framework);

        return Mono.fromCallable(() -> {
            String resolvedSpec = resolveSpec(spec, specFilePath);
            if (resolvedSpec == null || resolvedSpec.isBlank()) {
                return generateDemoTests(framework, targetPackage);
            }
            return parseAndGenerateTests(resolvedSpec, framework, targetPackage);
        });
    }

    private String resolveSpec(String spec, String specFilePath) throws IOException {
        if (spec != null && !spec.isBlank()) {
            return spec;
        }
        if (specFilePath != null && !specFilePath.isBlank()) {
            return Files.readString(Path.of(specFilePath));
        }
        return spec;
    }

    private List<GeneratedApiTest> parseAndGenerateTests(String spec, String framework, String targetPackage) {
        ParseOptions options = new ParseOptions();
        options.setResolve(true);
        OpenAPI openApi = new OpenAPIV3Parser().readContents(spec, null, options).getOpenAPI();
        if (openApi == null || openApi.getPaths() == null || openApi.getPaths().isEmpty()) {
            throw new ProcessingException("Invalid OpenAPI content: no paths found.");
        }

        String className = className(openApi);
        List<GeneratedApiTest> tests = new ArrayList<>();
        openApi.getPaths().forEach((path, pathItem) ->
                pathItem.readOperationsMap().forEach((method, operation) ->
                        tests.add(generateOperationTest(className, method, path, operation, framework, targetPackage))
                )
        );
        return tests;
    }

    private GeneratedApiTest generateOperationTest(
            String className,
            PathItem.HttpMethod method,
            String endpoint,
            Operation operation,
            String framework,
            String targetPackage
    ) {
        String methodName = methodName(method, endpoint, operation);
        String expectedStatus = expectedStatus(operation);
        String requestBody = requestBody(operation);
        List<String> imports = Arrays.asList(
                "io.restassured.response.Response",
                "org.junit.jupiter.api.Test",
                "static io.restassured.RestAssured.given",
                "static org.hamcrest.Matchers.*"
        );
        List<GeneratedApiTest.Assertion> assertions = List.of(
                GeneratedApiTest.Assertion.builder()
                        .type("statusCode")
                        .expected(expectedStatus)
                        .actual("response.statusCode()")
                        .build()
        );

        return GeneratedApiTest.builder()
                .className(className)
                .methodName(methodName)
                .httpMethod(method.name())
                .endpoint(endpoint)
                .framework(framework)
                .packageName(targetPackage)
                .imports(imports)
                .code(generateOperationTestCode(
                        className,
                        method.name().toLowerCase(Locale.ROOT),
                        endpoint,
                        methodName,
                        targetPackage,
                        expectedStatus,
                        requestBody
                ))
                .assertions(assertions)
                .metadata(Map.of(
                        "operationId", Optional.ofNullable(operation.getOperationId()).orElse(""),
                        "summary", Optional.ofNullable(operation.getSummary()).orElse("")
                ))
                .build();
    }

    private String className(OpenAPI openApi) {
        String title = openApi.getInfo() == null ? "GeneratedApi" : openApi.getInfo().getTitle();
        String normalized = toPascalCase(title == null || title.isBlank() ? "GeneratedApi" : title);
        return normalized.toLowerCase(Locale.ROOT).endsWith("api") ? normalized + "Test" : normalized + "ApiTest";
    }

    private String methodName(PathItem.HttpMethod method, String endpoint, Operation operation) {
        String base = operation.getOperationId();
        if (base == null || base.isBlank()) {
            base = method.name().toLowerCase(Locale.ROOT) + " " + endpoint;
        }
        return "test" + toPascalCase(base);
    }

    private String expectedStatus(Operation operation) {
        if (operation.getResponses() == null || operation.getResponses().isEmpty()) {
            return "200";
        }
        return operation.getResponses().entrySet().stream()
                .filter(entry -> entry.getKey().startsWith("2"))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseGet(() -> operation.getResponses().keySet().iterator().next());
    }

    private String requestBody(Operation operation) {
        if (operation.getRequestBody() == null || operation.getRequestBody().getContent() == null) {
            return null;
        }
        MediaType json = operation.getRequestBody().getContent().get("application/json");
        if (json == null || json.getSchema() == null || json.getSchema().getProperties() == null) {
            return "{}";
        }
        @SuppressWarnings("unchecked")
        Map<String, Schema> properties = json.getSchema().getProperties();
        List<String> fields = new ArrayList<>();
        properties.forEach((name, schema) -> fields.add("\\\"" + name + "\\\": " + sampleValue(schema)));
        return "{" + String.join(", ", fields) + "}";
    }

    private String sampleValue(Schema schema) {
        String type = schema == null ? "" : String.valueOf(schema.getType());
        return switch (type) {
            case "integer", "number" -> "1";
            case "boolean" -> "true";
            case "array" -> "[]";
            case "object" -> "{}";
            default -> "\\\"sample\\\"";
        };
    }

    private String generateOperationTestCode(
            String className,
            String httpMethod,
            String endpoint,
            String methodName,
            String packageName,
            String expectedStatus,
            String requestBody
    ) {
        StringBuilder code = new StringBuilder();
        code.append("package ").append(packageName).append(";\n\n")
                .append("import org.junit.jupiter.api.Test;\n")
                .append("import static io.restassured.RestAssured.given;\n\n")
                .append("class ").append(className).append(" {\n\n")
                .append("    @Test\n")
                .append("    void ").append(methodName).append("() {\n");
        if (requestBody != null) {
            code.append("        String requestBody = \"").append(requestBody).append("\";\n\n");
        }
        code.append("        given()\n")
                .append("            .baseUri(\"http://localhost:8080\")\n")
                .append("            .accept(\"application/json\")\n");
        pathParameters(endpoint).forEach(parameter -> code
                .append("            .pathParam(\"").append(parameter).append("\", \"sample-").append(parameter).append("\")\n"));
        if (requestBody != null) {
            code.append("            .contentType(\"application/json\")\n")
                    .append("            .body(requestBody)\n");
        }
        code.append("        .when()\n")
                .append("            .").append(httpMethod).append("(\"").append(endpoint).append("\")\n")
                .append("        .then()\n")
                .append("            .statusCode(").append(expectedStatus).append(");\n")
                .append("    }\n")
                .append("}\n");
        return code.toString();
    }

    private List<String> pathParameters(String endpoint) {
        List<String> parameters = new ArrayList<>();
        Matcher matcher = Pattern.compile("\\{([^}]+)}").matcher(endpoint);
        while (matcher.find()) {
            parameters.add(matcher.group(1));
        }
        return parameters;
    }

    private String toPascalCase(String value) {
        StringBuilder result = new StringBuilder();
        for (String part : value.split("[^A-Za-z0-9]+")) {
            if (part.isBlank()) {
                continue;
            }
            result.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) {
                result.append(part.substring(1));
            }
        }
        return result.isEmpty() ? "Generated" : result.toString();
    }

    private List<GeneratedApiTest> generateDemoTests(String framework, String targetPackage) {
        List<GeneratedApiTest> tests = new ArrayList<>();

        tests.add(GeneratedApiTest.builder()
                .className("AgentApiTest")
                .methodName("testGetAllAgents")
                .httpMethod("GET")
                .endpoint("/api/agents")
                .framework(framework)
                .packageName(targetPackage)
                .imports(Arrays.asList(
                        "io.restassured.RestAssured",
                        "io.restassured.response.Response",
                        "org.junit.jupiter.api.Test",
                        "static io.restassured.RestAssured.given",
                        "static org.hamcrest.Matchers.*"
                ))
                .code(generateGetTestCode("/api/agents", "getAllAgents", targetPackage))
                .assertions(Arrays.asList(
                        GeneratedApiTest.Assertion.builder()
                                .type("statusCode")
                                .expected("200")
                                .actual("response.statusCode()")
                                .build(),
                        GeneratedApiTest.Assertion.builder()
                                .type("contentType")
                                .expected("application/json")
                                .actual("response.contentType()")
                                .build()
                ))
                .build());

        tests.add(GeneratedApiTest.builder()
                .className("AgentApiTest")
                .methodName("testGetAgentById")
                .httpMethod("GET")
                .endpoint("/api/agents/{id}")
                .framework(framework)
                .packageName(targetPackage)
                .imports(Arrays.asList(
                        "io.restassured.RestAssured",
                        "io.restassured.response.Response",
                        "org.junit.jupiter.api.Test",
                        "static io.restassured.RestAssured.given",
                        "static org.hamcrest.Matchers.*"
                ))
                .code(generateGetByIdTestCode("/api/agents/{id}", "getAgentById", targetPackage))
                .build());

        tests.add(GeneratedApiTest.builder()
                .className("AgentApiTest")
                .methodName("testExecuteAgent")
                .httpMethod("POST")
                .endpoint("/api/agents/{id}/execute")
                .framework(framework)
                .packageName(targetPackage)
                .imports(Arrays.asList(
                        "io.restassured.RestAssured",
                        "io.restassured.response.Response",
                        "org.junit.jupiter.api.Test",
                        "static io.restassured.RestAssured.given",
                        "static org.hamcrest.Matchers.*"
                ))
                .code(generatePostTestCode("/api/agents/{id}/execute", "executeAgent", targetPackage))
                .build());

        tests.add(GeneratedApiTest.builder()
                .className("PipelineApiTest")
                .methodName("testGetAllPipelines")
                .httpMethod("GET")
                .endpoint("/api/pipelines")
                .framework(framework)
                .packageName(targetPackage)
                .imports(Arrays.asList(
                        "io.restassured.RestAssured",
                        "io.restassured.response.Response",
                        "org.junit.jupiter.api.Test"
                ))
                .code(generateGetTestCode("/api/pipelines", "getAllPipelines", targetPackage))
                .build());

        return tests;
    }

    private String generateGetTestCode(String endpoint, String methodName, String packageName) {
        return "package " + packageName + ";\n\n" +
                "import io.restassured.response.Response;\n" +
                "import org.junit.jupiter.api.Test;\n" +
                "import static io.restassured.RestAssured.given;\n" +
                "import static org.hamcrest.Matchers.*;\n\n" +
                "class AgentApiTest {\n\n" +
                "    @Test\n" +
                "    void " + methodName + "() {\n" +
                "        given()\n" +
                "            .baseUri(\"http://localhost:8080\")\n" +
                "            .accept(\"application/json\")\n" +
                "        .when()\n" +
                "            .get(\"" + endpoint + "\")\n" +
                "        .then()\n" +
                "            .statusCode(200)\n" +
                "            .contentType(\"application/json\")\n" +
                "            .body(\"size()\", greaterThan(0));\n" +
                "    }\n" +
                "}\n";
    }

    private String generateGetByIdTestCode(String endpoint, String methodName, String packageName) {
        return "package " + packageName + ";\n\n" +
                "import io.restassured.response.Response;\n" +
                "import org.junit.jupiter.api.Test;\n" +
                "import static io.restassured.RestAssured.given;\n" +
                "import static org.hamcrest.Matchers.*;\n\n" +
                "class AgentApiTest {\n\n" +
                "    @Test\n" +
                "    void " + methodName + "() {\n" +
                "        String agentId = \"test-agent-1\";\n\n" +
                "        given()\n" +
                "            .baseUri(\"http://localhost:8080\")\n" +
                "            .pathParam(\"id\", agentId)\n" +
                "            .accept(\"application/json\")\n" +
                "        .when()\n" +
                "            .get(\"" + endpoint + "\")\n" +
                "        .then()\n" +
                "            .statusCode(anyOf(is(200), is(404)))\n" +
                "            .contentType(\"application/json\");\n" +
                "    }\n" +
                "}\n";
    }

    private String generatePostTestCode(String endpoint, String methodName, String packageName) {
        return "package " + packageName + ";\n\n" +
                "import io.restassured.response.Response;\n" +
                "import org.junit.jupiter.api.Test;\n" +
                "import static io.restassured.RestAssured.given;\n" +
                "import static org.hamcrest.Matchers.*;\n\n" +
                "class AgentApiTest {\n\n" +
                "    @Test\n" +
                "    void " + methodName + "() {\n" +
                "        String agentId = \"test-agent-1\";\n" +
                "        String requestBody = \"{\\\"input\\\": \\\"test input\\\"}\";\n\n" +
                "        given()\n" +
                "            .baseUri(\"http://localhost:8080\")\n" +
                "            .pathParam(\"id\", agentId)\n" +
                "            .contentType(\"application/json\")\n" +
                "            .body(requestBody)\n" +
                "        .when()\n" +
                "            .post(\"" + endpoint + "\")\n" +
                "        .then()\n" +
                "            .statusCode(anyOf(is(200), is(202)))\n" +
                "            .contentType(\"application/json\");\n" +
                "    }\n" +
                "}\n";
    }
}
