package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceEditor;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.ProjectDictionaryDraft;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.DictionaryTypeState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProjectDictionaryContractsTest {

    private static final String DIGEST = "a".repeat(64);

    @Test
    void freezesProjectOwnershipAndDraftEtag() {
        var draft = new ProjectDictionaryDraft(
                UUID.randomUUID(),
                UUID.randomUUID(),
                ReferenceType.EDITORIAL_LEXICON,
                "Редакционный словарь",
                "Допустимые редакционные формулировки.",
                null,
                PushProjectDictionaryContracts.DraftStatus.DRAFT,
                7,
                List.of(entry("Понятно", null)),
                DIGEST,
                "author",
                Instant.parse("2026-08-04T00:00:00Z"),
                "editor",
                Instant.parse("2026-08-04T00:01:00Z")
        );

        assertThat(draft.etag())
                .isEqualTo("\"push-project-dictionary-draft-7\"");
        assertThat(draft.displayName()).isEqualTo("Редакционный словарь");
        assertThat(List.of(ReferenceType.values()))
                .allMatch(PushProjectDictionaryContracts::isDictionaryType);
    }

    @Test
    void rejectsDuplicateTermsCaseInsensitively() {
        DictionaryEntry first = entry("Бренд", "Brand");
        DictionaryEntry duplicate = entry("  БРЕНД  ", "Other");

        assertThatThrownBy(() -> PushProjectDictionaryContracts
                .normalizedEntries(List.of(first, duplicate)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unique");
    }

    @Test
    void requiresExplicitEditorMetadataForDictionaryState() {
        var state = new DictionaryTypeState(
                ReferenceType.EDITORIAL_LEXICON,
                ReferenceEditor.CHIPS,
                null,
                null
        );

        assertThat(state.editor()).isEqualTo(ReferenceEditor.CHIPS);
        assertThatThrownBy(() -> new DictionaryTypeState(
                ReferenceType.EDITORIAL_LEXICON,
                null,
                null,
                null
        )).isInstanceOf(NullPointerException.class)
                .hasMessage("editor");
    }

    private static DictionaryEntry entry(String term, String value) {
        return new DictionaryEntry(
                UUID.randomUUID(),
                term,
                value,
                null
        );
    }
}
