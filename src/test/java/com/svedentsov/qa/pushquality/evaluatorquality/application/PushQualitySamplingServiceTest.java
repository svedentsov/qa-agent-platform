package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.FrameUnit;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushQualitySamplingServiceTest {

    private final PushQualitySamplingService sampling =
        new PushQualitySamplingService();

    @Test
    void producesDeterministicProportionalSampleWithRecordedProbabilities() {
        List<FrameUnit> frame = List.of(
            unit(1, "LOW"), unit(2, "LOW"), unit(3, "LOW"),
            unit(4, "HIGH"), unit(5, "HIGH")
        );

        var first = sampling.select(frame, 3, 73421L);
        var replay = sampling.select(frame, 3, 73421L);

        assertThat(first).isEqualTo(replay);
        assertThat(first.units()).hasSize(3);
        assertThat(first.sampleByStratum()).containsEntry("LOW", 2)
            .containsEntry("HIGH", 1);
        assertThat(first.units().stream()
            .filter(unit -> unit.unit().stratum().equals("LOW")))
            .allSatisfy(unit -> assertThat(unit.inclusionProbability())
                .isCloseTo(2.0 / 3.0, org.assertj.core.data.Offset.offset(1e-12)));
        assertThat(first.units().stream()
            .filter(unit -> unit.unit().stratum().equals("HIGH")))
            .allSatisfy(unit -> assertThat(unit.inclusionProbability())
                .isCloseTo(0.5, org.assertj.core.data.Offset.offset(1e-12)));
        assertThat(first.units()).extracting(unit -> unit.ordinal())
            .containsExactly(1, 2, 3);
    }

    private static FrameUnit unit(int suffix, String stratum) {
        UUID row = UUID.fromString(
            "74000000-0000-0000-0000-" + String.format("%012d", suffix)
        );
        return new FrameUnit(
            UUID.fromString("74000000-0000-0000-0000-000000000099"),
            row, suffix, row, "a".repeat(64), stratum,
            "sampling-" + suffix, "cluster-" + suffix,
            "pushquality://fixture/" + suffix
        );
    }
}
