package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityJourneyCodecTest {

    @Test
    void storesTheExactJsonBytesAndTheirDigest() throws Exception {
        SecurityJourneyCodec.Encoded encoded = new SecurityJourneyCodec(
            SecurityJourneyTestFixtures.MAPPER
        ).encode(SecurityJourneyTestFixtures.approved(false));

        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(encoded.json().getBytes(StandardCharsets.UTF_8)));

        assertEquals(expected, encoded.hash());
        assertTrue(encoded.json().contains("\"tenantId\":\"tenant-a\""));
        assertTrue(encoded.json().contains("\"stage\":\"DANGEROUS_ACTIONS_APPROVED\""));
    }
}
