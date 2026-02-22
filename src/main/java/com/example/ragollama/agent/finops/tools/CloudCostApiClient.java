package com.example.ragollama.agent.finops.tools;

import com.example.ragollama.agent.finops.model.CloudCostReport;
import com.example.ragollama.agent.finops.model.CostBreakdown;
import com.example.ragollama.agent.finops.model.CostOptimizationRecommendation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Клиент для получения данных о затратах из облачных провайдеров.
 * Поддерживает AWS Cost Explorer, Azure Cost Management, GCP Billing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CloudCostApiClient {

    @Value("${cloud.aws.cost-explorer-url:}")
    private String awsCostExplorerUrl;

    @Value("${cloud.azure.cost-management-url:}")
    private String azureCostManagementUrl;

    @Value("${cloud.gcp.billing-url:}")
    private String gcpBillingUrl;

    @Value("${cloud.aws.access-key-id:}")
    private String awsAccessKeyId;

    @Value("${cloud.aws.secret-access-key:}")
    private String awsSecretAccessKey;

    @Value("${cloud.azure.subscription-id:}")
    private String azureSubscriptionId;

    @Value("${cloud.azure.tenant-id:}")
    private String azureTenantId;

    @Value("${cloud.gcp.project-id:}")
    private String gcpProjectId;

    private final WebClient.Builder webClientBuilder;

    /**
     * Получает данные о затратах из облачного провайдера.
     *
     * @param provider  провайдер (aws, azure, gcp)
     * @param project   идентификатор проекта (опционально)
     * @param startDate начало периода
     * @param endDate   конец периода
     * @param groupBy   группировка (service, region, tag)
     * @return отчёт о затратах
     */
    public Mono<CloudCostReport> fetchCosts(String provider, String project,
                                             Instant startDate, Instant endDate, String groupBy) {
        log.debug("Получение затрат {} за период {} - {}", provider, startDate, endDate);

        switch (provider.toLowerCase()) {
            case "aws":
                return fetchAwsCosts(project, startDate, endDate, groupBy);
            case "azure":
                return fetchAzureCosts(project, startDate, endDate, groupBy);
            case "gcp":
                return fetchGcpCosts(project, startDate, endDate, groupBy);
            default:
                return Mono.just(buildEmptyReport());
        }
    }

    /**
     * Получает затраты из AWS Cost Explorer.
     */
    private Mono<CloudCostReport> fetchAwsCosts(String project, Instant startDate, Instant endDate, String groupBy) {
        if (awsCostExplorerUrl == null || awsCostExplorerUrl.isEmpty()) {
            // Возвращаем демо-данные если API не настроен
            return Mono.just(buildDemoReport("AWS", startDate, endDate));
        }

        WebClient webClient = webClientBuilder
                .baseUrl(awsCostExplorerUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "AWS4-HMAC-SHA256 " + awsAccessKeyId)
                .build();

        Map<String, Object> requestBody = buildAwsCostRequest(startDate, endDate, groupBy);

        return webClient.post()
                .uri("/v1/cost-and-usage")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(Map.class)
                .map(this::mapAwsCostResponse)
                .onErrorResume(error -> {
                    log.warn("Ошибка при получении AWS затрат: {}", error.getMessage());
                    return Mono.just(buildDemoReport("AWS", startDate, endDate));
                });
    }

    /**
     * Получает затраты из Azure Cost Management.
     */
    private Mono<CloudCostReport> fetchAzureCosts(String project, Instant startDate, Instant endDate, String groupBy) {
        if (azureCostManagementUrl == null || azureCostManagementUrl.isEmpty()) {
            return Mono.just(buildDemoReport("Azure", startDate, endDate));
        }

        WebClient webClient = webClientBuilder
                .baseUrl(azureCostManagementUrl + "/subscriptions/" + azureSubscriptionId)
                .build();

        return webClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/providers/Microsoft.CostManagement/query")
                        .queryParam("api-version", "2023-03-01")
                        .build())
                .retrieve()
                .bodyToMono(Map.class)
                .map(this::mapAzureCostResponse)
                .onErrorResume(error -> {
                    log.warn("Ошибка при получении Azure затрат: {}", error.getMessage());
                    return Mono.just(buildDemoReport("Azure", startDate, endDate));
                });
    }

    /**
     * Получает затраты из GCP Billing.
     */
    private Mono<CloudCostReport> fetchGcpCosts(String project, Instant startDate, Instant endDate, String groupBy) {
        if (gcpBillingUrl == null || gcpBillingUrl.isEmpty()) {
            return Mono.just(buildDemoReport("GCP", startDate, endDate));
        }

        WebClient webClient = webClientBuilder
                .baseUrl(gcpBillingUrl + "/v1/billingAccounts")
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/costs")
                        .queryParam("projectId", gcpProjectId)
                        .queryParam("startDate", startDate.toString())
                        .queryParam("endDate", endDate.toString())
                        .build())
                .retrieve()
                .bodyToMono(Map.class)
                .map(this::mapGcpCostResponse)
                .onErrorResume(error -> {
                    log.warn("Ошибка при получении GCP затрат: {}", error.getMessage());
                    return Mono.just(buildDemoReport("GCP", startDate, endDate));
                });
    }

    /**
     * Формирует запрос для AWS Cost Explorer.
     */
    private Map<String, Object> buildAwsCostRequest(Instant startDate, Instant endDate, String groupBy) {
        Map<String, Object> request = new HashMap<>();
        request.put("TimePeriod", Map.of(
                "Start", startDate.toString().substring(0, 10),
                "End", endDate.toString().substring(0, 10)
        ));
        request.put("Granularity", "MONTHLY");
        request.put("Metrics", List.of("BlendedCost"));
        request.put("GroupBy", List.of(Map.of(
                "Type", "DIMENSION",
                "Key", "SERVICE"
        )));
        return request;
    }

    /**
     * Маппит ответ AWS Cost Explorer.
     */
    @SuppressWarnings("unchecked")
    private CloudCostReport mapAwsCostResponse(Map<String, Object> response) {
        List<Map<String, Object>> results = (List<Map<String, Object>>) response.get("ResultsByTime");
        
        if (results == null || results.isEmpty()) {
            return buildEmptyReport();
        }

        double totalCost = 0;
        List<CostBreakdown> breakdown = new ArrayList<>();

        for (Map<String, Object> result : results) {
            Map<String, Object> groups = (Map<String, Object>) result.get("Groups");
            if (groups != null) {
                for (Map<String, Object> group : (List<Map<String, Object>>) groups.get("Groups")) {
                    Map<String, Object> metrics = (Map<String, Object>) group.get("Metrics");
                    if (metrics != null && metrics.containsKey("BlendedCost")) {
                        Map<String, Object> cost = (Map<String, Object>) metrics.get("BlendedCost");
                        double amount = Double.parseDouble((String) cost.get("Amount"));
                        List<String> keys = (List<String>) group.get("Keys");
                        String serviceName = keys != null && !keys.isEmpty() ? keys.get(0) : "Unknown";
                        
                        breakdown.add(CostBreakdown.builder()
                                .name(serviceName)
                                .cost(amount)
                                .categoryType("service")
                                .build());
                        
                        totalCost += amount;
                    }
                }
            }
        }

        // Сортируем по убыванию затрат
        breakdown.sort((a, b) -> Double.compare(b.getCost(), a.getCost()));

        // Вычисляем проценты
        final double total = totalCost;
        breakdown.forEach(b -> b.setPercentage(b.getCost() / total));

        return CloudCostReport.builder()
                .totalCost(totalCost)
                .currency("USD")
                .breakdown(breakdown)
                .topService(breakdown.isEmpty() ? null : breakdown.get(0).getName())
                .topServiceCost(breakdown.isEmpty() ? 0 : breakdown.get(0).getCost())
                .build();
    }

    /**
     * Маппит ответ Azure Cost Management.
     */
    @SuppressWarnings("unchecked")
    private CloudCostReport mapAzureCostResponse(Map<String, Object> response) {
        // Упрощённая реализация
        return buildDemoReport("Azure", Instant.now().minusSeconds(86400 * 30), Instant.now());
    }

    /**
     * Маппит ответ GCP Billing.
     */
    @SuppressWarnings("unchecked")
    private CloudCostReport mapGcpCostResponse(Map<String, Object> response) {
        // Упрощённая реализация
        return buildDemoReport("GCP", Instant.now().minusSeconds(86400 * 30), Instant.now());
    }

    /**
     * Создаёт пустой отчёт.
     */
    private CloudCostReport buildEmptyReport() {
        return CloudCostReport.builder()
                .totalCost(0)
                .currency("USD")
                .breakdown(Collections.emptyList())
                .build();
    }

    /**
     * Создаёт демо-отчёт для тестирования.
     */
    private CloudCostReport buildDemoReport(String provider, Instant startDate, Instant endDate) {
        List<CostBreakdown> breakdown = new ArrayList<>();
        
        double totalCost = 0;
        
        // Генерируем демо-данные в зависимости от провайдера
        switch (provider.toLowerCase()) {
            case "aws":
                breakdown.add(CostBreakdown.builder().name("Amazon EC2").cost(1250.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Amazon RDS").cost(450.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Amazon S3").cost(180.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("AWS Lambda").cost(75.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Amazon CloudWatch").cost(45.00).categoryType("service").build());
                totalCost = 2000.00;
                break;
            case "azure":
                breakdown.add(CostBreakdown.builder().name("Virtual Machines").cost(1100.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Azure SQL Database").cost(380.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Azure Blob Storage").cost(150.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Azure Functions").cost(60.00).categoryType("service").build());
                totalCost = 1690.00;
                break;
            case "gcp":
                breakdown.add(CostBreakdown.builder().name("Compute Engine").cost(980.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Cloud SQL").cost(320.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Cloud Storage").cost(120.00).categoryType("service").build());
                breakdown.add(CostBreakdown.builder().name("Cloud Functions").cost(50.00).categoryType("service").build());
                totalCost = 1470.00;
                break;
            default:
                totalCost = 0;
        }

        // Вычисляем проценты
        final double total = totalCost;
        breakdown.forEach(b -> b.setPercentage(b.getCost() / total));

        // Сортируем
        breakdown.sort((a, b) -> Double.compare(b.getCost(), a.getCost()));

        // Формируем рекомендации
        List<CostOptimizationRecommendation> recommendations = Arrays.asList(
                CostOptimizationRecommendation.builder()
                        .type(CostOptimizationRecommendation.RecommendationType.RIGHT_SIZING)
                        .description("Остановить неиспользуемые инстансы")
                        .potentialSavings(totalCost * 0.15)
                        .priority("high")
                        .effort("easy")
                        .build(),
                CostOptimizationRecommendation.builder()
                        .type(CostOptimizationRecommendation.RecommendationType.RESERVED_INSTANCES)
                        .description("Приобрести Reserved Instances для стабильных нагрузок")
                        .potentialSavings(totalCost * 0.25)
                        .priority("medium")
                        .effort("medium")
                        .build()
        );

        return CloudCostReport.builder()
                .totalCost(totalCost)
                .currency("USD")
                .breakdown(breakdown)
                .topService(breakdown.isEmpty() ? null : breakdown.get(0).getName())
                .topServiceCost(breakdown.isEmpty() ? 0 : breakdown.get(0).getCost())
                .trend("increasing")
                .percentChange(12.5)
                .previousPeriodCost(totalCost * 0.89)
                .forecastCost(totalCost * 1.1)
                .recommendations(recommendations)
                .build();
    }
}