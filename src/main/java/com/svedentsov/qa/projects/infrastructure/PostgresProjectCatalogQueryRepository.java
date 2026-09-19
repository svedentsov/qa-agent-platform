package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.projects.application.ProjectCatalogQuery;
import com.svedentsov.qa.projects.application.ProjectCatalogQueryPage;
import com.svedentsov.qa.projects.application.ProjectCatalogQueryRepository;
import com.svedentsov.qa.projects.application.ProjectCatalogQueryRow;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL implementation of the bounded, scope-aware catalog query. */
@Component
public final class PostgresProjectCatalogQueryRepository
    implements ProjectCatalogQueryRepository {

    private final DatabaseClient databaseClient;
    private final TransactionalOperator reads;

    public PostgresProjectCatalogQueryRepository(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        DefaultTransactionDefinition definition = new DefaultTransactionDefinition();
        definition.setReadOnly(true);
        definition.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.reads = TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager"),
                definition);
    }

    @Override
    public Mono<ProjectCatalogQueryPage> findPage(ProjectCatalogQuery query) {
        SqlSpec spec = SqlSpec.from(query);
        Mono<Long> total = bind(databaseClient.sql(countSql(spec)), spec, false)
                .map((row, metadata) -> number(row, "total_items"))
                .one()
                .defaultIfEmpty(0L);
        Mono<List<ProjectCatalogQueryRow>> items = bind(
                        databaseClient.sql(pageSql(query, spec)), spec, true)
                .map((row, metadata) -> mapRow(row))
                .all()
                .collectList();
        return total.flatMap(totalItems -> items.map(pageItems ->
                        new ProjectCatalogQueryPage(pageItems, totalItems)))
                .as(reads::transactional);
    }

    private static String countSql(SqlSpec spec) {
        return """
                SELECT COUNT(*)::bigint AS total_items
                  FROM test_case_projects p
                %s
                """.formatted(spec.whereClause());
    }

    private static String pageSql(ProjectCatalogQuery query, SqlSpec spec) {
        String projectOrder = orderBy(query, "p");
        String pageOrder = orderBy(query, "page");
        return """
                WITH page AS (
                    SELECT p.id,
                           p.name,
                           p.description,
                           p.confluence_url,
                           p.jira_project_key,
                           p.status,
                           p.created_by,
                           p.created_at,
                           p.updated_at
                      FROM test_case_projects p
                    %s
                     ORDER BY %s
                     LIMIT :limit OFFSET :offset
                )
                SELECT page.id,
                       page.name,
                       page.description,
                       page.confluence_url,
                       page.jira_project_key,
                       page.status,
                       page.created_by,
                       page.created_at,
                       page.updated_at,
                       COUNT(tc.id)::bigint AS total_test_cases
                  FROM page
                  LEFT JOIN test_cases tc ON tc.project_id = page.id
                 GROUP BY page.id,
                          page.name,
                          page.description,
                          page.confluence_url,
                          page.jira_project_key,
                          page.status,
                          page.created_by,
                          page.created_at,
                          page.updated_at
                 ORDER BY %s
                """.formatted(spec.whereClause(), projectOrder, pageOrder);
    }

    private static String orderBy(ProjectCatalogQuery query, String alias) {
        String direction = query.direction() == ProjectCatalogQuery.Direction.ASC
                ? "ASC"
                : "DESC";
        return switch (query.sort()) {
            case NAME -> "LOWER(" + alias + ".name) " + direction
                    + " NULLS LAST, " + alias + ".id " + direction;
            case CREATED_AT -> alias + ".created_at " + direction
                    + " NULLS LAST, " + alias + ".id " + direction;
            case UPDATED_AT -> alias + ".updated_at " + direction
                    + " NULLS LAST, " + alias + ".id " + direction;
        };
    }

    private static DatabaseClient.GenericExecuteSpec bind(
            DatabaseClient.GenericExecuteSpec statement,
            SqlSpec spec,
            boolean page
    ) {
        if (spec.status() != null) {
            statement = statement.bind("status", spec.status());
        }
        if (spec.searchPattern() != null) {
            statement = statement.bind("searchPattern", spec.searchPattern());
        }
        if (spec.projectIds().length > 0) {
            statement = statement.bind("projectIds", spec.projectIds());
        }
        for (int index = 0; index < spec.ownerValues().size(); index++) {
            statement = statement.bind("owner" + index, spec.ownerValues().get(index));
        }
        if (page) {
            statement = statement.bind("limit", spec.limit())
                    .bind("offset", spec.offset());
        }
        return statement;
    }

    private static ProjectCatalogQueryRow mapRow(Row row) {
        return new ProjectCatalogQueryRow(
                row.get("id", UUID.class),
                row.get("name", String.class),
                row.get("description", String.class),
                row.get("confluence_url", String.class),
                row.get("jira_project_key", String.class),
                TestCaseProject.ProjectStatus.valueOf(
                        row.get("status", String.class)),
                row.get("created_by", String.class),
                row.get("created_at", java.time.OffsetDateTime.class),
                row.get("updated_at", java.time.OffsetDateTime.class),
                number(row, "total_test_cases")
        );
    }

    private static long number(Row row, String column) {
        Number value = row.get(column, Number.class);
        return value == null ? 0L : value.longValue();
    }

    private record SqlSpec(
            String whereClause,
            String status,
            String searchPattern,
            UUID[] projectIds,
            List<String> ownerValues,
            long offset,
            int limit
    ) {
        private static SqlSpec from(ProjectCatalogQuery query) {
            List<String> predicates = new ArrayList<>();
            List<String> ownerValues = new ArrayList<>();
            predicates.add("1 = 1");
            if (query.status() != null) {
                predicates.add("p.status = :status");
            }
            String searchPattern = null;
            if (!query.search().isBlank()) {
                searchPattern = "%" + escapeLike(query.search().toLowerCase(Locale.ROOT)) + "%";
                predicates.add("(LOWER(COALESCE(p.name, '')) LIKE :searchPattern ESCAPE '\\'"
                        + " OR LOWER(COALESCE(p.description, '')) LIKE :searchPattern ESCAPE '\\'"
                        + " OR LOWER(COALESCE(p.jira_project_key, '')) LIKE :searchPattern ESCAPE '\\')");
            }

            UUID[] projectIds = query.scope().administrator()
                    ? new UUID[0]
                    : query.scope().projectIds().toArray(UUID[]::new);
            if (!query.scope().administrator()) {
                List<String> scopePredicates = new ArrayList<>();
                if (projectIds.length > 0) {
                    scopePredicates.add("p.id = ANY(:projectIds)");
                }
                addOwnerPredicate(ownerValues, scopePredicates,
                        query.scope().userId());
                addOwnerPredicate(ownerValues, scopePredicates,
                        query.scope().username());
                predicates.add(scopePredicates.isEmpty()
                        ? "FALSE"
                        : "(" + String.join(" OR ", scopePredicates) + ")");
            }
            return new SqlSpec(
                    "WHERE " + String.join(" AND ", predicates),
                    query.status() == null ? null : query.status().name(),
                    searchPattern,
                    projectIds,
                    List.copyOf(ownerValues),
                    (long) query.page() * query.limit(),
                    query.limit()
            );
        }

        private static void addOwnerPredicate(
                List<String> ownerValues,
                List<String> scopePredicates,
                String owner
        ) {
            if (owner == null || owner.isBlank()) {
                return;
            }
            String normalized = owner.trim();
            int existing = -1;
            for (int index = 0; index < ownerValues.size(); index++) {
                if (ownerValues.get(index).equalsIgnoreCase(normalized)) {
                    existing = index;
                    break;
                }
            }
            if (existing < 0) {
                existing = ownerValues.size();
                ownerValues.add(normalized);
            }
            scopePredicates.add(
                    "LOWER(BTRIM(p.created_by)) = LOWER(BTRIM(:owner" + existing + "))");
        }

        private static String escapeLike(String value) {
            return value.replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_");
        }
    }
}
