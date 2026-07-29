package com.svedentsov.qa.pushquality.worker;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
public class PushEvaluationWorkerSchedulingConfiguration {

    static final String SCHEDULER_BEAN_NAME =
            "pushQualityEvaluationTaskScheduler";

    @Bean(name = "taskScheduler")
    ThreadPoolTaskScheduler applicationTaskScheduler(
            @Value("${spring.task.scheduling.pool.size:8}") int poolSize
    ) {
        if (poolSize < 1) {
            throw new IllegalArgumentException(
                    "spring.task.scheduling.pool.size must be positive"
            );
        }
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(poolSize);
        scheduler.setThreadNamePrefix("application-scheduler-");
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        return scheduler;
    }

    @Bean(
            name = SCHEDULER_BEAN_NAME,
            autowireCandidate = false
    )
    ThreadPoolTaskScheduler pushQualityEvaluationTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("push-quality-evaluation-scheduler-");
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        return scheduler;
    }
}
