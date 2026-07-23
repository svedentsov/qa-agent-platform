package com.svedentsov.qa.agent.openapi.tool;

import com.svedentsov.qa.agent.openapi.model.EndpointInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.result.method.RequestMappingInfo;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.stream.Stream;

@Slf4j
@Service
public class SpringEndpointInspector {

    private final ObjectProvider<RequestMappingHandlerMapping> handlerMappingProvider;

    public SpringEndpointInspector(
            @Qualifier("requestMappingHandlerMapping")
            ObjectProvider<RequestMappingHandlerMapping> handlerMappingProvider
    ) {
        this.handlerMappingProvider = handlerMappingProvider;
    }

    public List<EndpointInfo> getImplementedEndpoints() {
        RequestMappingHandlerMapping handlerMapping = handlerMappingProvider.getIfAvailable();
        if (handlerMapping == null) {
            log.debug("RequestMappingHandlerMapping is unavailable; endpoint inspection is skipped");
            return List.of();
        }

        // Исключаем системные эндпоинты Spring Boot (actuator, error)
        List<String> excludedPrefixes = List.of("/error", "/actuator");

        return handlerMapping.getHandlerMethods().entrySet().stream()
                .flatMap(entry -> {
                    RequestMappingInfo mappingInfo = entry.getKey();
                    return createEndpointInfoStream(mappingInfo);
                })
                .filter(endpoint -> excludedPrefixes.stream().noneMatch(prefix -> endpoint.path().startsWith(prefix)))
                .distinct()
                .toList();
    }

    private Stream<EndpointInfo> createEndpointInfoStream(RequestMappingInfo mappingInfo) {
        // Один @RequestMapping может определять несколько путей или методов
        return mappingInfo.getPatternsCondition().getPatterns().stream()
                .flatMap(path -> mappingInfo.getMethodsCondition().getMethods().stream()
                        .map(method -> new EndpointInfo(path.getPatternString(), HttpMethod.valueOf(method.name())))
                );
    }
}
