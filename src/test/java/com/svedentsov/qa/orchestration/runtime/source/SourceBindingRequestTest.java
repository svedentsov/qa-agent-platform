package com.svedentsov.qa.orchestration.runtime.source;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceBindingRequestTest {

    @Test
    void publicCommandHasNoCallerControlledAuditActorOrBindingKind() {
        assertThat(Arrays.stream(SourceBindingRequest.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName))
                .doesNotContain("boundBy", "boundByActorId", "bindingType");
    }

    @Test
    void rejectsOversizedAliasBeforeDatabaseWrite() {
        assertThatThrownBy(() -> new SourceBindingRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "a".repeat(1025)
        )).isInstanceOfSatisfying(SourceBindingValidationException.class,
                error -> assertThat(error.code())
                        .isEqualTo(SourceBindingValidationException.Code.ALIAS_TOO_LONG));
    }

    @Test
    void rejectsProvidedBlankAliasAndNormalizesUnicodeWhitespace() {
        assertThatThrownBy(() -> new SourceBindingRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                " \u3000 "
        )).isInstanceOfSatisfying(SourceBindingValidationException.class,
                error -> assertThat(error.code())
                        .isEqualTo(SourceBindingValidationException.Code.ALIAS_BLANK));

        SourceBindingRequest normalized = new SourceBindingRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                " Guide\u3000 Final.pdf "
        );
        assertThat(normalized.alias()).isEqualTo("Guide Final.pdf");
    }

    @Test
    void trustedCommandRejectsOversizedActorBeforeDatabaseWrite() {
        assertThatThrownBy(() -> new TrustedSourceBindingRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                SourceBindingType.RESOLVED,
                "alias",
                SourceBindingActor.TOOL,
                "x".repeat(256)
        )).isInstanceOfSatisfying(SourceBindingValidationException.class,
                error -> assertThat(error.code())
                        .isEqualTo(SourceBindingValidationException.Code.ACTOR_ID_TOO_LONG));
    }
}
