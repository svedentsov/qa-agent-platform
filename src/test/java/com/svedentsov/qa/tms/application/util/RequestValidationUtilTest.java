package com.svedentsov.qa.tms.application.util;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RequestValidationUtilTest {

    @Test
    void shouldParseRequiredUuidWhenValueContainsWhitespace() {
        UUID uuid = UUID.randomUUID();

        UUID parsed = RequestValidationUtil.parseRequiredUuid(" " + uuid + " ");

        assertEquals(uuid, parsed);
    }

    @Test
    void shouldRejectMissingRequiredUuid() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> RequestValidationUtil.parseRequiredUuid(null, "projectId")
        );

        assertEquals("Required uuid is missing: projectId", exception.getMessage());
    }

    @Test
    void shouldRejectInvalidRequiredUuid() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> RequestValidationUtil.parseRequiredUuid("not-a-uuid", "projectId")
        );

        assertEquals("Invalid UUID for projectId: not-a-uuid", exception.getMessage());
    }

    @Test
    void shouldReturnNullForOptionalBlankUuid() {
        UUID parsed = RequestValidationUtil.parseOptionalUuid("   ");

        assertNull(parsed);
    }

    @Test
    void shouldRejectInvalidOptionalUuid() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> RequestValidationUtil.parseOptionalUuid("not-a-uuid", "sourceId")
        );

        assertEquals("Invalid UUID for sourceId: not-a-uuid", exception.getMessage());
    }
}
