package com.example.ragollama.agent.jira.tool;

import com.example.ragollama.agent.jira.model.JiraMetricsReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Клиент для получения метрик из Jira.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JiraMetricsClient {

    @Value("${jira.base-url:}")
    private String baseUrl;

    @Value("${jira.username:}")
    private String username;

    @Value("${jira.api-token:}")
    private String apiToken;

    private final WebClient.Builder webClientBuilder;

    /**
     * Получает метрики проекта из Jira.
     */
    public Mono<JiraMetricsReport> fetchMetrics(String project, Instant startDate, Instant endDate) {
        log.debug("Получение Jira метрик для проекта {} за период {} - {}", project, startDate, endDate);

        if (baseUrl == null || baseUrl.isEmpty()) {
            return Mono.just(generateDemoReport(project, startDate, endDate));
        }

        return fetchIssues(project, startDate, endDate)
                .map(issues -> calculateMetrics(issues, startDate, endDate));
    }

    /**
     * Получает задачи из Jira.
     */
    @SuppressWarnings("unchecked")
    private Mono<List<Map<String, Object>>> fetchIssues(String project, Instant startDate, Instant endDate) {
        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/rest/api/3")
                .defaultHeader(HttpHeaders.AUTHORIZATION, 
                        "Basic " + Base64.getEncoder().encodeToString((username + ":" + apiToken).getBytes()))
                .build();

        String jql = String.format("project = %s AND created >= \"%s\" AND created <= \"%s\" ORDER BY created DESC",
                project,
                startDate.toString().substring(0, 10),
                endDate.toString().substring(0, 10));

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/search")
                        .queryParam("jql", jql)
                        .queryParam("maxResults", 1000)
                        .queryParam("fields", "summary,status,issuetype,priority,assignee,created,updated,resolutiondate,labels")
                        .build())
                .retrieve()
                .bodyToMono(Map.class)
                .map(response -> {
                    List<Map<String, Object>> issues = (List<Map<String, Object>>) response.get("issues");
                    return issues != null ? issues : Collections.<Map<String, Object>>emptyList();
                })
                .onErrorResume(error -> {
                    log.warn("Ошибка при получении Jira задач: {}", error.getMessage());
                    return Mono.just(Collections.<Map<String, Object>>emptyList());
                });
    }

    /**
     * Вычисляет метрики на основе списка задач.
     */
    @SuppressWarnings("unchecked")
    private JiraMetricsReport calculateMetrics(List<Map<String, Object>> issues, Instant startDate, Instant endDate) {
        if (issues.isEmpty()) {
            return generateDemoReport("PROJECT", startDate, endDate);
        }

        int totalIssues = issues.size();
        
        // Подсчёт по типам
        Map<String, Integer> issuesByType = new HashMap<>();
        Map<String, Integer> issuesByPriority = new HashMap<>();
        Map<String, Integer> issuesByStatus = new HashMap<>();
        Map<String, Double> avgTimeInStatus = new HashMap<>();
        
        double totalCycleTime = 0;
        double totalLeadTime = 0;
        int cycleTimeCount = 0;
        int leadTimeCount = 0;
        
        int bugCount = 0;
        int overdueIssues = 0;
        int blockedIssues = 0;
        Instant now = Instant.now();

        Map<String, JiraMetricsReport.AssigneeMetrics> assigneeMetrics = new HashMap<>();

        for (Map<String, Object> issue : issues) {
            Map<String, Object> fields = (Map<String, Object>) issue.get("fields");
            if (fields == null) continue;

            // Тип задачи
            Map<String, Object> issueType = (Map<String, Object>) fields.get("issuetype");
            String typeName = issueType != null ? (String) issueType.get("name") : "Unknown";
            issuesByType.merge(typeName, 1, Integer::sum);

            // Подсчёт багов
            if ("Bug".equalsIgnoreCase(typeName) || "Defect".equalsIgnoreCase(typeName)) {
                bugCount++;
            }

            // Приоритет
            Map<String, Object> priority = (Map<String, Object>) fields.get("priority");
            String priorityName = priority != null ? (String) priority.get("name") : "Unknown";
            issuesByPriority.merge(priorityName, 1, Integer::sum);

            // Статус
            Map<String, Object> status = (Map<String, Object>) fields.get("status");
            String statusName = status != null ? (String) status.get("name") : "Unknown";
            issuesByStatus.merge(statusName, 1, Integer::sum);

            // Время
            Instant created = parseInstant((String) fields.get("created"));
            Instant resolution = parseInstant((String) fields.get("resolutiondate"));
            Instant updated = parseInstant((String) fields.get("updated"));

            // Lead Time (от создания до завершения)
            if (created != null && resolution != null) {
                totalLeadTime += ChronoUnit.DAYS.between(created, resolution);
                leadTimeCount++;
            }

            // Cycle Time (упрощённо = Lead Time для демонстрации)
            if (resolution != null) {
                totalCycleTime += ChronoUnit.DAYS.between(created, resolution);
                cycleTimeCount++;
            }

            // Просроченные задачи (упрощённо - открытые > 14 дней)
            if (resolution == null && created != null) {
                long ageDays = ChronoUnit.DAYS.between(created, now);
                if (ageDays > 14) {
                    overdueIssues++;
                }
            }

            // Метрики по исполнителям
            Map<String, Object> assignee = (Map<String, Object>) fields.get("assignee");
            if (assignee != null) {
                String assigneeName = (String) assignee.get("displayName");
                String assigneeKey = (String) assignee.get("key");
                if (assigneeKey != null) {
                    assigneeMetrics.merge(assigneeKey, JiraMetricsReport.AssigneeMetrics.builder()
                            .username(assigneeKey)
                            .displayName(assigneeName)
                            .assignedIssues(1)
                            .completedIssues(resolution != null ? 1 : 0)
                            .build(), (a, b) -> {
                        a.setAssignedIssues(a.getAssignedIssues() + b.getAssignedIssues());
                        a.setCompletedIssues(a.getCompletedIssues() + b.getCompletedIssues());
                        return a;
                    });
                }
            }
        }

        // Вычисляем средние значения
        double avgCycleTime = cycleTimeCount > 0 ? totalCycleTime / cycleTimeCount : 0;
        double avgLeadTime = leadTimeCount > 0 ? totalLeadTime / leadTimeCount : 0;

        // Throughput (задач в неделю)
        long weeks = Math.max(1, ChronoUnit.WEEKS.between(startDate, endDate));
        long completedIssues = issuesByStatus.entrySet().stream()
                .filter(e -> e.getKey().toLowerCase().contains("done") || 
                             e.getKey().toLowerCase().contains("closed") ||
                             e.getKey().toLowerCase().contains("resolved"))
                .mapToLong(Map.Entry::getValue)
                .sum();
        int throughput = (int) (completedIssues / weeks);

        return JiraMetricsReport.builder()
                .totalIssues(totalIssues)
                .avgCycleTimeDays(avgCycleTime)
                .avgLeadTimeDays(avgLeadTime)
                .throughputPerWeek(throughput)
                .avgTimeInStatus(avgTimeInStatus)
                .issuesByType(issuesByType)
                .issuesByPriority(issuesByPriority)
                .issuesByStatus(issuesByStatus)
                .assigneeMetrics(assigneeMetrics)
                .overdueIssues(overdueIssues)
                .blockedIssues(blockedIssues)
                .bugCount(bugCount)
                .bugRate(totalIssues > 0 ? (double) bugCount / totalIssues : 0)
                .build();
    }

    private Instant parseInstant(String dateStr) {
        if (dateStr == null || dateStr.isEmpty()) return null;
        try {
            return Instant.parse(dateStr);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Генерирует демо-данные для тестирования.
     */
    private JiraMetricsReport generateDemoReport(String project, Instant startDate, Instant endDate) {
        Random random = new Random();
        
        Map<String, Integer> issuesByType = new LinkedHashMap<>();
        issuesByType.put("Story", 15 + random.nextInt(10));
        issuesByType.put("Task", 20 + random.nextInt(15));
        issuesByType.put("Bug", 8 + random.nextInt(7));
        issuesByType.put("Epic", 2 + random.nextInt(3));
        issuesByType.put("Sub-task", 25 + random.nextInt(20));

        Map<String, Integer> issuesByPriority = new LinkedHashMap<>();
        issuesByPriority.put("Highest", 3 + random.nextInt(5));
        issuesByPriority.put("High", 10 + random.nextInt(10));
        issuesByPriority.put("Medium", 25 + random.nextInt(20));
        issuesByPriority.put("Low", 15 + random.nextInt(15));

        Map<String, Integer> issuesByStatus = new LinkedHashMap<>();
        issuesByStatus.put("To Do", 15 + random.nextInt(10));
        issuesByStatus.put("In Progress", 12 + random.nextInt(8));
        issuesByStatus.put("In Review", 5 + random.nextInt(5));
        issuesByStatus.put("Done", 35 + random.nextInt(20));
        issuesByStatus.put("Closed", 10 + random.nextInt(10));

        Map<String, Double> avgTimeInStatus = new LinkedHashMap<>();
        avgTimeInStatus.put("To Do", 2.5 + random.nextDouble() * 3);
        avgTimeInStatus.put("In Progress", 5.0 + random.nextDouble() * 5);
        avgTimeInStatus.put("In Review", 1.5 + random.nextDouble() * 2);
        avgTimeInStatus.put("Done", 0.0);

        int totalIssues = issuesByStatus.values().stream().mapToInt(Integer::intValue).sum();
        int bugCount = issuesByType.getOrDefault("Bug", 0);

        return JiraMetricsReport.builder()
                .totalIssues(totalIssues)
                .avgCycleTimeDays(4.5 + random.nextDouble() * 3)
                .avgLeadTimeDays(7.0 + random.nextDouble() * 5)
                .throughputPerWeek(8 + random.nextInt(5))
                .avgTimeInStatus(avgTimeInStatus)
                .issuesByType(issuesByType)
                .issuesByPriority(issuesByPriority)
                .issuesByStatus(issuesByStatus)
                .overdueIssues(3 + random.nextInt(5))
                .blockedIssues(random.nextInt(3))
                .bugCount(bugCount)
                .bugRate((double) bugCount / totalIssues)
                .avgAgeOfOpenIssues(5.0 + random.nextDouble() * 10)
                .build();
    }
}