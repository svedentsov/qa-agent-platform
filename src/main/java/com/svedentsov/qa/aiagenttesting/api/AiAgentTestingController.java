package com.svedentsov.qa.aiagenttesting.api;

import com.svedentsov.qa.aiagenttesting.api.dto.AiAgentTestingOverviewDtos.OverviewDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AiAgentTestingRunDtos.RunCompareDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AiAgentTestingRunDtos.RunDetailDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AiAgentTestingRunDtos.ScenarioCatalogDto;
import com.svedentsov.qa.aiagenttesting.application.AiAgentTestingOverviewService;
import com.svedentsov.qa.aiagenttesting.application.AiAgentTestingRunDetailService;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.BaselineDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai-agent-testing")
@RequiredArgsConstructor
@Tag(name = "AI Agent Testing", description = "Обзорный центр тестирования AI-агентов")
public class AiAgentTestingController {

    private final AiAgentTestingOverviewService overviewService;
    private final AiAgentTestingRunDetailService runDetailService;

    @GetMapping("/overview")
    @Operation(summary = "Получить данные обзорной страницы AI Agent Testing")
    public Mono<OverviewDto> getOverview(@RequestParam(defaultValue = "12") int limit) {
        return overviewService.getOverview(limit);
    }

    @GetMapping("/runs/{runId}")
    @Operation(summary = "Получить детальную карточку прогона AI-агента")
    public Mono<ResponseEntity<RunDetailDto>> getRunDetail(@PathVariable UUID runId) {
        return runDetailService.getRunDetail(runId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/runs/compare")
    @Operation(summary = "Сравнить два прогона AI-агента")
    public Mono<ResponseEntity<RunCompareDto>> compareRuns(
            @RequestParam UUID leftRunId,
            @RequestParam UUID rightRunId
    ) {
        return runDetailService.compareRuns(leftRunId, rightRunId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/scenarios")
    @Operation(summary = "Получить каталог сценариев тестирования AI-агентов")
    public Mono<ScenarioCatalogDto> getScenarioCatalog(@RequestParam(required = false) String agentName) {
        return runDetailService.getScenarioCatalog(agentName);
    }

    @PostMapping("/runs/{runId}/rerun")
    @Operation(summary = "Повторить прогон AI-агента")
    public Mono<ResponseEntity<TestbenchRunDto>> rerun(
            @PathVariable UUID runId,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId
    ) {
        return runDetailService.rerun(runId, userId)
                .map(run -> ResponseEntity.accepted().body(run))
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/runs/{runId}/baseline")
    @Operation(summary = "Утвердить прогон как baseline")
    public Mono<BaselineDto> approveBaseline(
            @PathVariable UUID runId,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId
    ) {
        return runDetailService.approveBaseline(runId, userId);
    }
}
