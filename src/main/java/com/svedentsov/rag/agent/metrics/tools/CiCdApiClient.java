package com.svedentsov.rag.agent.metrics.tools;

import com.svedentsov.rag.agent.metrics.model.DoraMaturityLevel;
import com.svedentsov.rag.agent.metrics.model.DoraMetrics;
import com.svedentsov.rag.agent.metrics.model.PipelineMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Клиент для взаимодействия с CI/CD системами (GitLab CI, GitHub Actions, Jenkins).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CiCdApiClient {

    @Value("${cicd.provider:gitlab}")
    private String provider;

    @Value("${cicd.base-url:}")
    private String baseUrl;

    @Value("${cicd.token:}")
    private String apiToken;

    private final WebClient.Builder webClientBuilder;

    /**
     * Получает DORA метрики для проекта.
     *
     * @param project   идентификатор проекта
     * @param startDate начало периода
     * @param endDate   конец периода
     * @return DORA метрики
     */
    public Mono<DoraMetrics> fetchDoraMetrics(String project, Instant startDate, Instant endDate) {
        log.debug("Получение DORA метрик для проекта {} за период {} - {}", project, startDate, endDate);

        return fetchPipelines(project, startDate, endDate)
                .collectList()
                .map(pipelines -> calculateDoraMetrics(pipelines, startDate, endDate));
    }

    /**
     * Получает список пайплайнов за период.
     *
     * @param project   идентификатор проекта
     * @param startDate начало периода
     * @param endDate   конец периода
     * @return поток пайплайнов
     */
    public Flux<PipelineMetrics> fetchPipelines(String project, Instant startDate, Instant endDate) {
        switch (provider.toLowerCase()) {
            case "gitlab":
                return fetchGitLabPipelines(project, startDate, endDate);
            case "github":
                return fetchGitHubWorkflows(project, startDate, endDate);
            case "jenkins":
                return fetchJenkinsBuilds(project, startDate, endDate);
            default:
                return Flux.empty();
        }
    }

    /**
     * Получает пайплайны из GitLab CI.
     */
    private Flux<PipelineMetrics> fetchGitLabPipelines(String project, Instant startDate, Instant endDate) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return Flux.empty();
        }

        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/api/v4/projects/" + encodeProjectId(project))
                .defaultHeader("PRIVATE-TOKEN", apiToken)
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/pipelines")
                        .queryParam("created_after", startDate.toString())
                        .queryParam("created_before", endDate.toString())
                        .queryParam("per_page", 100)
                        .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .map(this::mapGitLabPipeline);
    }

    /**
     * Получает workflows из GitHub Actions.
     */
    private Flux<PipelineMetrics> fetchGitHubWorkflows(String project, Instant startDate, Instant endDate) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return Flux.empty();
        }

        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/repos/" + project + "/actions")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiToken)
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/runs")
                        .queryParam("created", startDate.toString() + ".." + endDate.toString())
                        .queryParam("per_page", 100)
                        .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .map(this::mapGitHubWorkflow);
    }

    /**
     * Получает builds из Jenkins.
     */
    private Flux<PipelineMetrics> fetchJenkinsBuilds(String project, Instant startDate, Instant endDate) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return Flux.empty();
        }

        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/job/" + project)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiToken)
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/json")
                        .queryParam("tree", "builds[number,result,timestamp,duration,displayName]")
                        .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .map(this::mapJenkinsBuild);
    }

    /**
     * Вычисляет DORA метрики на основе списка пайплайнов.
     */
    private DoraMetrics calculateDoraMetrics(List<PipelineMetrics> pipelines, Instant startDate, Instant endDate) {
        if (pipelines.isEmpty()) {
            return DoraMetrics.builder()
                    .deploymentFrequency(0)
                    .leadTimeForChanges(0)
                    .meanTimeToRecovery(0)
                    .changeFailureRate(0)
                    .totalDeployments(0)
                    .failedDeployments(0)
                    .maturityLevel(DoraMaturityLevel.LOW)
                    .score(0)
                    .build();
        }

        long periodDays = Duration.between(startDate, endDate).toDays();
        if (periodDays == 0) periodDays = 1;

        // Deployment Frequency
        long successfulDeploys = pipelines.stream()
                .filter(p -> p.getStatus() == PipelineMetrics.PipelineStatus.SUCCESS)
                .count();
        double deploymentFrequency = (double) successfulDeploys / periodDays;

        // Lead Time (среднее время пайплайна)
        long avgLeadTime = (long) pipelines.stream()
                .filter(p -> p.getDurationSeconds() > 0)
                .mapToLong(PipelineMetrics::getDurationSeconds)
                .average()
                .orElse(0);

        // Failed deployments
        long failedDeploys = pipelines.stream()
                .filter(p -> p.getStatus() == PipelineMetrics.PipelineStatus.FAILED)
                .count();

        // Change Failure Rate
        double changeFailureRate = pipelines.isEmpty() ? 0 : (double) failedDeploys / pipelines.size();

        // MTTR (среднее время восстановления) - упрощённая реализация
        long mttr = estimateMttr(pipelines);

        DoraMetrics metrics = DoraMetrics.builder()
                .deploymentFrequency(deploymentFrequency)
                .leadTimeForChanges(avgLeadTime)
                .meanTimeToRecovery(mttr)
                .changeFailureRate(changeFailureRate)
                .totalDeployments(pipelines.size())
                .failedDeployments((int) failedDeploys)
                .build();

        metrics.setMaturityLevel(metrics.calculateMaturityLevel());

        return metrics;
    }

    /**
     * Оценивает MTTR на основе пайплайнов.
     */
    private long estimateMttr(List<PipelineMetrics> pipelines) {
        // Упрощённая оценка: время между failed и следующим успешным пайплайном
        long totalRecoveryTime = 0;
        int recoveryCount = 0;

        for (int i = 0; i < pipelines.size() - 1; i++) {
            PipelineMetrics current = pipelines.get(i);
            PipelineMetrics next = pipelines.get(i + 1);

            if (current.getStatus() == PipelineMetrics.PipelineStatus.FAILED &&
                    next.getStatus() == PipelineMetrics.PipelineStatus.SUCCESS &&
                    current.getEndTime() != null && next.getStartTime() != null) {

                totalRecoveryTime += Duration.between(current.getEndTime(), next.getStartTime()).getSeconds();
                recoveryCount++;
            }
        }

        return recoveryCount > 0 ? totalRecoveryTime / recoveryCount : 0;
    }

    /**
     * Маппит GitLab pipeline в PipelineMetrics.
     */
    @SuppressWarnings("unchecked")
    private PipelineMetrics mapGitLabPipeline(Map<String, Object> data) {
        return PipelineMetrics.builder()
                .pipelineId(String.valueOf(data.get("id")))
                .name((String) data.get("ref"))
                .status(mapGitLabStatus((String) data.get("status")))
                .startTime(parseInstant((String) data.get("created_at")))
                .endTime(parseInstant((String) data.get("finished_at")))
                .durationSeconds(data.get("duration") != null ? ((Number) data.get("duration")).longValue() : 0)
                .branch((String) data.get("ref"))
                .commitSha((String) data.get("sha"))
                .webUrl((String) data.get("web_url"))
                .build();
    }

    /**
     * Маппит GitHub workflow в PipelineMetrics.
     */
    @SuppressWarnings("unchecked")
    private PipelineMetrics mapGitHubWorkflow(Map<String, Object> data) {
        return PipelineMetrics.builder()
                .pipelineId(String.valueOf(data.get("id")))
                .name((String) data.get("name"))
                .status(mapGitHubStatus((String) data.get("status"), (String) data.get("conclusion")))
                .startTime(parseInstant((String) data.get("created_at")))
                .endTime(parseInstant((String) data.get("updated_at")))
                .branch((String) data.get("head_branch"))
                .commitSha((String) data.get("head_sha"))
                .build();
    }

    /**
     * Маппит Jenkins build в PipelineMetrics.
     */
    @SuppressWarnings("unchecked")
    private PipelineMetrics mapJenkinsBuild(Map<String, Object> data) {
        long timestamp = data.get("timestamp") != null ? ((Number) data.get("timestamp")).longValue() : 0;
        long duration = data.get("duration") != null ? ((Number) data.get("duration")).longValue() : 0;

        return PipelineMetrics.builder()
                .pipelineId((String) data.get("number"))
                .name((String) data.get("displayName"))
                .status(mapJenkinsStatus((String) data.get("result")))
                .startTime(Instant.ofEpochMilli(timestamp))
                .endTime(Instant.ofEpochMilli(timestamp + duration))
                .durationSeconds(duration / 1000)
                .build();
    }

    private PipelineMetrics.PipelineStatus mapGitLabStatus(String status) {
        if (status == null) return PipelineMetrics.PipelineStatus.PENDING;
        switch (status.toLowerCase()) {
            case "success":
                return PipelineMetrics.PipelineStatus.SUCCESS;
            case "failed":
                return PipelineMetrics.PipelineStatus.FAILED;
            case "running":
                return PipelineMetrics.PipelineStatus.RUNNING;
            case "pending":
                return PipelineMetrics.PipelineStatus.PENDING;
            case "canceled":
                return PipelineMetrics.PipelineStatus.CANCELLED;
            case "skipped":
                return PipelineMetrics.PipelineStatus.SKIPPED;
            default:
                return PipelineMetrics.PipelineStatus.PENDING;
        }
    }

    private PipelineMetrics.PipelineStatus mapGitHubStatus(String status, String conclusion) {
        if ("completed".equals(status)) {
            if ("success".equals(conclusion)) return PipelineMetrics.PipelineStatus.SUCCESS;
            if ("failure".equals(conclusion)) return PipelineMetrics.PipelineStatus.FAILED;
            if ("cancelled".equals(conclusion)) return PipelineMetrics.PipelineStatus.CANCELLED;
            if ("skipped".equals(conclusion)) return PipelineMetrics.PipelineStatus.SKIPPED;
        }
        if ("in_progress".equals(status)) return PipelineMetrics.PipelineStatus.RUNNING;
        if ("queued".equals(status)) return PipelineMetrics.PipelineStatus.PENDING;
        return PipelineMetrics.PipelineStatus.PENDING;
    }

    private PipelineMetrics.PipelineStatus mapJenkinsStatus(String result) {
        if (result == null) return PipelineMetrics.PipelineStatus.RUNNING;
        switch (result.toUpperCase()) {
            case "SUCCESS":
                return PipelineMetrics.PipelineStatus.SUCCESS;
            case "FAILURE":
                return PipelineMetrics.PipelineStatus.FAILED;
            case "ABORTED":
                return PipelineMetrics.PipelineStatus.CANCELLED;
            case "NOT_BUILT":
                return PipelineMetrics.PipelineStatus.SKIPPED;
            default:
                return PipelineMetrics.PipelineStatus.PENDING;
        }
    }

    private Instant parseInstant(String dateStr) {
        if (dateStr == null || dateStr.isEmpty()) return null;
        try {
            return Instant.parse(dateStr);
        } catch (Exception e) {
            return null;
        }
    }

    private String encodeProjectId(String project) {
        return project.replace("/", "%2F");
    }
}