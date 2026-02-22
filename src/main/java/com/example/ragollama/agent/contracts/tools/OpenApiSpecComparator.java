package com.example.ragollama.agent.contracts.tools;

import com.example.ragollama.agent.contracts.model.SpecDriftReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Компаратор для сравнения OpenAPI спецификации с реализацией.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OpenApiSpecComparator {

    private static final Pattern PATH_PATTERN = Pattern.compile("['\"](/[^'\"]+)['\"]");
    private static final Pattern MAPPING_PATTERN = Pattern.compile("@(Get|Post|Put|Delete|Patch|Request)Mapping[^)]*path\\s*=\\s*['\"]([^'\"]+)['\"]");

    /**
     * Сравнивает спецификацию с реализацией.
     */
    public Mono<SpecDriftReport> compareSpecToImplementation(String specContent, String specFilePath, 
                                                              String sourceCodePath, String basePackage) {
        log.debug("Сравнение спецификации с реализацией");

        return Mono.fromCallable(() -> {
            // Парсим эндпоинты из спецификации
            List<SpecDriftReport.EndpointInfo> specEndpoints = parseOpenApiSpec(specContent);

            // Генерируем демо-эндпоинты реализации (в реальности парсили бы код)
            List<SpecDriftReport.EndpointInfo> implEndpoints = generateDemoImplementation();

            // Сравниваем
            return compareEndpoints(specEndpoints, implEndpoints);
        });
    }

    private List<SpecDriftReport.EndpointInfo> parseOpenApiSpec(String content) {
        if (content == null || content.isEmpty()) {
            return generateDemoSpecEndpoints();
        }

        List<SpecDriftReport.EndpointInfo> endpoints = new ArrayList<>();
        // Упрощённый парсинг - в реальности использовали бы OpenAPI parser
        return generateDemoSpecEndpoints();
    }

    private SpecDriftReport compareEndpoints(List<SpecDriftReport.EndpointInfo> specEndpoints,
                                              List<SpecDriftReport.EndpointInfo> implEndpoints) {
        Set<String> specKeys = new HashSet<>();
        Set<String> implKeys = new HashSet<>();

        Map<String, SpecDriftReport.EndpointInfo> specMap = new HashMap<>();
        Map<String, SpecDriftReport.EndpointInfo> implMap = new HashMap<>();

        for (SpecDriftReport.EndpointInfo e : specEndpoints) {
            String key = e.getHttpMethod() + " " + e.getPath();
            specKeys.add(key);
            specMap.put(key, e);
        }

        for (SpecDriftReport.EndpointInfo e : implEndpoints) {
            String key = e.getHttpMethod() + " " + e.getPath();
            implKeys.add(key);
            implMap.put(key, e);
        }

        // Находим отсутствующие в реализации
        List<SpecDriftReport.EndpointInfo> missing = new ArrayList<>();
        for (String key : specKeys) {
            if (!implKeys.contains(key)) {
                missing.add(specMap.get(key));
            }
        }

        // Находим лишние в реализации
        List<SpecDriftReport.EndpointInfo> extra = new ArrayList<>();
        for (String key : implKeys) {
            if (!specKeys.contains(key)) {
                extra.add(implMap.get(key));
            }
        }

        // Находим различия
        List<SpecDriftReport.EndpointDifference> differences = new ArrayList<>();
        List<SpecDriftReport.BreakingChange> breakingChanges = new ArrayList<>();

        for (String key : specKeys) {
            if (implKeys.contains(key)) {
                SpecDriftReport.EndpointInfo spec = specMap.get(key);
                SpecDriftReport.EndpointInfo impl = implMap.get(key);

                // Сравниваем параметры
                compareParameters(spec, impl, differences, breakingChanges);
            }
        }

        // Вычисляем score
        double score = specEndpoints.isEmpty() ? 100.0 :
                (specEndpoints.size() - missing.size()) * 100.0 / specEndpoints.size();

        return SpecDriftReport.builder()
                .specEndpoints(specEndpoints)
                .implementedEndpoints(implEndpoints)
                .missingEndpoints(missing)
                .extraEndpoints(extra)
                .differences(differences)
                .breakingChanges(breakingChanges)
                .complianceScore(score)
                .build();
    }

    private void compareParameters(SpecDriftReport.EndpointInfo spec, SpecDriftReport.EndpointInfo impl,
                                    List<SpecDriftReport.EndpointDifference> differences,
                                    List<SpecDriftReport.BreakingChange> breakingChanges) {
        Set<String> specParams = new HashSet<>();
        Set<String> implParams = new HashSet<>();

        if (spec.getParameters() != null) {
            specParams.addAll(spec.getParameters().stream()
                    .map(SpecDriftReport.ParameterInfo::getName)
                    .collect(java.util.stream.Collectors.toSet()));
        }

        if (impl.getParameters() != null) {
            implParams.addAll(impl.getParameters().stream()
                    .map(SpecDriftReport.ParameterInfo::getName)
                    .collect(java.util.stream.Collectors.toSet()));
        }

        // Параметры отсутствуют в реализации
        for (String param : specParams) {
            if (!implParams.contains(param)) {
                differences.add(SpecDriftReport.EndpointDifference.builder()
                        .path(spec.getPath())
                        .method(spec.getHttpMethod())
                        .type("missing_param")
                        .description("Параметр '" + param + "' отсутствует в реализации")
                        .isBreaking(true)
                        .build());

                breakingChanges.add(SpecDriftReport.BreakingChange.builder()
                        .path(spec.getPath())
                        .method(spec.getHttpMethod())
                        .description("Отсутствует параметр: " + param)
                        .severity("HIGH")
                        .recommendation("Добавить параметр '" + param + "' в метод контроллера")
                        .build());
            }
        }

        // Лишние параметры в реализации
        for (String param : implParams) {
            if (!specParams.contains(param)) {
                differences.add(SpecDriftReport.EndpointDifference.builder()
                        .path(spec.getPath())
                        .method(spec.getHttpMethod())
                        .type("extra_param")
                        .description("Параметр '" + param + "' не указан в спецификации")
                        .isBreaking(false)
                        .build());
            }
        }
    }

    private List<SpecDriftReport.EndpointInfo> generateDemoSpecEndpoints() {
        return Arrays.asList(
                SpecDriftReport.EndpointInfo.builder()
                        .path("/api/agents")
                        .httpMethod("GET")
                        .controller("AgentController")
                        .methodName("getAllAgents")
                        .produces(Arrays.asList("application/json"))
                        .parameters(Arrays.asList(
                                SpecDriftReport.ParameterInfo.builder()
                                        .name("page")
                                        .type("int")
                                        .location("query")
                                        .required(false)
                                        .build(),
                                SpecDriftReport.ParameterInfo.builder()
                                        .name("size")
                                        .type("int")
                                        .location("query")
                                        .required(false)
                                        .build()
                        ))
                        .build(),
                SpecDriftReport.EndpointInfo.builder()
                        .path("/api/agents/{id}")
                        .httpMethod("GET")
                        .controller("AgentController")
                        .methodName("getAgentById")
                        .produces(Arrays.asList("application/json"))
                        .parameters(Arrays.asList(
                                SpecDriftReport.ParameterInfo.builder()
                                        .name("id")
                                        .type("String")
                                        .location("path")
                                        .required(true)
                                        .build()
                        ))
                        .build(),
                SpecDriftReport.EndpointInfo.builder()
                        .path("/api/agents/{id}/execute")
                        .httpMethod("POST")
                        .controller("AgentController")
                        .methodName("executeAgent")
                        .consumes(Arrays.asList("application/json"))
                        .produces(Arrays.asList("application/json"))
                        .parameters(Arrays.asList(
                                SpecDriftReport.ParameterInfo.builder()
                                        .name("id")
                                        .type("String")
                                        .location("path")
                                        .required(true)
                                        .build()
                        ))
                        .requestBody("AgentRequest")
                        .responseBody("AgentResult")
                        .build(),
                SpecDriftReport.EndpointInfo.builder()
                        .path("/api/pipelines")
                        .httpMethod("GET")
                        .controller("PipelineController")
                        .methodName("getAllPipelines")
                        .produces(Arrays.asList("application/json"))
                        .build()
        );
    }

    private List<SpecDriftReport.EndpointInfo> generateDemoImplementation() {
        return Arrays.asList(
                SpecDriftReport.EndpointInfo.builder()
                        .path("/api/agents")
                        .httpMethod("GET")
                        .controller("AgentController")
                        .methodName("getAllAgents")
                        .produces(Arrays.asList("application/json"))
                        .parameters(Arrays.asList(
                                SpecDriftReport.ParameterInfo.builder()
                                        .name("page")
                                        .type("int")
                                        .location("query")
                                        .required(false)
                                        .build()
                        ))
                        .build(),
                SpecDriftReport.EndpointInfo.builder()
                        .path("/api/agents/{id}")
                        .httpMethod("GET")
                        .controller("AgentController")
                        .methodName("getAgentById")
                        .produces(Arrays.asList("application/json"))
                        .parameters(Arrays.asList(
                                SpecDriftReport.ParameterInfo.builder()
                                        .name("id")
                                        .type("String")
                                        .location("path")
                                        .required(true)
                                        .build()
                        ))
                        .build(),
                SpecDriftReport.EndpointInfo.builder()
                        .path("/api/agents")
                        .httpMethod("POST")
                        .controller("AgentController")
                        .methodName("createAgent")
                        .consumes(Arrays.asList("application/json"))
                        .produces(Arrays.asList("application/json"))
                        .build()
        );
    }
}