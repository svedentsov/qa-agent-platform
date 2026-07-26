package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.WebFilterChainProxy;
import org.springframework.test.web.reactive.server.WebTestClient;

class BrowserSecurityHeadersTest {

    @Test
    void writesStrictFrameProtectionForApplicationPages() {
        WebTestClient client = securityHeadersClient();

        client.get()
                .uri("https://localhost/docs")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Content-Security-Policy", BrowserSecurityHeaders.CONTENT_SECURITY_POLICY)
                .expectHeader().valueEquals("X-Frame-Options", "DENY")
                .expectHeader().valueEquals("Referrer-Policy", "strict-origin-when-cross-origin")
                .expectHeader().valueEquals(
                        "Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=(), usb=()"
                )
                .expectHeader().valueEquals("Cross-Origin-Opener-Policy", "same-origin")
                .expectHeader().exists("Strict-Transport-Security");

        org.assertj.core.api.Assertions.assertThat(BrowserSecurityHeaders.CONTENT_SECURITY_POLICY)
                .contains("connect-src 'self'")
                .contains("frame-ancestors 'none'")
                .contains("style-src 'self'")
                .contains("style-src-elem 'self' 'unsafe-inline'")
                .contains("style-src-attr 'none'")
                .doesNotContain("style-src-attr 'unsafe-inline'")
                .doesNotContain(" ws:")
                .doesNotContain(" wss:");
    }

    @Test
    void allowsOnlySwaggerUiPagesToBeEmbeddedByTheSameOrigin() {
        WebTestClient client = securityHeadersClient();

        for (String path : new String[]{"/swagger-ui.html", "/swagger-ui/index.html"}) {
            client.get()
                    .uri("https://localhost" + path)
                    .exchange()
                    .expectStatus().isOk()
                    .expectHeader().valueEquals(
                            "Content-Security-Policy",
                            BrowserSecurityHeaders.EMBEDDABLE_API_DOCS_CONTENT_SECURITY_POLICY
                    )
                    .expectHeader().valueEquals("X-Frame-Options", "SAMEORIGIN");
        }

        client.get()
                .uri("https://localhost/api-docs")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Content-Security-Policy", BrowserSecurityHeaders.CONTENT_SECURITY_POLICY)
                .expectHeader().valueEquals("X-Frame-Options", "DENY");

        org.assertj.core.api.Assertions.assertThat(
                        BrowserSecurityHeaders.EMBEDDABLE_API_DOCS_CONTENT_SECURITY_POLICY
                )
                .contains("frame-ancestors 'self'")
                .doesNotContain("frame-ancestors 'none'");
    }

    private WebTestClient securityHeadersClient() {
        var securityChain = ServerHttpSecurity.http()
                .headers(BrowserSecurityHeaders::configure)
                .authorizeExchange(exchanges -> exchanges.anyExchange().permitAll())
                .build();
        WebTestClient client = WebTestClient.bindToWebHandler(exchange -> exchange.getResponse().setComplete())
                .webFilter(new WebFilterChainProxy(securityChain))
                .build();
        return client;
    }
}
