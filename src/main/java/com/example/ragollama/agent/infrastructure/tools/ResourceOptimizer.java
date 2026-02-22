package com.example.ragollama.agent.infrastructure.tools;

import com.example.ragollama.agent.infrastructure.model.ResourceAllocation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Оптимизатор ресурсов.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResourceOptimizer {

    /**
     * Оптимизирует конфигурацию ресурсов.
     */
    public Mono<ResourceAllocation> optimize(Map<String, Object> metrics, String service,
                                               String environment, Map<String, Object> constraints) {
        log.debug("Оптимизация ресурсов для: {} ({})", service, environment);

        return Mono.fromCallable(() -> generateAllocation(metrics, service, environment, constraints));
    }

    private ResourceAllocation generateAllocation(Map<String, Object> metrics, String service,
                                                   String environment, Map<String, Object> constraints) {
        Random random = new Random();
        
        // Текущая конфигурация
        String currentCpu = "2000m";
        String currentMemory = "4Gi";
        int currentReplicas = 3;
        
        // Анализ метрик и расчёт рекомендаций
        double cpuUtilization = metrics != null ? 
                ((Number) metrics.getOrDefault("cpuUtilization", 45.0)).doubleValue() : 45.0;
        double memoryUtilization = metrics != null ? 
                ((Number) metrics.getOrDefault("memoryUtilization", 60.0)).doubleValue() : 60.0;
        double requestRate = metrics != null ? 
                ((Number) metrics.getOrDefault("requestRate", 100.0)).doubleValue() : 100.0;
        
        // Расчёт рекомендуемых ресурсов на основе утилизации
        String recommendedCpu = calculateCpu(cpuUtilization, requestRate);
        String recommendedMemory = calculateMemory(memoryUtilization, requestRate);
        int recommendedReplicas = calculateReplicas(cpuUtilization, memoryUtilization, requestRate);
        
        // Расчёт стоимости (примерные значения)
        double currentCost = calculateCost(currentCpu, currentMemory, currentReplicas);
        double estimatedCost = calculateCost(recommendedCpu, recommendedMemory, recommendedReplicas);
        double savingsPercentage = ((currentCost - estimatedCost) / currentCost) * 100;
        
        List<ResourceAllocation.ResourceMetric> metricList = Arrays.asList(
                ResourceAllocation.ResourceMetric.builder()
                        .name("cpuUtilization")
                        .currentValue(cpuUtilization)
                        .averageValue(cpuUtilization - 5 + random.nextDouble() * 10)
                        .peakValue(cpuUtilization + 15 + random.nextDouble() * 10)
                        .unit("%")
                        .build(),
                ResourceAllocation.ResourceMetric.builder()
                        .name("memoryUtilization")
                        .currentValue(memoryUtilization)
                        .averageValue(memoryUtilization - 5 + random.nextDouble() * 10)
                        .peakValue(memoryUtilization + 10 + random.nextDouble() * 10)
                        .unit("%")
                        .build(),
                ResourceAllocation.ResourceMetric.builder()
                        .name("requestRate")
                        .currentValue(requestRate)
                        .averageValue(requestRate * 0.8)
                        .peakValue(requestRate * 1.5)
                        .unit("req/s")
                        .build()
        );
        
        return ResourceAllocation.builder()
                .service(service != null ? service : "unknown")
                .environment(environment)
                .currentCpu(currentCpu)
                .currentMemory(currentMemory)
                .currentReplicas(currentReplicas)
                .recommendedCpu(recommendedCpu)
                .recommendedMemory(recommendedMemory)
                .recommendedReplicas(recommendedReplicas)
                .currentCost(currentCost)
                .estimatedCost(estimatedCost)
                .savingsPercentage(Math.max(0, savingsPercentage))
                .metrics(metricList)
                .constraints(constraints != null ? constraints : new HashMap<>())
                .reasoning(generateReasoning(cpuUtilization, memoryUtilization, requestRate))
                .confidence(0.85)
                .build();
    }

    private String calculateCpu(double cpuUtilization, double requestRate) {
        if (cpuUtilization < 30) {
            return "1000m";
        } else if (cpuUtilization < 60) {
            return "1500m";
        } else if (cpuUtilization < 80) {
            return "2000m";
        } else {
            return "3000m";
        }
    }

    private String calculateMemory(double memoryUtilization, double requestRate) {
        if (memoryUtilization < 40) {
            return "2Gi";
        } else if (memoryUtilization < 60) {
            return "4Gi";
        } else if (memoryUtilization < 80) {
            return "6Gi";
        } else {
            return "8Gi";
        }
    }

    private int calculateReplicas(double cpuUtilization, double memoryUtilization, double requestRate) {
        int baseReplicas = 2;
        
        if (cpuUtilization > 70 || memoryUtilization > 70) {
            baseReplicas = 4;
        }
        if (cpuUtilization > 85 || memoryUtilization > 85) {
            baseReplicas = 6;
        }
        if (requestRate > 500) {
            baseReplicas += 2;
        }
        
        return Math.min(baseReplicas, 10);
    }

    private double calculateCost(String cpu, String memory, int replicas) {
        double cpuCost = Double.parseDouble(cpu.replace("m", "")) / 1000.0 * 20.0;
        double memoryCost = parseMemory(memory) / 1024.0 * 10.0;
        return (cpuCost + memoryCost) * replicas * 24 * 30;
    }

    private double parseMemory(String memory) {
        if (memory.endsWith("Gi")) {
            return Double.parseDouble(memory.replace("Gi", "")) * 1024;
        } else if (memory.endsWith("Mi")) {
            return Double.parseDouble(memory.replace("Mi", ""));
        }
        return Double.parseDouble(memory);
    }

    private String generateReasoning(double cpuUtil, double memUtil, double reqRate) {
        StringBuilder sb = new StringBuilder();
        
        if (cpuUtil < 30) {
            sb.append("Низкая утилизация CPU позволяет уменьшить ресурсы. ");
        } else if (cpuUtil > 80) {
            sb.append("Высокая утилизация CPU требует увеличения ресурсов. ");
        }
        
        if (memUtil < 40) {
            sb.append("Память недоиспользуется. ");
        } else if (memUtil > 80) {
            sb.append("Высокое потребление памяти. ");
        }
        
        if (reqRate > 300) {
            sb.append("Высокий трафик требует большего количества реплик. ");
        }
        
        return sb.toString();
    }
}