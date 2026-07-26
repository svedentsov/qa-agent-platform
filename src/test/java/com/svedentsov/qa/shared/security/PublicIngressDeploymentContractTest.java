package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PublicIngressDeploymentContractTest {

    @Test
    void hostCaddyIsTheOnlyPublicIngressAndApplicationEgressIsClosed() throws Exception {
        String compose = read("docker-compose.yml");
        String relay = compose.substring(
                compose.indexOf("  ingress-relay:"),
                compose.indexOf("\n  rag-app:")
        );
        String application = compose.substring(
                compose.indexOf("\n  rag-app:") + 1,
                compose.indexOf("\n  postgres:")
        );
        String networks = compose.substring(
                compose.indexOf("\nnetworks:"),
                compose.indexOf("\nsecrets:")
        );
        String installer = read("scripts/security/Install-HostCaddy.ps1");

        assertThat(compose).doesNotContain(
                "\n  gateway:",
                "rag-gateway"
        );
        assertThat(relay).contains(
                "haproxy:3.2.21-alpine@sha256:",
                "container_name: rag-ingress-relay",
                "\"127.0.0.1:8080:8080\"",
                "./config/ingress/haproxy.cfg:/usr/local/etc/haproxy/haproxy.cfg:ro",
                "read_only: true",
                "no-new-privileges:true",
                "- ingress",
                "- edge"
        ).doesNotContain(
                "secrets:",
                "app-data",
                "data",
                "parser-net"
        );
        assertThat(application).contains(
                "- edge",
                "- data",
                "- parser-net"
        ).doesNotContain(
                "ports:",
                "- ingress"
        );
        assertThat(networks).contains(
                "  ingress:\n"
                        + "    driver: bridge\n",
                "  edge:\n"
                        + "    driver: bridge\n"
                        + "    # Host Caddy reaches the loopback-published application port.",
                "    internal: true"
        );
        assertThat(installer).contains(
                "$version = '2.11.4'",
                "$env:QA_UPSTREAM = '127.0.0.1:8080'",
                "-Algorithm SHA512"
        );
    }

    @Test
    void caddyIsTheSingleForwardedHeaderTrustBoundary() throws Exception {
        String caddyfile = read("Caddyfile");

        assertThat(caddyfile).contains(
                "protocols h1 h2",
                "{$QA_PUBLIC_HOST:qa.svedentsov.ru}",
                "reverse_proxy {$QA_UPSTREAM:127.0.0.1:8080}",
                "header_up -Forwarded",
                "header_up -X-Forwarded-Port",
                "header_up -X-Forwarded-Prefix",
                "header_up -X-Forwarded-Ssl",
                "header_up -X-Real-IP",
                "header_up -X-Url-Scheme",
                "Caddy is the only forwarded-header authority"
        ).doesNotContain(
                "trusted_proxies"
        );
    }

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
