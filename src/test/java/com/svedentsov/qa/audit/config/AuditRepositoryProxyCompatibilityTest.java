package com.svedentsov.qa.audit.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards the default Spring Boot CGLIB exception-translation contract for repositories. */
class AuditRepositoryProxyCompatibilityTest {

    private static final Pattern FINAL_REPOSITORY = Pattern.compile(
            "@Repository[\\s\\S]*?public\\s+final\\s+class\\s+([A-Za-z0-9_]+)"
    );

    @Test
    void auditRepositoryImplementationsRemainSubclassProxyCompatible() throws IOException {
        Path auditSources = Path.of("src", "main", "java", "com", "svedentsov", "qa", "audit");
        assertThat(auditSources).isDirectory();

        try (var paths = Files.walk(auditSources)) {
            List<Path> incompatible = paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> containsFinalRepository(path))
                    .toList();

            assertThat(incompatible)
                    .as("@Repository beans are subclass-proxied when spring.aop.proxy-target-class=true")
                    .isEmpty();
        }
    }

    private boolean containsFinalRepository(Path source) {
        try {
            return FINAL_REPOSITORY.matcher(Files.readString(source)).find();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to inspect " + source, exception);
        }
    }
}
