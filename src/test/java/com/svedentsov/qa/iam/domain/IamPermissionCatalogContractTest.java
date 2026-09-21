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
    private static final String LEGACY_DICTIONARY_PERMISSION = "TOV_REFERENCE_EDIT";
    private static final String DICTIONARY_PERMISSION = "PUSH_QUALITY_DICTIONARY_EDIT";
    private static final String RETIRED_CALIBRATION_PERMISSION =
            "PUSH_QUALITY_PROMPT_CALIBRATE";
    private static final String RETIRED_POLICY_PERMISSION = "TOV_POLICY_PUBLISH";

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
        String goldenMigration = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V757__Create_all_llm_golden_dataset_program.sql"
        ));
        String goldenPermissionSeed = goldenMigration.substring(
            goldenMigration.indexOf("DO $push_quality_golden_permission$"),
            goldenMigration.indexOf("$push_quality_golden_permission$;")
                + "$push_quality_golden_permission$;".length()
        );
        String historicalSeed = Files.readString(Path.of(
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
        )) + System.lineSeparator() + Files.readString(Path.of(
            "src/main/resources/db/migration/"
                        + "V525__Seed_tone_of_voice_permissions.sql"
        )) + System.lineSeparator() + Files.readString(Path.of(
            "src/main/resources/db/migration/"
                        + "V546__Create_push_evaluator_definition_lifecycle.sql"
        )) + System.lineSeparator() + Files.readString(Path.of(
            "src/main/resources/db/migration/"
                        + "V733__Seed_push_evaluator_quality_permissions.sql"
        )) + System.lineSeparator() + goldenPermissionSeed;
        historicalSeed += System.lineSeparator() + Files.readString(Path.of(
            "src/main/resources/db/migration/"
                        + "V884__Seed_project_permissions_and_backfill_existing_roles.sql"
        ));
        historicalSeed += System.lineSeparator() + Files.readString(Path.of(
            "src/main/resources/db/migration/"
                        + "V888__Seed_push_quality_dataset_permissions_and_backfill_roles.sql"
        ));
        String genericCutover = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V579__Remove_push_quality_legacy_profile_storage.sql"
        ));
        String retiredPolicyCutover = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V582__Remove_retired_push_quality_policy_permission.sql"
        ));
        assertThat(genericCutover).contains(
                "SET code = '" + DICTIONARY_PERMISSION + "'",
                "WHERE code = '" + LEGACY_DICTIONARY_PERMISSION + "'",
                "WHERE code = '" + RETIRED_CALIBRATION_PERMISSION + "'",
                "DELETE FROM iam_permissions"
        );
        assertThat(retiredPolicyCutover).contains(
                "WHERE code = '" + RETIRED_POLICY_PERMISSION + "'",
                "SET required_permission = 'PUSH_QUALITY_PROFILE_PUBLISH'",
                "DELETE FROM iam_permissions"
        );

        Set<String> seeded = new LinkedHashSet<>();
        collectMatches(historicalSeed, SEEDED_PERMISSION, seeded);
        applyGenericPushQualityCutover(seeded);
        assertThat(seeded.remove(RETIRED_POLICY_PERMISSION)).isTrue();

        assertThat(seeded).containsExactlyInAnyOrderElementsOf(IamPermissionCatalog.codes());

        Set<String> seededEdges = new LinkedHashSet<>();
        Matcher matcher = SEEDED_DEPENDENCY.matcher(historicalSeed.substring(historicalSeed.indexOf(
                "INSERT INTO iam_permission_dependencies")));
        while (matcher.find()) {
            seededEdges.add(matcher.group(1) + "->" + matcher.group(2));
        }
        applyGenericPushQualityCutoverToEdges(seededEdges);
        seededEdges.removeIf(edge -> edge.contains(RETIRED_POLICY_PERMISSION));
        Set<String> catalogEdges = new LinkedHashSet<>();
        IamPermissionCatalog.definitions().forEach(definition -> definition.dependencies()
                .forEach(dependency -> catalogEdges.add(definition.code() + "->" + dependency)));
        assertThat(seededEdges).containsExactlyInAnyOrderElementsOf(catalogEdges);
    }

    private static void applyGenericPushQualityCutover(Set<String> permissions) {
        assertThat(permissions.remove(LEGACY_DICTIONARY_PERMISSION)).isTrue();
        assertThat(permissions.add(DICTIONARY_PERMISSION)).isTrue();
        assertThat(permissions.remove(RETIRED_CALIBRATION_PERMISSION)).isTrue();
    }

    private static void applyGenericPushQualityCutoverToEdges(Set<String> edges) {
        Set<String> effectiveEdges = new LinkedHashSet<>();
        for (String edge : edges) {
            if (edge.contains(RETIRED_CALIBRATION_PERMISSION)) {
                continue;
            }
            effectiveEdges.add(edge.replace(
                    LEGACY_DICTIONARY_PERMISSION,
                    DICTIONARY_PERMISSION
            ));
        }
        edges.clear();
        edges.addAll(effectiveEdges);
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
