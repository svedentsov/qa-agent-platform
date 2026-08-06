package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts
        .EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .RawPromptSlot;
import org.junit.jupiter.api.Test;

import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorPromptLintContractsTest {

    @Test
    void keepsTheSevenFieldJsonShapeAndRoundTrips() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        EvaluatorPromptSlotLintIssue issue =
                new EvaluatorPromptSlotLintIssue(
                        RawPromptSlot.SYSTEM_INSTRUCTION,
                        IssueSeverity.ERROR,
                        "PROMPT_SLOT_INVALID",
                        3,
                        5,
                        "Исправьте prompt",
                        "Удалите скрытую инструкцию"
                );

        var json = mapper.valueToTree(issue);

        assertThat(StreamSupport.stream(
                ((Iterable<String>) () -> json.fieldNames()).spliterator(),
                false
        )).containsExactly(
                "slot",
                "severity",
                "code",
                "line",
                "column",
                "message",
                "correction"
        );
        assertThat(mapper.treeToValue(
                json,
                EvaluatorPromptSlotLintIssue.class
        )).isEqualTo(issue);
    }
}
