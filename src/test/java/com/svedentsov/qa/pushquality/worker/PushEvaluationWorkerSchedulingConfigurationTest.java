package com.svedentsov.qa.pushquality.worker;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluationWorkerSchedulingConfigurationTest {

    @Test
    void separatesApplicationSchedulingFromSequentialEvaluationPolling() {
        PushEvaluationWorkerSchedulingConfiguration configuration =
                new PushEvaluationWorkerSchedulingConfiguration();

        var application = configuration.applicationTaskScheduler(8);
        var evaluation = configuration.pushQualityEvaluationTaskScheduler();

        assertThat(application.getPoolSize()).isEqualTo(8);
        assertThat(application.getThreadNamePrefix())
                .isEqualTo("application-scheduler-");
        assertThat(evaluation.getPoolSize()).isOne();
        assertThat(evaluation.getThreadNamePrefix())
                .isEqualTo("push-quality-evaluation-scheduler-");
    }
}
