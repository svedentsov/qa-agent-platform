package com.svedentsov.qa.agentops.api.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import com.svedentsov.qa.agentops.api.dto.request.ObservabilityExportRequest;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.application.service.DashboardExportService;
import com.svedentsov.qa.agentops.application.service.ObservabilityDashboardService;
import com.svedentsov.qa.shared.metrics.MetricService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/observability")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "AgentOps Observability Export", description = "API for exporting observability dashboard data")
public class ObservabilityExportController {

    private final ObservabilityDashboardService dashboardService;
    private final DashboardExportService exportService;
    private final ObjectMapper objectMapper;
    private final MetricService metricService;

    @GetMapping("/cost-performance/export")
    @Operation(summary = "Export observability dashboard")
    public Mono<ResponseEntity<byte[]>> exportCostPerformance(
            @Parameter(description = "Period start")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @Parameter(description = "Period end")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @Parameter(description = "Compare period start")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @Parameter(description = "Compare period end")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @Parameter(description = "Granularity: hour|day|week")
            @RequestParam(defaultValue = "day") String granularity,
            @Parameter(description = "Project id")
            @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Agent group filter")
            @RequestParam(required = false) String agentGroup,
            @Parameter(description = "Model filter")
            @RequestParam(required = false) String model,
            @Parameter(description = "Format: csv|json|xlsx|pdf")
            @RequestParam(defaultValue = "csv") String format,
            ServerWebExchange exchange
    ) {
        String requestId = exchange.getRequest().getId();
        CostPerformanceQuery query = CostPerformanceQuery.builder()
                .start(start)
                .end(end)
                .compareStart(compareStart)
                .compareEnd(compareEnd)
                .granularity(granularity)
                .projectId(projectId)
                .agentGroup(agentGroup)
                .model(model)
                .build();

        log.info("AgentOps export request: requestId={}, format={}, start={}, end={}, projectId={}",
                requestId, format, start, end, projectId);

        return dashboardService.getCostPerformanceDashboard(query)
                .map(response -> buildExportResponse(response, format))
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("AgentOps export bad request: requestId={}, reason={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/cost-performance/export", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/export")
    @Operation(summary = "Export observability dashboard using request payload")
    public Mono<ResponseEntity<byte[]>> exportCostPerformancePost(
            @RequestBody ObservabilityExportRequest request,
            ServerWebExchange exchange
    ) {
        String requestId = exchange.getRequest().getId();
        String granularity = request.granularity() == null || request.granularity().isBlank() ? "day" : request.granularity();
        String format = request.format() == null || request.format().isBlank() ? "csv" : request.format();

        CostPerformanceQuery query = CostPerformanceQuery.builder()
                .start(request.start())
                .end(request.end())
                .compareStart(request.compareStart())
                .compareEnd(request.compareEnd())
                .granularity(granularity)
                .projectId(request.projectId())
                .agentGroup(request.agentGroup())
                .model(request.model())
                .build();

        log.info("AgentOps export POST request: requestId={}, format={}, start={}, end={}, projectId={}",
                requestId, format, request.start(), request.end(), request.projectId());

        return dashboardService.getCostPerformanceDashboard(query)
                .map(response -> buildExportResponse(response, format))
                .doOnError(IllegalArgumentException.class, e ->
                {
                    log.warn("AgentOps export POST bad request: requestId={}, reason={}", requestId, e.getMessage());
                    metricService.incrementAgentOpsError("/export", 400);
                })
                .onErrorResume(IllegalArgumentException.class, e -> Mono.just(ResponseEntity.badRequest().build()));
    }

    private ResponseEntity<byte[]> buildExportResponse(CostPerformanceDashboardResponse response, String format) {
        if ("json".equalsIgnoreCase(format)) {
            try {
                byte[] payload = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(response);
                return buildDownloadResponse(payload, "agentops-observability.json", MediaType.APPLICATION_JSON);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Failed to serialize export payload to JSON", e);
            }
        }
        if ("csv".equalsIgnoreCase(format)) {
            String csv = exportService.toCsv(response);
            byte[] payload = csv.getBytes(StandardCharsets.UTF_8);
            return buildDownloadResponse(payload, "agentops-observability.csv", MediaType.valueOf("text/csv"));
        }
        if ("xlsx".equalsIgnoreCase(format)) {
            byte[] payload = exportService.toXlsx(response);
            return buildDownloadResponse(
                    payload,
                    "agentops-observability.xlsx",
                    MediaType.valueOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
            );
        }
        if ("pdf".equalsIgnoreCase(format)) {
            byte[] payload = exportService.toPdf(response);
            return buildDownloadResponse(payload, "agentops-observability.pdf", MediaType.APPLICATION_PDF);
        }
        throw new IllegalArgumentException("Unsupported format: " + format);
    }

    private ResponseEntity<byte[]> buildDownloadResponse(byte[] payload, String filename, MediaType mediaType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(mediaType);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        headers.setContentLength(payload.length);
        return ResponseEntity.ok().headers(headers).body(payload);
    }
}
