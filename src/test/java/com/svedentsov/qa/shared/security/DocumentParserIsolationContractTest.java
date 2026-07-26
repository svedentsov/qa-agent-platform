package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentParserIsolationContractTest {

    @Test
    void deploymentKeepsParserOutOfApplicationAndDataNetwork() throws Exception {
        String compose = Files.readString(Path.of("docker-compose.yml"));
        String parserDockerfile = Files.readString(Path.of("Dockerfile.tika"));
        String dependencyLock = Files.readString(Path.of("gradle.lockfile"));

        assertThat(compose)
                .contains("document-parser:")
                .contains("APP_SECURITY_DOCUMENT_PARSER_BASE_URL=http://document-parser:9998")
                .contains("parser-net:")
                .contains("internal: true")
                .contains("read_only: true")
                .contains("no-new-privileges:true")
                .contains("pids: 128");
        assertThat(parserServiceBlock(compose))
                .contains("- parser-net")
                .doesNotContain("- data")
                .doesNotContain("environment:")
                .doesNotContain("volumes:")
                .doesNotContain("ports:");
        assertThat(parserDockerfile)
                .contains("TIKA_VERSION=3.3.2")
                .contains("sha512sum --check --strict")
                .contains("USER 35002:35002");
        assertThat(dependencyLock)
                .doesNotContain("org.apache.tika")
                .doesNotContain("org.apache.poi")
                .doesNotContain("org.apache.pdfbox");
    }

    private String parserServiceBlock(String compose) {
        int start = compose.indexOf("\n  document-parser:");
        int end = compose.indexOf("\n  ingress-relay:", start);
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return compose.substring(start, end);
    }
}
