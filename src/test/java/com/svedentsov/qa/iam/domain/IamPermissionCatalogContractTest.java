package com.svedentsov.qa.iam.domain;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IamPermissionCatalogContractTest {

    private static final Pattern REQUIRE_LITERAL = Pattern.compile(
            "permissionService\\s*\\.\\s*require\\s*\\(\\s*\"([A-Z][A-Z0-9_]+)\""
    );
    private static final Pattern SEEDED_PERMISSION = Pattern.compile(
            "'10000000-[0-9a-f-]{27}',\\s*'([A-Z][A-Z0-9_]+)'"
    );
    private static final Pattern SEEDED_DEPENDENCY = Pattern.compile(
            "\\('([A-Z][A-Z0-9_]+)',\\s*'([A-Z][A-Z0-9_]+)'\\)"
    );

    @Test
    void everyPermissionLiteralUsedByRequireIsKnown() throws IOException {
        Set<String> used = new LinkedHashSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            files.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> collectMatches(read(path), REQUIRE_LITERAL, used));
        }

        assertThat(used)
                .as("Every permissionService.require literal must be present in the IAM catalog")
                .isNotEmpty()
                .isSubsetOf(IamPermissionCatalog.codes());
    }

    @Test
    void flywaySeedAndExecutableCatalogCannotDrift() throws IOException {
        String seed = Files.readString(Path.of(
                "src/main/resources/db/migration/V412__Seed_iam_permission_catalog_and_system_roles.sql"
        )) + System.lineSeparator() + Files.readString(Path.of(
                "src/main/resources/db/migration/V417__Seed_audit_permission_catalog.sql"
        )) + System.lineSeparator() + Files.readString(Path.of(
                "src/main/resources/db/migration/V455__Seed_integration_permission_catalog.sql"
        )) + System.lineSeparator() + Files.readString(Path.of(
            "src/main/resources/db/migration/"
                        + "V515__Seed_push_profile_builder_permissions.sql"
        )) + System.lineSeparator() + Files.readString(Path.of(
            "src/main/resources/db/migration/"
                        + "V523__Seed_push_quality_llm_trace_permission.sql"
        ));
        Set<String> seeded = new LinkedHashSet<>();
        collectMatches(seed, SEEDED_PERMISSION, seeded);

        assertThat(seeded).containsExactlyInAnyOrderElementsOf(IamPermissionCatalog.codes());

        Set<String> seededEdges = new LinkedHashSet<>();
        Matcher matcher = SEEDED_DEPENDENCY.matcher(seed.substring(seed.indexOf(
                "INSERT INTO iam_permission_dependencies")));
        while (matcher.find()) {
            seededEdges.add(matcher.group(1) + "->" + matcher.group(2));
        }
        Set<String> catalogEdges = new LinkedHashSet<>();
        IamPermissionCatalog.definitions().forEach(definition -> definition.dependencies()
                .forEach(dependency -> catalogEdges.add(definition.code() + "->" + dependency)));
        assertThat(seededEdges).containsExactlyInAnyOrderElementsOf(catalogEdges);
    }

    @Test
    void adminWildcardIsHumanOnlyAndUnknownPermissionFailsClosed() {
        assertThat(IamPermissionCatalog.humanAdminWildcard())
                .contains(IamPermissionCatalog.IAM_USERS_MANAGE)
                .doesNotContain(IamPermissionCatalog.ORCHESTRATION_WORKER);
        assertThatThrownBy(() -> IamPermissionCatalog.requireDefinition("UNKNOWN_PERMISSION"))
                .isInstanceOf(IamPermissionCatalog.UnknownPermissionException.class);
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + path, exception);
        }
    }

    private static void collectMatches(String input, Pattern pattern, Set<String> target) {
        Matcher matcher = pattern.matcher(input);
        while (matcher.find()) {
            target.add(matcher.group(1));
        }
    }
}
