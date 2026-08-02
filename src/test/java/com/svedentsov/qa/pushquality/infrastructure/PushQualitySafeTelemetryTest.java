package com.svedentsov.qa.pushquality.infrastructure;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Stage;
import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushQualitySafeTelemetryTest {

    @Test
    void traceAndFailureLogContainOnlyTypedDiagnosticFields() {
        ObservationRegistry registry = ObservationRegistry.create();
        AtomicReference<Observation.Context> stopped =
                new AtomicReference<>();
        registry.observationConfig().observationHandler(
                new ObservationHandler<>() {
                    @Override
                    public boolean supportsContext(
                            Observation.Context context
                    ) {
                        return true;
                    }

                    @Override
                    public void onStop(Observation.Context context) {
                        stopped.set(context);
                    }
                }
        );
        Logger logger = (Logger) LoggerFactory.getLogger(
                PushQualitySafeTelemetry.class
        );
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        Level previous = logger.getLevel();
        logger.setLevel(Level.WARN);

        UUID correlationId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        String forbidden = "raw-user-42 full push text secret@example.test";
        PushQualitySafeTelemetry telemetry =
                new PushQualitySafeTelemetry(registry);

        try {
            assertThatThrownBy(() -> telemetry.observe(
                            Operation.EVALUATION_STAGE,
                            DiagnosticContext.run(
                                    correlationId,
                                    runId,
                                    projectId,
                                    7,
                                    Stage.EVALUATING
                            ),
                            Mono.error(new IllegalStateException(forbidden))
                    )
                    .block())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(forbidden);

            Observation.Context context = stopped.get();
            assertThat(context).isNotNull();
            assertThat(context.getHighCardinalityKeyValues()
                    .stream()
                    .map(KeyValue::getKey)
                    .toList()).containsExactlyInAnyOrder(
                    "correlation.id",
                    "run.id",
                    "project.id",
                    "profile.version"
            );
            assertThat(context.getHighCardinalityKeyValues()
                    .stream()
                    .map(KeyValue::getValue)
                    .toList()).contains(
                    correlationId.toString(),
                    runId.toString(),
                    projectId.toString(),
                    "7"
            ).doesNotContain(forbidden);
            assertThat(context.getError())
                    .hasMessage("PUSH_QUALITY_INTERNAL");

            assertThat(appender.list).hasSize(1);
            String rendered = appender.list.getFirst()
                    .getFormattedMessage();
            assertThat(rendered)
                    .contains(
                            "correlation_id=" + correlationId,
                            "run_id=" + runId,
                            "project_id=" + projectId,
                            "profile_version=7",
                            "stage=EVALUATING",
                            "error_type=INTERNAL"
                    )
                    .doesNotContain(
                            forbidden,
                            "raw-user-42",
                            "secret@example.test"
                    );
            assertThat(appender.list.getFirst().getThrowableProxy())
                    .isNull();
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previous);
        }
    }
}
