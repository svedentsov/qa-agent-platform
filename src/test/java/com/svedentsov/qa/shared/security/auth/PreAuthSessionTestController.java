package com.svedentsov.qa.shared.security.auth;

import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;

@RestController
public class PreAuthSessionTestController {

    @GetMapping("/login/preauth-session")
    Mono<Map<String, String>> preAuthSession(WebSession session) {
        session.getAttributes().put("preAuthMarker", "present");
        return Mono.just(Map.of("status", "ready"));
    }

    @GetMapping("/test/session-timestamps")
    Mono<SessionTimestamps> sessionTimestamps(ServerWebExchange exchange) {
        return exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .cast(Authentication.class)
                .map(Authentication::getPrincipal)
                .filter(IamUserPrincipal.class::isInstance)
                .cast(IamUserPrincipal.class)
                .map(principal -> new SessionTimestamps(
                        principal.userId().toString(),
                        principal.authenticatedAt(),
                        principal.sessionStartedAt()
                ));
    }

    record SessionTimestamps(
            String userId,
            Instant authenticatedAt,
            Instant sessionStartedAt
    ) {
    }
}
