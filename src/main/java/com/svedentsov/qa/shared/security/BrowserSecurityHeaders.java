package com.svedentsov.qa.shared.security;

import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.header.CompositeServerHttpHeadersWriter;
import org.springframework.security.web.server.header.ContentSecurityPolicyServerHttpHeadersWriter;
import org.springframework.security.web.server.header.CrossOriginOpenerPolicyServerHttpHeadersWriter;
import org.springframework.security.web.server.header.ReferrerPolicyServerHttpHeadersWriter;
import org.springframework.security.web.server.header.ServerHttpHeadersWriter;
import org.springframework.security.web.server.header.ServerWebExchangeDelegatingServerHttpHeadersWriter;
import org.springframework.security.web.server.header.XFrameOptionsServerHttpHeadersWriter;
import org.springframework.security.web.server.util.matcher.NegatedServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.OrServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.PathPatternParserServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;

import java.time.Duration;

final class BrowserSecurityHeaders {

    static final String CONTENT_SECURITY_POLICY = contentSecurityPolicy("'none'");
    static final String EMBEDDABLE_API_DOCS_CONTENT_SECURITY_POLICY = contentSecurityPolicy("'self'");

    private static final ServerWebExchangeMatcher API_DOCS_FRAME_MATCHER = new OrServerWebExchangeMatcher(
            new PathPatternParserServerWebExchangeMatcher("/swagger-ui.html"),
            new PathPatternParserServerWebExchangeMatcher("/swagger-ui/**")
    );

    private static final ServerHttpHeadersWriter DEFAULT_FRAME_PROTECTION = frameProtection(
            CONTENT_SECURITY_POLICY,
            XFrameOptionsServerHttpHeadersWriter.Mode.DENY
    );

    private static final ServerHttpHeadersWriter API_DOCS_FRAME_PROTECTION = frameProtection(
            EMBEDDABLE_API_DOCS_CONTENT_SECURITY_POLICY,
            XFrameOptionsServerHttpHeadersWriter.Mode.SAMEORIGIN
    );

    private BrowserSecurityHeaders() {
    }

    private static String contentSecurityPolicy(String frameAncestors) {
        return String.join("; ",
                "default-src 'self'",
                "base-uri 'self'",
                "object-src 'none'",
                "frame-ancestors " + frameAncestors,
                "form-action 'self'",
                "script-src 'self'",
                "style-src 'self'",
                "style-src-elem 'self' 'unsafe-inline'",
                "style-src-attr 'none'",
                "img-src 'self' data: blob:",
                "font-src 'self' data:",
                "connect-src 'self'",
                "worker-src 'self' blob:"
        );
    }

    private static ServerHttpHeadersWriter frameProtection(
            String contentSecurityPolicy,
            XFrameOptionsServerHttpHeadersWriter.Mode frameOptions
    ) {
        ContentSecurityPolicyServerHttpHeadersWriter contentSecurityPolicyWriter =
                new ContentSecurityPolicyServerHttpHeadersWriter();
        contentSecurityPolicyWriter.setPolicyDirectives(contentSecurityPolicy);

        XFrameOptionsServerHttpHeadersWriter frameOptionsWriter = new XFrameOptionsServerHttpHeadersWriter();
        frameOptionsWriter.setMode(frameOptions);

        return new CompositeServerHttpHeadersWriter(contentSecurityPolicyWriter, frameOptionsWriter);
    }

    static void configure(ServerHttpSecurity.HeaderSpec headers) {
        headers
                .frameOptions(ServerHttpSecurity.HeaderSpec.FrameOptionsSpec::disable)
                .writer(new ServerWebExchangeDelegatingServerHttpHeadersWriter(
                        API_DOCS_FRAME_MATCHER,
                        API_DOCS_FRAME_PROTECTION
                ))
                .writer(new ServerWebExchangeDelegatingServerHttpHeadersWriter(
                        new NegatedServerWebExchangeMatcher(API_DOCS_FRAME_MATCHER),
                        DEFAULT_FRAME_PROTECTION
                ))
                .referrerPolicy(referrer -> referrer.policy(
                        ReferrerPolicyServerHttpHeadersWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN
                ))
                .permissionsPolicy(policy -> policy.policy(
                        "camera=(), microphone=(), geolocation=(), payment=(), usb=()"
                ))
                .crossOriginOpenerPolicy(policy -> policy.policy(
                        CrossOriginOpenerPolicyServerHttpHeadersWriter.CrossOriginOpenerPolicy.SAME_ORIGIN
                ))
                .hsts(hsts -> hsts
                        .maxAge(Duration.ofDays(365))
                        .includeSubdomains(true)
                        .preload(true));
    }
}
