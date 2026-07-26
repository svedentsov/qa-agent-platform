package com.svedentsov.qa.shared.security.outbound;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.net.InetAddress;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboundUriPolicyTest {

    @Test
    void allowsExactAllowlistedPublicHttpsHost() throws Exception {
        OutboundUriPolicy policy = policy(
                "docs.example.test",
                InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})
        );

        StepVerifier.create(policy.requireAllowed("https://docs.example.test/wiki", "test"))
                .assertNext(uri -> assertThat(uri).isEqualTo(URI.create("https://docs.example.test/wiki")))
                .verifyComplete();
    }

    @Test
    void rejectsEmptyAllowlist() {
        OutboundUriPolicy policy = new OutboundUriPolicy(
                "",
                "443",
                host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})}
        );

        StepVerifier.create(policy.requireAllowed("https://docs.example.test", "test"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("not allowlisted"))
                .verify();
    }

    @Test
    void rejectsHttpUserInfoQueryAndIpLiterals() {
        OutboundUriPolicy policy = policy("docs.example.test", publicAddress());

        assertRejected(policy, "http://docs.example.test");
        assertRejected(policy, "https://user@docs.example.test");
        assertRejected(policy, "https://docs.example.test?next=https://evil.example");
        assertRejected(policy, "https://127.0.0.1");
        assertRejected(policy, "https://[::1]");
    }

    @Test
    void rejectsAllowlistedHostWhenDnsReturnsPrivateAddress() throws Exception {
        OutboundUriPolicy policy = policy("docs.example.test", InetAddress.getByName("10.0.0.5"));

        StepVerifier.create(policy.requireAllowed("https://docs.example.test", "test"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("non-public"))
                .verify();
    }

    @Test
    void acceptsRelativeSameOriginPaginationAndRejectsCrossOrigin() {
        OutboundUriPolicy policy = policy("docs.example.test", publicAddress());
        URI base = URI.create("https://docs.example.test/wiki");

        assertThat(policy.requireSameOrigin(base, "/wiki/rest/api/content?start=25", "pagination"))
                .isEqualTo(URI.create("https://docs.example.test/wiki/rest/api/content?start=25"));
        assertThatThrownBy(() -> policy.requireSameOrigin(
                base,
                "https://evil.example/collect",
                "pagination"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cross-origin");
    }

    private void assertRejected(OutboundUriPolicy policy, String uri) {
        StepVerifier.create(policy.requireAllowed(uri, "test"))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    private OutboundUriPolicy policy(String allowedHost, InetAddress address) {
        return new OutboundUriPolicy(allowedHost, "443", host -> new InetAddress[]{address});
    }

    private InetAddress publicAddress() {
        try {
            return InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34});
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
