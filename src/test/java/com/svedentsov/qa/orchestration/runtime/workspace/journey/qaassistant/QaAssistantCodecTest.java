package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.QaIntent;
import static org.junit.jupiter.api.Assertions.assertEquals;

class QaAssistantCodecTest {

    @Test
    void exactJsonBytesRoundTripWithoutChangingTheScopeOrState() throws Exception {
        QaAssistantTestFixtures.InMemoryRepository repository =
            new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantService service = QaAssistantTestFixtures.service(
            repository, new QaAssistantTestFixtures.FakeLauncher()
        );
        var snapshot = QaAssistantTestFixtures.ready(
            service, QaIntent.J1_REQUIREMENTS_TO_TESTS
        );
        QaAssistantCodec codec = new QaAssistantCodec(QaAssistantTestFixtures.MAPPER);
        QaAssistantCodec.Encoded encoded = codec.encode(snapshot);

        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(encoded.json().getBytes(StandardCharsets.UTF_8)));

        assertEquals(expectedHash, encoded.hash());
        assertEquals(snapshot, codec.decode(encoded.json()));
    }
}
