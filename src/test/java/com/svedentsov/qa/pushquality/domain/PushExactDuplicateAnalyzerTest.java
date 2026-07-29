package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushExactDuplicateAnalyzerTest {

    private final PushExactDuplicateAnalyzer analyzer = new PushExactDuplicateAnalyzer();

    @Test
    void separatesExactContentGroupsFromDuplicateRecipientGroups() {
        UUID row1 = UUID.randomUUID();
        UUID row2 = UUID.randomUUID();
        UUID row3 = UUID.randomUUID();
        UUID row4 = UUID.randomUUID();
        var result = analyzer.analyze(List.of(
                row(row4, 4, "d", "f"),
                row(row2, 2, "b", "c"),
                row(row1, 1, "a", "c"),
                row(row3, 3, "b", "e")
        ));

        assertThat(result.analysisVersion()).isEqualTo("exact-corpus-analysis-v1");
        assertThat(result.totalRows()).isEqualTo(4);
        assertThat(result.exactDuplicateGroupCount()).isEqualTo(1);
        assertThat(result.duplicateRecipientGroupCount()).isEqualTo(1);
        assertThat(result.rowSignals())
                .extracting(signal -> signal.rowId())
                .containsExactly(row1, row2, row3, row4);
        var first = result.rowSignals().get(0);
        var second = result.rowSignals().get(1);
        var third = result.rowSignals().get(2);
        assertThat(first.exactDuplicate()).isTrue();
        assertThat(first.duplicateRecipient()).isFalse();
        assertThat(second.exactDuplicate()).isTrue();
        assertThat(second.duplicateRecipient()).isTrue();
        assertThat(third.exactDuplicate()).isFalse();
        assertThat(third.duplicateRecipient()).isTrue();
        assertThat(first.exactContentGroupFingerprint())
                .isEqualTo(second.exactContentGroupFingerprint());
        assertThat(second.recipientGroupFingerprint())
                .isEqualTo(third.recipientGroupFingerprint());
    }

    @Test
    void rejectsDuplicateRowIdentityOrNumber() {
        UUID same = UUID.randomUUID();
        assertThatThrownBy(() -> analyzer.analyze(List.of(
                row(same, 1, "a", "c"),
                row(same, 2, "b", "d")
        ))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> analyzer.analyze(List.of(
                row(UUID.randomUUID(), 1, "a", "c"),
                row(UUID.randomUUID(), 1, "b", "d")
        ))).isInstanceOf(IllegalArgumentException.class);
    }

    private CorpusRow row(UUID id, int rowNumber, String recipient, String content) {
        return new CorpusRow(
                id,
                rowNumber,
                recipient.repeat(64),
                content.repeat(64)
        );
    }
}
