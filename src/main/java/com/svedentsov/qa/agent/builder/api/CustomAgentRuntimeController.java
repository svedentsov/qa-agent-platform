package com.svedentsov.qa.agent.builder.api;

import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestRequest;
import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestResponse;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/custom-agents")
@RequiredArgsConstructor
@Tag(name = "Среда выполнения пользовательского агента", description = "Среда выполнения для пользовательских агентов из конструктора")
public class CustomAgentRuntimeController {

    private final CustomAgentRuntimeService runtimeService;

    @PostMapping("/test")
    @Operation(summary = "Запустить пользовательского агента через локальную LLM")
    public Mono<CustomAgentTestResponse> test(@Valid @RequestBody CustomAgentTestRequest request) {
        return runtimeService.test(request);
    }
}
