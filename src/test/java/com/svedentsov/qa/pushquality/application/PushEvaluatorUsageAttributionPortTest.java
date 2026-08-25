package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorUsageAttributionPortTest {

    private static final UUID VERSION_ID = UUID.fromString(
        "50000000-0000-0000-0000-000000000411"
    );

    @Test
    void decodesExactServerOwnedConfigurableEvaluatorBinding() {
        var command = command(
            "evaluator-version:" + VERSION_ID + ":28"
        );

        assertThat(command.exactEvaluatorVersionId())
            .isEqualTo(VERSION_ID);
        assertThat(command.exactEvaluatorVersionNumber()).isEqualTo(28);
    }

    @Test
    void rejectsLegacyOrCallerShapedEvaluatorReferences() {
        assertThatThrownBy(() -> command(
            "expected-reference:evaluator-version:" + VERSION_ID
        ).exactEvaluatorVersionId())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("version binding is invalid");
        assertThatThrownBy(() -> command(
            "evaluator-version:" + VERSION_ID + ":0"
        ).exactEvaluatorVersionId())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("version binding is invalid");
    }

    @Test
    void canonicalizesSharedCodesAndRejectsDuplicateOrCallerShapedValues() {
        var shared = new PushEvaluatorUsageAttributionPort.SharedCommand(
            uuid(1), uuid(2), uuid(3), uuid(4),
            List.of("TOV_INFORMATION_ORDER", " TOV_NUMBER_NOUN_AGREEMENT ")
        );

        assertThat(shared.evaluatorCodes()).containsExactly(
            "TOV_INFORMATION_ORDER", "TOV_NUMBER_NOUN_AGREEMENT"
        );
        assertThatThrownBy(() ->
            new PushEvaluatorUsageAttributionPort.SharedCommand(
                uuid(1), uuid(2), uuid(3), uuid(4),
                List.of("TOV_INFORMATION_ORDER", "TOV_INFORMATION_ORDER")
            ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at least two unique");
        assertThatThrownBy(() ->
            new PushEvaluatorUsageAttributionPort.SharedCommand(
                uuid(1), uuid(2), uuid(3), uuid(4),
                List.of("TOV_INFORMATION_ORDER", "evaluator-version:123")
            ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("evaluatorCode is invalid");
    }

    private static PushEvaluatorUsageAttributionPort.Command command(
        String versionBinding
    ) {
        return new PushEvaluatorUsageAttributionPort.Command(
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            UUID.fromString("20000000-0000-0000-0000-000000000001"),
            UUID.fromString("30000000-0000-0000-0000-000000000001"),
            UUID.fromString("40000000-0000-0000-0000-000000000001"),
            "TOV_NUMBER_NOUN_AGREEMENT",
            versionBinding
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(String.format(
            "60000000-0000-0000-0000-%012d", suffix
        ));
    }
}
