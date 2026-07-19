package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.AllowedOrigin;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserScheme;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoopbackTestAddressPolicyTest {

    private final LoopbackTestAddressPolicy policy = new LoopbackTestAddressPolicy();

    @Test
    void acceptsExactLocalhostAndLiteralLoopbackOnly() {
        AllowedOrigin localhost = new AllowedOrigin(BrowserScheme.HTTP, "localhost", 8080, false);
        AllowedOrigin loopback = new AllowedOrigin(BrowserScheme.HTTP, "127.0.0.2", 9090, false);

        assertDoesNotThrow(() -> policy.validate(List.of(localhost), "http://localhost:8080/page"));
        assertDoesNotThrow(() -> policy.validate(List.of(loopback), "http://127.0.0.2:9090/page"));
        assertTrue(policy.allows(List.of(localhost), "http://localhost:8080/next"));
        assertFalse(policy.allows(List.of(localhost), "http://localhost:8081/next"));
        assertFalse(policy.allows(List.of(localhost), "http://127.0.0.1:8080/next"));
    }

    @Test
    void rejectsPrivateExternalWildcardAndUnsafeNavigationCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> policy.validate(
                List.of(new AllowedOrigin(BrowserScheme.HTTP, "10.0.0.1", 8080, false)),
                "http://10.0.0.1:8080/"));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(
                List.of(new AllowedOrigin(BrowserScheme.HTTP, "localhost", 8080, true)),
                "http://localhost:8080/"));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(
                List.of(new AllowedOrigin(BrowserScheme.HTTP, "localhost", 8080, false)),
                "http://localhost:8080/?token=secret"));
    }

    @Test
    void backgroundQueryIsAllowedOnlyInsideTheExactOrigin() {
        AllowedOrigin origin = new AllowedOrigin(BrowserScheme.HTTP, "localhost", 8080, false);

        assertTrue(policy.allowsNetworkRequest(
                List.of(origin), "http://localhost:8080/app.js?v=deadbeef"));
        assertFalse(policy.allowsNetworkRequest(
                List.of(origin), "http://example.com/app.js?v=deadbeef"));
    }
}
