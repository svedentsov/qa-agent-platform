package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.projects.api.ProjectDeletionBlocker;
import com.svedentsov.qa.projects.api.ProjectUsageItem;
import com.svedentsov.qa.projects.application.ProjectUsageRegistry;
import com.svedentsov.qa.projects.application.ProjectUsageSnapshot;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL-backed project usage boundary.
 *
 * <p>The metadata query deliberately includes the column type and the
 * direct database guard. UUID columns are compared as UUIDs; text columns
 * use the canonical PostgreSQL project-reference parser installed by V874.
 * A table is eligible for hard-delete only when its project column has a
 * direct FK or the exact V874 text-reference trigger. Counts use indexed
 * equality predicates and the whole provider has a wall-clock budget. An
 * unprotected dependency blocks only hard delete; typed usage counts remain
 * available. A timeout or unsupported type is degraded rather than
 * represented as zero.</p>
 */
@Component
public final class PostgresProjectUsageRegistry implements ProjectUsageRegistry {

    // The production catalog contains hundreds of project-scoped tables. Keep
    // the check bounded, but allow one complete, safe scan instead of turning
    // a healthy slow response into a false "usage unavailable" blocker.
    private static final Duration USAGE_TIMEOUT = Duration.ofSeconds(8);

    private static final String TABLES_SQL = """
            SELECT n.nspname AS table_schema,
                   c.relname AS table_name,
                   ic.udt_name,
                   EXISTS (
                       SELECT 1
                         FROM pg_catalog.pg_constraint project_fk
                         JOIN pg_catalog.pg_attribute parent_id
                           ON parent_id.attrelid =
                                  'public.test_case_projects'::REGCLASS
                          AND parent_id.attname = 'id'
                          AND NOT parent_id.attisdropped
                        WHERE project_fk.contype = 'f'
                          AND project_fk.conrelid = c.oid
                          AND project_fk.confrelid =
                                  'public.test_case_projects'::REGCLASS
                          AND project_fk.conkey = ARRAY[a.attnum]::SMALLINT[]
                          AND project_fk.confkey =
                                  ARRAY[parent_id.attnum]::SMALLINT[]
                   )
                   OR (
                       ic.udt_name IN ('text', 'varchar', 'bpchar')
                       AND EXISTS (
                       SELECT 1
                         FROM pg_catalog.pg_trigger project_guard
                         JOIN pg_catalog.pg_proc guard_function
                           ON guard_function.oid = project_guard.tgfoid
                         JOIN pg_catalog.pg_namespace function_namespace
                           ON function_namespace.oid =
                                  guard_function.pronamespace
                        WHERE project_guard.tgrelid = c.oid
                          AND NOT project_guard.tgisinternal
                          AND project_guard.tgenabled IN ('O', 'A')
                          AND project_guard.tgname =
                                  'trg_project_reference_v874_' || c.oid::text
                          AND function_namespace.nspname = 'public'
                          AND guard_function.proname =
                                  'guard_project_reference_v874'
                          AND project_guard.tgnargs = 0
                          AND project_guard.tgqual IS NULL
                          AND project_guard.tgtype = 23
                          AND cardinality(project_guard.tgattr) = 1
                          AND project_guard.tgattr[0] = a.attnum
                       )
                   ) AS protected_by_project_reference
              FROM pg_catalog.pg_class c
              JOIN pg_catalog.pg_namespace n
                ON n.oid = c.relnamespace
              JOIN pg_catalog.pg_attribute a
                ON a.attrelid = c.oid
               AND a.attname = 'project_id'
               AND NOT a.attisdropped
              LEFT JOIN information_schema.columns ic
                ON ic.table_schema = n.nspname
               AND ic.table_name = c.relname
               AND ic.column_name = a.attname
             WHERE n.nspname = 'public'
               AND c.relkind IN ('r', 'p', 'f')
               AND c.relname <> 'test_case_projects'
               AND NOT EXISTS (
                       SELECT 1
                         FROM pg_catalog.pg_inherits i
                        WHERE i.inhrelid = c.oid
                   )
             ORDER BY n.nspname, c.relname
            """;

    private static final List<ModuleDefinition> MODULES = List.of(
            new ModuleDefinition("TESTING", "Тестирование", true),
            new ModuleDefinition("ISSUES", "Задачи", true),
            new ModuleDefinition("PUSH_QUALITY", "Качество push", true),
            new ModuleDefinition("AUDIT", "Аудит", true),
            new ModuleDefinition("AGENTOPS", "AgentOps", false),
            new ModuleDefinition("OTHER", "Связанные данные", false)
    );

    private final DatabaseClient databaseClient;

    public PostgresProjectUsageRegistry(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<ProjectUsageSnapshot> summarize(UUID projectId) {
        if (projectId == null) {
            return Mono.error(new IllegalArgumentException("projectId is required"));
        }
        return databaseClient.sql(TABLES_SQL)
                .map((row, metadata) -> new TableRef(
                        row.get("table_schema", String.class),
                        row.get("table_name", String.class),
                        row.get("udt_name", String.class),
                        Boolean.TRUE.equals(row.get(
                                "protected_by_project_reference", Boolean.class))))
                .all()
                .collectList()
                .flatMap(tables -> count(tables, projectId))
                .timeout(USAGE_TIMEOUT)
                .onErrorResume(ignored -> Mono.just(failed(projectId,
                        "USAGE_UNAVAILABLE")));
    }

    private Mono<ProjectUsageSnapshot> count(List<TableRef> tables, UUID projectId) {
        List<TableRef> dependencies = tables.stream()
                .filter(table -> !"test_case_projects".equals(table.tableName()))
                .toList();

        if (dependencies.isEmpty()) {
            return Mono.just(snapshot(projectId, Map.of(), List.of(), false));
        }

        boolean unsafeForDelete = dependencies.stream()
                .anyMatch(table -> !table.protectedByProjectReference());
        List<String> unavailableModules = dependencies.stream()
                .filter(table -> !supportedType(table.udtName()))
                .map(table -> moduleFor(table.tableName()))
                .distinct()
                .toList();
        List<TableRef> countable = dependencies.stream()
                .filter(table -> supportedType(table.udtName()))
                .toList();
        if (countable.isEmpty()) {
            return Mono.just(snapshot(projectId, Map.of(), unavailableModules, true));
        }

        String sql = countable.stream()
                .map(table -> "SELECT '" + moduleFor(table.tableName())
                        + "' AS module, COUNT(*)::bigint AS usage_count FROM "
                        + quote(table.schema()) + "." + quote(table.tableName())
                        + " WHERE " + projectPredicate(table.udtName()))
                .collect(java.util.stream.Collectors.joining(" UNION ALL "));

        DatabaseClient.GenericExecuteSpec statement = databaseClient.sql(sql)
                .bind("projectUuid", projectId);

        return statement
                .map((row, metadata) -> new CountRow(
                        row.get("module", String.class),
                        value(row, "usage_count")))
                .all()
                .collectList()
                .map(rows -> {
                    Map<String, Long> counts = new LinkedHashMap<>();
                    rows.forEach(row -> counts.merge(
                            row.module(), row.count(), Long::sum));
                    return snapshot(projectId, counts, unavailableModules,
                            unsafeForDelete || !unavailableModules.isEmpty());
                });
    }

    private ProjectUsageSnapshot snapshot(
            UUID projectId,
            Map<String, Long> counts,
            List<String> unavailableModules,
            boolean unsafeForDelete
    ) {
        List<ProjectUsageItem> usage = new ArrayList<>();
        List<ProjectDeletionBlocker> blockers = new ArrayList<>();
        for (ModuleDefinition module : MODULES) {
            if (unavailableModules.contains(module.code())) {
                usage.add(ProjectUsageItem.failed(
                        module.code(), module.label(), projectId, module.visible()));
                continue;
            }
            long count = counts.getOrDefault(module.code(), 0L);
            usage.add(ProjectUsageItem.available(
                    module.code(), module.label(), count, projectId,
                    count > 0, module.visible()));
            if (count > 0) {
                blockers.add(ProjectDeletionBlocker.of(module.code(), count));
            }
        }
        if (unsafeForDelete) {
            blockers.add(ProjectDeletionBlocker.of("SAFE_DELETE_UNAVAILABLE", null));
        }
        return new ProjectUsageSnapshot(usage, blockers, blockers.isEmpty());
    }

    private ProjectUsageSnapshot failed(UUID projectId, String blockerCode) {
        List<ProjectUsageItem> usage = MODULES.stream()
                .filter(ModuleDefinition::visible)
                .map(module -> ProjectUsageItem.failed(
                        module.code(), module.label(), projectId, true))
                .toList();
        return new ProjectUsageSnapshot(
                usage,
                List.of(ProjectDeletionBlocker.of(blockerCode, null)),
                false
        );
    }

    private static String moduleFor(String tableName) {
        String normalized = tableName == null
                ? ""
                : tableName.toLowerCase(Locale.ROOT);
        if (normalized.equals("issues") || normalized.startsWith("issue_")) {
            return "ISSUES";
        }
        if (normalized.equals("test_cases")
                || normalized.startsWith("test_case_")
                || normalized.startsWith("test_run")
                || normalized.startsWith("test_suite")
                || normalized.equals("requirements")
                || normalized.startsWith("requirement_")) {
            return "TESTING";
        }
        if (normalized.startsWith("push_")) {
            return "PUSH_QUALITY";
        }
        if (normalized.contains("audit")) {
            return "AUDIT";
        }
        if (normalized.startsWith("agentops_")) {
            return "AGENTOPS";
        }
        return "OTHER";
    }

    private static boolean supportedType(String udtName) {
        return isUuid(udtName) || isText(udtName);
    }

    private static boolean isUuid(String udtName) {
        return "uuid".equalsIgnoreCase(udtName);
    }

    private static boolean isText(String udtName) {
        return "varchar".equalsIgnoreCase(udtName)
                || "text".equalsIgnoreCase(udtName)
                || "bpchar".equalsIgnoreCase(udtName);
    }

    private static String projectPredicate(String udtName) {
        if (isUuid(udtName)) {
            return quote("project_id") + " = :projectUuid";
        }
        return "public.project_reference_uuid_v874(" + quote("project_id")
                + "::text) = :projectUuid";
    }

    private static String quote(String value) {
        if (value == null || !value.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Unsafe database identifier");
        }
        return "\"" + value + "\"";
    }

    private static Long value(Row row, String column) {
        Number number = row.get(column, Number.class);
        return number == null ? 0L : number.longValue();
    }

    private record TableRef(
            String schema,
            String tableName,
            String udtName,
            boolean protectedByProjectReference
    ) {
    }

    private record CountRow(String module, long count) {
    }

    private record ModuleDefinition(String code, String label, boolean visible) {
    }
}
