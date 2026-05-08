package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.RetryPolicyView;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class ScheduleRetryPolicyService {

    private static final int MAX_VISIBLE_DELAYS = 12;

    public long maxRetries(ScheduledJob job) {
        return job == null || job.getMaxRetries() == null
                ? ScheduleDefaults.DEFAULT_MAX_RETRIES
                : Math.max(0L, job.getMaxRetries());
    }

    public long maxAttempts(ScheduledJob job) {
        return maxRetries(job) + 1L;
    }

    public Instant nextRetryAt(ScheduledJob job, Instant finishedAt, long attemptNumber) {
        return finishedAt.plusMillis(delayMs(job, attemptNumber));
    }

    public RetryPolicyView view(ScheduledJob job) {
        long maxRetries = maxRetries(job);
        RetryStrategy strategy = strategy(job);
        Long initialDelayMs = initialDelayMs(job);
        Double multiplier = multiplier(job);
        Long maxDelayMs = maxDelayMs(job);
        List<Long> delays = delaySequence(job, (int) Math.min(maxRetries, MAX_VISIBLE_DELAYS));
        return new RetryPolicyView(
                maxRetries,
                maxRetries + 1L,
                strategy,
                initialDelayMs,
                multiplier,
                maxDelayMs,
                delays,
                describe(maxRetries, delays, strategy)
        );
    }

    public RetryStrategy strategy(ScheduledJob job) {
        return job == null || job.getRetryStrategy() == null ? RetryStrategy.EXPONENTIAL : job.getRetryStrategy();
    }

    public Long initialDelayMs(ScheduledJob job) {
        return job == null || job.getRetryInitialDelayMs() == null || job.getRetryInitialDelayMs() <= 0
                ? ScheduleDefaults.DEFAULT_RETRY_INITIAL_DELAY_MS
                : job.getRetryInitialDelayMs();
    }

    public Double multiplier(ScheduledJob job) {
        return job == null || job.getRetryMultiplier() == null || job.getRetryMultiplier() < 1.0D
                ? ScheduleDefaults.DEFAULT_RETRY_MULTIPLIER
                : job.getRetryMultiplier();
    }

    public Long maxDelayMs(ScheduledJob job) {
        return job == null || job.getRetryMaxDelayMs() == null || job.getRetryMaxDelayMs() <= 0
                ? ScheduleDefaults.DEFAULT_RETRY_MAX_DELAY_MS
                : job.getRetryMaxDelayMs();
    }

    private long delayMs(ScheduledJob job, long attemptNumber) {
        List<Long> explicitDelays = explicitDelays(job);
        int index = (int) Math.max(0L, attemptNumber - 1L);
        if (!explicitDelays.isEmpty()) {
            return explicitDelays.get(Math.min(index, explicitDelays.size() - 1));
        }
        long initial = initialDelayMs(job);
        if (RetryStrategy.FIXED.equals(strategy(job))) {
            return Math.min(initial, maxDelayMs(job));
        }
        double computed = initial * Math.pow(multiplier(job), index);
        return Math.min(maxDelayMs(job), Math.round(computed));
    }

    private List<Long> delaySequence(ScheduledJob job, int count) {
        if (count <= 0) {
            return List.of();
        }
        List<Long> delays = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            delays.add(delayMs(job, i));
        }
        return List.copyOf(delays);
    }

    private List<Long> explicitDelays(ScheduledJob job) {
        if (job == null || job.getRetryDelaySequence() == null || job.getRetryDelaySequence().isBlank()) {
            return List.of();
        }
        List<Long> delays = new ArrayList<>();
        for (String token : job.getRetryDelaySequence().split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                long value = Long.parseLong(trimmed);
                if (value > 0) {
                    delays.add(value);
                }
            } catch (NumberFormatException ignored) {
                return List.of();
            }
        }
        return List.copyOf(delays);
    }

    private String describe(long maxRetries, List<Long> delays, RetryStrategy strategy) {
        if (maxRetries == 0) {
            return "0 повторных попыток";
        }
        String delayText = delays.stream()
                .map(this::formatDuration)
                .toList()
                .toString()
                .replace("[", "")
                .replace("]", "");
        return "%d повторных попыток, стратегия: %s, задержки: %s"
                .formatted(maxRetries, strategyLabel(strategy), delayText);
    }

    private String formatDuration(long delayMs) {
        if (delayMs % 1000L == 0) {
            return (delayMs / 1000L) + " с";
        }
        return delayMs + " мс";
    }

    private String strategyLabel(RetryStrategy strategy) {
        return switch (strategy) {
            case FIXED -> "фиксированная";
            case CUSTOM -> "заданная вручную";
            case EXPONENTIAL -> "экспоненциальная";
        };
    }
}
