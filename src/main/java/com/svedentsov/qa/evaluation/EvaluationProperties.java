package com.svedentsov.qa.evaluation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@Validated
@ConfigurationProperties(prefix = "app.evaluation")
public record EvaluationProperties(
        Scheduler scheduler,
        double f1ScoreThreshold
) {
    public record Scheduler(
            boolean enabled,
            String cron,
            String actor,
            List<String> authorities
    ) {
        public Scheduler {
            actor = actor == null || actor.isBlank()
                    ? "rag-evaluation-scheduler"
                    : actor.trim();
            authorities = authorities == null
                    ? List.of()
                    : authorities.stream()
                            .filter(value -> value != null && !value.isBlank())
                            .map(String::trim)
                            .distinct()
                            .toList();
        }
    }
}
