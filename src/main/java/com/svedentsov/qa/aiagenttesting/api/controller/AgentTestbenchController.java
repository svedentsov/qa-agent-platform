package com.svedentsov.qa.aiagenttesting.api.controller;

import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.AgentCatalogGroupDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.BaselineApproveRequest;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.BaselineDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.CompareRunsRequest;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.CompareRunsResponse;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ProgressEventDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.RunCreateRequest;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.RunSetCreateRequest;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.RunSetResponse;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ScenarioDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ScenarioPackageDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.ScenarioVersionDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.aiagenttesting.application.service.AgentTestbenchProgressService;
import com.svedentsov.qa.aiagenttesting.application.service.AgentTestbenchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/agent-testbench")
@RequiredArgsConstructor
@Tag(name = "Стенд тестирования агентов", description = "Стенд тестирования ИИ-агентов, сценариев, проверок качества и базовых версий")
public class AgentTestbenchController {

    private final AgentTestbenchService testbenchService;
    private final AgentTestbenchProgressService progressService;

    @GetMapping("/agents/catalog")
    @Operation(summary = "Получить каталог агентов для стенда")
    public List<AgentCatalogGroupDto> getCatalog(@RequestParam(required = false) String activeAgentName) {
        return testbenchService.getCatalog(activeAgentName);
    }

    @GetMapping("/scenario-packages")
    @Operation(summary = "Получить пакеты сценариев")
    public Flux<ScenarioPackageDto> getPackages(@RequestParam(required = false) String agentName) {
        return testbenchService.getPackages(agentName);
    }

    @GetMapping("/scenario-packages/{packageId}/scenarios")
    @Operation(summary = "Получить сценарии пакета")
    public Flux<ScenarioDto> getScenarios(
            @PathVariable UUID packageId,
            @RequestParam(required = false) String agentName
    ) {
        return testbenchService.getScenarios(packageId, agentName);
    }

    @GetMapping("/scenarios/{scenarioId}/versions")
    @Operation(summary = "Получить версии сценария")
    public Flux<ScenarioVersionDto> getVersions(@PathVariable UUID scenarioId) {
        return testbenchService.getVersions(scenarioId);
    }

    @GetMapping("/scenario-versions/{versionId}")
    @Operation(summary = "Получить версию сценария")
    public Mono<ResponseEntity<ScenarioVersionDto>> getVersion(@PathVariable UUID versionId) {
        return testbenchService.getVersion(versionId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/runs")
    @Operation(summary = "Создать и запустить прогон")
    public Mono<ResponseEntity<TestbenchRunDto>> createRun(
            @RequestBody RunCreateRequest request,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId
    ) {
        return testbenchService.createRun(request, userId)
                .doOnNext(run -> testbenchService.executeRunAsync(run.runId()))
                .map(run -> ResponseEntity.accepted().body(run));
    }

    @GetMapping("/runs/{runId}")
    @Operation(summary = "Получить прогон")
    public Mono<ResponseEntity<TestbenchRunDto>> getRun(@PathVariable UUID runId) {
        return testbenchService.getRun(runId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/runs")
    @Operation(summary = "Получить историю прогонов")
    public Flux<TestbenchRunDto> getRuns(
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) UUID scenarioId,
            @RequestParam(defaultValue = "10") int limit
    ) {
        return testbenchService.getRuns(agentName, scenarioId, limit);
    }

    @PostMapping("/run-sets")
    @Operation(summary = "Создать и запустить набор сценариев")
    public Mono<ResponseEntity<RunSetResponse>> createRunSet(
            @RequestBody RunSetCreateRequest request,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId
    ) {
        return testbenchService.createRunSet(request, userId)
                .map(response -> ResponseEntity.accepted().body(response));
    }

    @PostMapping("/runs/compare")
    @Operation(summary = "Сравнить два прогона")
    public Mono<CompareRunsResponse> compareRuns(@RequestBody CompareRunsRequest request) {
        return testbenchService.compareRuns(request.leftRunId(), request.rightRunId());
    }

    @PostMapping("/baselines")
    @Operation(summary = "Утвердить базовую версию для успешного прогона")
    public Mono<BaselineDto> approveBaseline(
            @RequestBody BaselineApproveRequest request,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId
    ) {
        return testbenchService.approveBaseline(request.runId(), userId);
    }

    @GetMapping("/baselines/current")
    @Operation(summary = "Получить текущую активную базовую версию")
    public Mono<ResponseEntity<BaselineDto>> getCurrentBaseline(
            @RequestParam String agentName,
            @RequestParam UUID scenarioId
    ) {
        return testbenchService.getCurrentBaseline(agentName, scenarioId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping(value = "/runs/{runId}/events", produces = "text/event-stream")
    @Operation(summary = "Передавать live-прогресс прогона")
    public Flux<ServerSentEvent<ProgressEventDto>> streamRunEvents(@PathVariable UUID runId) {
        ServerSentEvent<ProgressEventDto> connected = ServerSentEvent.<ProgressEventDto>builder()
                .event("connected")
                .data(new ProgressEventDto(runId, null, "CONNECTED", "CONNECTED", 0, "SSE-соединение установлено", OffsetDateTime.now()))
                .build();

        Flux<ServerSentEvent<ProgressEventDto>> heartbeat = Flux.interval(Duration.ofSeconds(15))
                .map(sequence -> ServerSentEvent.<ProgressEventDto>builder()
                        .event("heartbeat")
                        .comment("heartbeat " + sequence)
                        .build());

        Flux<ServerSentEvent<ProgressEventDto>> events = progressService.subscribeToRun(runId)
                .map(event -> ServerSentEvent.<ProgressEventDto>builder()
                        .event(event.status())
                        .id(event.runId() + "-" + event.timestamp().toInstant().toEpochMilli())
                        .data(event)
                        .build());

        return Flux.concat(Flux.just(connected), events.mergeWith(heartbeat))
                .doOnCancel(() -> log.debug("Agent testbench SSE closed: runId={}", runId));
    }
}
