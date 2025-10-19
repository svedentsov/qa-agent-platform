package com.example.ragollama.agent.executive.domain.fetchers;

import com.example.ragollama.agent.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Агент-сборщик, имитирующий получение метрик из Git.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class GitMetricsFetcherAgent implements ToolAgent {
    @Override
    public String getName() {
        return "git-metrics-fetcher";
    }

    @Override
    public String getDescription() {
        return "Собирает метрики по Pull Request'ам из Git.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            log.info("Сбор mock-данных метрик Git...");
            Map<String, Object> gitMetrics = Map.of(
                    "avgPrSizeLines", 280,
                    "avgPrTimeToMergeHours", 18.5,
                    "reworkRate", "15%"
            );
            return new AgentResult(getName(), AgentResult.Status.SUCCESS, "Метрики Git успешно собраны.", Map.of("gitMetrics", gitMetrics));
        });
    }
}
