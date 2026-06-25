package com.svedentsov.qa.agent.openapi.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.openapi.model.EndpointInfo;
import com.svedentsov.qa.agent.openapi.model.SpecDrift;
import com.svedentsov.qa.agent.openapi.tool.SpringEndpointInspector;
import com.svedentsov.qa.agent.openapi.tools.OpenApiSpecParser;
import io.swagger.v3.oas.models.OpenAPI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.TESTING,
        tags = {"openapi", "spec-drift", "contract-validation"},
        promptTemplateName = "spec-drift-sentinel"
)
@RequiredArgsConstructor
public class SpecDriftSentinelAgent implements ToolAgent {

    private final OpenApiSpecParser specParser;
    private final SpringEndpointInspector endpointInspector;

    @Override
    public String getName() {
        return "spec-drift-sentinel";
    }

    @Override
    public String getDescription() {
        return "Обнаруживает расхождения между OpenAPI спецификацией и реализованными в коде эндпоинтами.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("specUrl") || context.payload().containsKey("specContent");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            OpenAPI openAPI = getOpenApi(context);
            Set<EndpointInfo> specEndpoints = new HashSet<>(specParser.extractEndpoints(openAPI));
            Set<EndpointInfo> codeEndpoints = new HashSet<>(endpointInspector.getImplementedEndpoints());

            Set<EndpointInfo> missingInCode = new HashSet<>(specEndpoints);
            missingInCode.removeAll(codeEndpoints);

            Set<EndpointInfo> missingInSpec = new HashSet<>(codeEndpoints);
            missingInSpec.removeAll(specEndpoints);

            List<SpecDrift> drifts = new ArrayList<>();
            missingInCode.forEach(ep -> drifts.add(new SpecDrift(ep, SpecDrift.DriftType.MISSING_IN_CODE)));
            missingInSpec.forEach(ep -> drifts.add(new SpecDrift(ep, SpecDrift.DriftType.MISSING_IN_SPEC)));

            String summary = String.format("Анализ спецификации завершен. Найдено %d расхождений: %d отсутствуют в коде, %d отсутствуют в спецификации.",
                    drifts.size(), missingInCode.size(), missingInSpec.size());
            log.info(summary);

            return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of(
                    "drifts", drifts.stream().map(this::toSerializableDrift).toList()
            ));
        });
    }

    private Map<String, Object> toSerializableDrift(SpecDrift drift) {
        EndpointInfo endpoint = drift.endpoint();
        return Map.of(
                "path", endpoint.path(),
                "method", endpoint.method() == null ? "" : endpoint.method().toString(),
                "driftType", drift.driftType().name()
        );
    }

    private OpenAPI getOpenApi(AgentContext context) {
        String specUrl = (String) context.payload().get("specUrl");
        if (specUrl != null) {
            return specParser.parseFromUrl(specUrl);
        }
        String specContent = (String) context.payload().get("specContent");
        return specParser.parseFromContent(specContent);
    }
}
