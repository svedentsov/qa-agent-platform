package com.svedentsov.qa.agent.sdlc.api;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.AssistantWorkflowBridge;
import com.svedentsov.qa.agent.sdlc.api.dto.SdlcRequest;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowPort;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/sdlc")
@RequiredArgsConstructor
@Tag(name = "SDLC-оркестратор", description = "Единый языковой интерфейс для управления QA-процессами")
public class SdlcController {

    private final AssistantWorkflowPort workflowPort;

    @PostMapping("/execute")
    @Operation(summary = "Выполнить высокоуровневую SDLC-задачу",
            description = "Принимает задачу на естественном языке (например, 'провести полный аудит безопасности'). ИИ-планировщик сам выберет и запустит необходимые инструменты или конвейеры.")
    public Mono<List<AgentResult>> executeSdlcGoal(@Valid @RequestBody SdlcRequest request) {
        return AssistantWorkflowBridge.invoke(workflowPort, request.goal(), request.toAgentContext());
    }
}
