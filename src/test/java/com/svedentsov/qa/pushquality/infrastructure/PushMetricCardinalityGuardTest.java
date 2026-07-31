package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PushMetricCardinalityGuardTest {

    @Test
    void arbitraryTaxonomyValueMapsToOtherAndIsDiagnosed() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard = guard(registry);

        Counter.builder(PushOperationalMetricCatalog.FINDINGS_TOTAL)
                .tags(
                        "severity", "high",
                        "rule_family", "raw-user-controlled-rule"
                )
                .register(registry)
                .increment();

        assertThat(registry.get(
                        PushOperationalMetricCatalog.FINDINGS_TOTAL
                )
                .tags("severity", "HIGH", "rule_family", "OTHER")
                .counter()
                .count()).isEqualTo(1);
        assertThat(diagnostic(registry, "TAG_VALUE_MAPPED"))
                .isEqualTo(1);
        assertThat(guard.acceptedSeries(
                PushOperationalMetricCatalog.FINDINGS_TOTAL
        )).isEqualTo(1);
    }

    @Test
    void tenantAndUnknownInstrumentLabelsAreRejected() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        guard(registry);

        Counter.builder(PushOperationalMetricCatalog.RUNS_TOTAL)
                .tags(
                        "status", "COMPLETED",
                        "project_id", "550e8400-e29b-41d4-a716-446655440000"
                )
                .register(registry)
                .increment();
        Counter.builder("push_evaluation_arbitrary_total")
                .tag("status", "SUCCESS")
                .register(registry)
                .increment();

        assertThat(registry.find(PushOperationalMetricCatalog.RUNS_TOTAL)
                .tagKeys("project_id")
                .counter()).isNull();
        assertThat(registry.find("push_evaluation_arbitrary_total")
                .counter()).isNull();
        assertThat(diagnostic(registry, "UNKNOWN_TAG")).isEqualTo(1);
        assertThat(diagnostic(registry, "UNKNOWN_INSTRUMENT"))
                .isEqualTo(1);
    }

    @Test
    void perInstrumentBudgetRejectsSeriesTwoHundredFiftySeven() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard = guard(registry);

        for (int index = 0; index < 257; index++) {
            Counter.builder(PushOperationalMetricCatalog.RUNS_TOTAL)
                    .tags(
                            "status", "UPLOADED",
                            "instance", "worker-" + index
                    )
                    .register(registry)
                    .increment();
        }

        assertThat(guard.acceptedSeries(
                PushOperationalMetricCatalog.RUNS_TOTAL
        )).isEqualTo(256);
        assertThat(registry.find(PushOperationalMetricCatalog.RUNS_TOTAL)
                .counters()).hasSize(256);
        assertThat(diagnostic(registry, "INSTRUMENT_BUDGET"))
                .isEqualTo(1);
    }

    @Test
    void globalBudgetRejectsSeriesBeyondTwoThousand() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard = guard(registry);
        String[][] instruments = {
                {
                        PushOperationalMetricCatalog.RUNS_TOTAL,
                        "status", "UPLOADED"
                },
                {
                        PushOperationalMetricCatalog.UPLOAD_DRAFTS_TOTAL,
                        "status", "UPLOADED"
                },
                {
                        PushOperationalMetricCatalog.ABANDONED_UPLOADS_TOTAL,
                        "reason", "DRAFT_EXPIRED"
                },
                {
                        PushOperationalMetricCatalog.FINDINGS_TOTAL,
                        "severity", "HIGH",
                        "rule_family", "OTHER"
                },
                {
                        PushOperationalMetricCatalog.LLM_CALLS_TOTAL,
                        "status", "SUCCESS",
                        "model_family", "OTHER"
                },
                {
                        PushOperationalMetricCatalog
                                .SEMANTIC_STAGE_ATTEMPTS_TOTAL,
                        "task_type", "CLAIM_EXTRACT",
                        "status", "SUCCESS"
                },
                {
                        PushOperationalMetricCatalog
                                .SEMANTIC_CANDIDATES_TOTAL,
                        "task_type", "CLAIM_EXTRACT",
                        "outcome", "ACCEPTED"
                },
                {
                        PushOperationalMetricCatalog
                                .SEMANTIC_BUDGET_EXHAUSTIONS_TOTAL,
                        "budget_type", "OTHER"
                }
        };
        for (String[] instrument : instruments) {
            for (int index = 0; index < 256; index++) {
                Counter.builder(instrument[0])
                        .tags(java.util.Arrays.copyOfRange(
                                instrument,
                                1,
                                instrument.length
                        ))
                        .tag("instance", "node-" + index)
                        .register(registry)
                        .increment();
            }
        }

        assertThat(guard.acceptedSeries()).isEqualTo(
                PushOperationalMetricCatalog.GLOBAL_SERIES_BUDGET
        );
        assertThat(registry.getMeters()).hasSize(
                PushOperationalMetricCatalog.GLOBAL_SERIES_BUDGET
        );
        assertThat(diagnostic(registry, "GLOBAL_BUDGET"))
                .isEqualTo(55);
    }

    private static PushMetricCardinalityGuard guard(
            SimpleMeterRegistry registry
    ) {
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        guard.bindTo(registry);
        return guard;
    }

    private static double diagnostic(
            SimpleMeterRegistry registry,
            String reason
    ) {
        return registry.get(
                        PushOperationalMetricCatalog.SERIES_REJECTIONS_TOTAL
                )
                .tag("reason", reason)
                .counter()
                .count();
    }
}
