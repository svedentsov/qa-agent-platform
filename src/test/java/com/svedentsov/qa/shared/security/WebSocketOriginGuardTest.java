package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebSocketOriginGuardTest {

    @Test
    void permitsSameOriginWhenCorsAllowlistIsEmpty() {
        Fixture fixture = fixture("https://app.example.test", "app.example.test", 443, List.of());

        StepVerifier.create(fixture.guard().handle(fixture.session())).verifyComplete();

        verify(fixture.delegate()).handle(fixture.session());
        verify(fixture.session(), never()).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void rejectsMissingOrCrossSiteOriginBeforeDelegate() {
        Fixture missing = fixture(null, "app.example.test", 443, List.of());
        Fixture crossSite = fixture("https://attacker.example", "app.example.test", 443, List.of());

        StepVerifier.create(missing.guard().handle(missing.session())).verifyComplete();
        StepVerifier.create(crossSite.guard().handle(crossSite.session())).verifyComplete();

        verify(missing.session()).close(CloseStatus.POLICY_VIOLATION);
        verify(crossSite.session()).close(CloseStatus.POLICY_VIOLATION);
        verify(missing.delegate(), never()).handle(missing.session());
        verify(crossSite.delegate(), never()).handle(crossSite.session());
    }

    @Test
    void rejectsSchemeAndImplicitDefaultPortMismatches() {
        Fixture schemeMismatch = fixture("http://app.example.test:443", "app.example.test", 443, List.of());
        Fixture portMismatch = fixture("https://app.example.test:8443", "app.example.test", 0, List.of());

        StepVerifier.create(schemeMismatch.guard().handle(schemeMismatch.session())).verifyComplete();
        StepVerifier.create(portMismatch.guard().handle(portMismatch.session())).verifyComplete();

        verify(schemeMismatch.session()).close(CloseStatus.POLICY_VIOLATION);
        verify(portMismatch.session()).close(CloseStatus.POLICY_VIOLATION);
        verify(schemeMismatch.delegate(), never()).handle(schemeMismatch.session());
        verify(portMismatch.delegate(), never()).handle(portMismatch.session());
    }

    @Test
    void permitsExplicitTrustedCrossOrigin() {
        Fixture fixture = fixture(
                "https://console.example.test", "app.example.test", 443,
                List.of("https://console.example.test")
        );

        StepVerifier.create(fixture.guard().handle(fixture.session())).verifyComplete();

        verify(fixture.delegate()).handle(fixture.session());
    }

    private Fixture fixture(String origin, String host, int port, List<String> allowedOrigins) {
        WebSocketHandler delegate = mock(WebSocketHandler.class);
        WebSocketSession session = mock(WebSocketSession.class);
        HandshakeInfo handshake = mock(HandshakeInfo.class);
        HttpHeaders headers = new HttpHeaders();
        if (origin != null) {
            headers.setOrigin(origin);
        }
        headers.setHost(InetSocketAddress.createUnresolved(host, port));
        when(session.getHandshakeInfo()).thenReturn(handshake);
        when(handshake.getHeaders()).thenReturn(headers);
        when(handshake.getUri()).thenReturn(URI.create("wss://" + host + "/ws"));
        when(delegate.handle(session)).thenReturn(Mono.empty());
        when(session.close(CloseStatus.POLICY_VIOLATION)).thenReturn(Mono.empty());
        return new Fixture(new WebSocketOriginGuard(delegate, allowedOrigins), delegate, session);
    }

    private record Fixture(
            WebSocketOriginGuard guard,
            WebSocketHandler delegate,
            WebSocketSession session
    ) {
    }
}
