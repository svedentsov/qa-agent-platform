package com.svedentsov.rag.agent.testing.tools;

import com.svedentsov.rag.agent.testing.model.GeneratedApiTest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Конвертер OpenAPI спецификации в тесты.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SpecToTestConverter {

    /**
     * Генерирует тесты из спецификации.
     */
    public Mono<List<GeneratedApiTest>> generateTests(String spec, String specFilePath,
                                                      String framework, String targetPackage) {
        log.debug("Генерация тестов из спецификации: framework={}", framework);

        return Mono.fromCallable(() -> {
            if (spec == null || spec.isEmpty()) {
                return generateDemoTests(framework, targetPackage);
            }
            return parseAndGenerateTests(spec, framework, targetPackage);
        });
    }

    private List<GeneratedApiTest> parseAndGenerateTests(String spec, String framework, String targetPackage) {
        // В реальности парсили бы OpenAPI спецификацию
        return generateDemoTests(framework, targetPackage);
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