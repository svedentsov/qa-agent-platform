package com.svedentsov.qa.tms.application.util;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RequestValidationUtilOverloadsTest {

    @Test
    void parseRequiredUuid_defaultOverloadUsesDefaultFieldName() {
        UUID expected = UUID.randomUUID();
        UUID actual = RequestValidationUtil.parseRequiredUuid(expected.toString());

        assertEquals(expected, actual);
    }

    @Test
    void parseRequiredUuid_defaultOverloadThrowsForMissingValue() {
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> RequestValidationUtil.parseRequiredUuid(" ")
        );

        assertEquals("Required uuid is missing: value", ex.getMessage());
    }

    @Test
    void parseOptionalUuid_defaultOverloadReturnsNullForBlankValue() {
        assertNull(RequestValidationUtil.parseOptionalUuid("  "));
        assertNull(RequestValidationUtil.parseOptionalUuid((String) null));
    }

    @Test
    void parseOptionalUuid_defaultOverloadParsesValidValue() {
        UUID expected = UUID.randomUUID();
        UUID actual = RequestValidationUtil.parseOptionalUuid(expected.toString());

        assertEquals(expected, actual);
    }
}
