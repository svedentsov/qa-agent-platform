package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.api.ProjectCapabilities;
import com.svedentsov.qa.projects.api.ProjectCreateRequest;
import com.svedentsov.qa.projects.api.ProjectDeletionBlocker;
import com.svedentsov.qa.projects.api.ProjectDetailResponse;
import com.svedentsov.qa.projects.api.ProjectPageResponse;
import com.svedentsov.qa.projects.api.ProjectSummaryResponse;
import com.svedentsov.qa.projects.api.ProjectUsageResponse;
import com.svedentsov.qa.projects.api.ProjectPatchRequest;
import com.svedentsov.qa.projects.api.ProjectUsageItem;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.service.ProjectService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Application boundary for the canonical platform project catalog. */
@Service
public final class ProjectCatalogService {

    public static final int DEFAULT_LIMIT = 25;
    public static final int MAX_LIMIT = 100;
    public static final int MAX_PAGE = 100_000;
    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_DESCRIPTION_LENGTH = 10_000;
    public static final int MAX_CONFLUENCE_URL_LENGTH = 1_024;
    public static final int MAX_JIRA_PROJECT_KEY_LENGTH = 50;

    private static final Set<String> GLOBAL_AUTHORITIES =
            Set.of("ADMIN", "ROLE_ADMIN");

    private final ProjectService projectService;
    private final ProjectCatalogQueryRepository catalogQueryRepository;
    private final ProjectAccessPolicy accessPolicy;
    private final ProjectUsageRegistry usageRegistry;
    private final ProjectDeletionService deletionService;
    private final PermissionDecisionService permissionDecisions;

    public ProjectCatalogService(
            ProjectService projectService,
            ProjectCatalogQueryRepository catalogQueryRepository,
            ProjectAccessPolicy accessPolicy,
            ProjectUsageRegistry usageRegistry,
            ProjectDeletionService deletionService,
            PermissionDecisionService permissionDecisions
    ) {
        this.projectService = Objects.requireNonNull(projectService, "projectService");
        this.catalogQueryRepository = Objects.requireNonNull(
                catalogQueryRepository, "catalogQueryRepository");
        this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy");
        this.usageRegistry = Objects.requireNonNull(usageRegistry, "usageRegistry");
        this.deletionService = Objects.requireNonNull(deletionService, "deletionService");
        this.permissionDecisions = Objects.requireNonNull(
                permissionDecisions, "permissionDecisions");
    }

    public Mono<ProjectPageResponse> list(
            String status,
            String query,
            String sort,
            String direction,
            int page,
            int limit
    ) {
        TestCaseProject.ProjectStatus requestedStatus = parseStatus(status);
        String normalizedQuery = normalizeQuery(query);
        String normalizedSort = normalizeSort(sort);
        boolean descending = parseDirection(direction);
        int normalizedPage = normalizePage(page);
        int normalizedLimit = normalizeLimit(limit);

        return accessPolicy.requireView()
                .flatMap(identity -> catalogQueryRepository.findPage(
                                new ProjectCatalogQuery(
                                        requestedStatus,
                                        normalizedQuery,
                                        querySort(normalizedSort),
                                        descending
                                                ? ProjectCatalogQuery.Direction.DESC
                                                : ProjectCatalogQuery.Direction.ASC,
                                        normalizedPage,
                                        normalizedLimit,
                                        queryScope(identity)))
                        .map(pageResult -> {
                            long totalItems = pageResult.totalItems();
                            int totalPages = totalItems == 0
                                    ? 0
                                    : (int) ((totalItems + normalizedLimit - 1) / normalizedLimit);
                            List<ProjectSummaryResponse> items = pageResult.items().stream()
                                    .map(project -> toSummary(project, identity))
                                    .toList();
                            return new ProjectPageResponse(
                            items,
                            normalizedPage,
                            normalizedLimit,
                            totalItems,
                            totalPages,
                            normalizedPage + 1 < totalPages,
                            normalizedPage > 0 && totalPages > 0,
                            accessPolicy.canCreateProject(identity)
                            );
                        }));
    }

    public Mono<ProjectDetailResponse> get(UUID projectId) {
        return accessPolicy.requireProjectAccess(projectId, "PROJECT_CATALOG_SCOPE")
                .flatMap(identity -> projectService.getProject(projectId)
                        .flatMap(project -> toDetail(project, identity)));
    }

    public Mono<ProjectUsageResponse> usage(UUID projectId) {
        return accessPolicy.requireProjectAccess(projectId, "PROJECT_CATALOG_SCOPE")
                .flatMap(ignored -> usageRegistry.summarize(projectId))
                .flatMap(this::visibleSnapshot)
                .map(snapshot -> new ProjectUsageResponse(
                        projectId,
                        snapshot.usage(),
                        snapshot.deletionBlockers(),
                        snapshot.deletable()
                ));
    }

    public Mono<ProjectDetailResponse> create(ProjectCreateRequest request) {
        if (request == null) {
            return Mono.error(new ProjectValidationException(
                    "Тело запроса проекта обязательно"));
        }
        validateCreate(request);
        return accessPolicy.requireCreate()
                .flatMap(identity -> projectService.createProject(
                        new CreateProjectRequest(
                                normalizeRequired(request.name()),
                                normalizeNullable(request.description()),
                                normalizeNullable(request.confluenceUrl()),
                                normalizeNullable(request.jiraProjectKey())
                        ),
                        actor(identity)))
                .onErrorMap(IllegalArgumentException.class,
                        ignored -> new ProjectNameConflictException())
                .flatMap(response -> accessPolicy.currentAuthenticatedIdentity()
                        .flatMap(identity -> toDetail(response, identity)));
    }

    public Mono<ProjectDetailResponse> patch(UUID projectId, ProjectPatchRequest request) {
        if (request == null || request.isEmpty()) {
            return Mono.error(new ProjectValidationException(
                    "PATCH должен содержать хотя бы одно поле"));
        }
        validatePatch(request);
        return accessPolicy.requireProjectAction(
                        projectId, "PROJECT_CATALOG_SCOPE", ProjectAction.EDIT)
                .flatMap(identity -> projectService.patchProject(
                                projectId, request, actor(identity))
                        .onErrorMap(IllegalArgumentException.class,
                                ignored -> new ProjectNameConflictException())
                        .flatMap(response -> toDetail(response, identity)));
    }

    public Mono<Void> archive(UUID projectId) {
        return accessPolicy.requireProjectAction(
                        projectId, "PROJECT_CATALOG_SCOPE", ProjectAction.ARCHIVE)
                .flatMap(ignored -> projectService.archiveProject(projectId));
    }

    public Mono<Void> restore(UUID projectId) {
        return accessPolicy.requireProjectAction(
                        projectId, "PROJECT_CATALOG_SCOPE", ProjectAction.RESTORE)
                .flatMap(ignored -> projectService.unarchiveProject(projectId));
    }

    public Mono<Void> delete(UUID projectId) {
        return accessPolicy.requireProjectAction(
                        projectId, "PROJECT_CATALOG_SCOPE", ProjectAction.DELETE)
                .then(Mono.defer(() -> deletionService.deleteIfUnused(projectId)));
    }

    private Mono<ProjectDetailResponse> toDetail(
            ProjectResponse project,
            RequestIdentity identity
    ) {
        return usageRegistry.summarize(project.id())
                .flatMap(this::visibleSnapshot)
                .map(snapshot -> new ProjectDetailResponse(
                        project.id(),
                        project.name(),
                        project.description(),
                        project.confluenceUrl(),
                        project.jiraProjectKey(),
                        project.status(),
                        project.createdBy(),
                        project.createdAt(),
                        project.updatedAt(),
                        project.totalTestCases(),
                        capabilities(project, identity),
                        snapshot.usage(),
                        snapshot.deletionBlockers(),
                        snapshot.deletable()
                ));
    }

    private Mono<ProjectUsageSnapshot> visibleSnapshot(ProjectUsageSnapshot snapshot) {
        return permissionDecisions.can(IamPermissionCatalog.AUDIT_VIEW)
                .onErrorReturn(false)
                .map(canViewAudit -> redactHiddenUsage(
                        canViewAudit ? snapshot : redactAudit(snapshot)));
    }

    /**
     * Providers may need hidden counts for the server-side delete guard, but
     * those details are not part of the public project response.
     */
    private static ProjectUsageSnapshot redactHiddenUsage(ProjectUsageSnapshot snapshot) {
        List<ProjectUsageItem> usage = snapshot.usage().stream()
                .map(item -> item.visible()
                        ? item
                        : new ProjectUsageItem(
                                item.module(),
                                "Связанные данные",
                                null,
                                ProjectUsageItem.CountState.FORBIDDEN,
                                null,
                                item.blocksDeletion(),
                                false))
                .toList();
        List<ProjectDeletionBlocker> blockers = snapshot.deletionBlockers().stream()
                .map(blocker -> isHiddenModule(blocker.code())
                        ? new ProjectDeletionBlocker(
                                blocker.code(), "Связанные данные", null)
                        : blocker)
                .toList();
        return new ProjectUsageSnapshot(usage, blockers, snapshot.deletable());
    }

    private static boolean isHiddenModule(String code) {
        return "AGENTOPS".equals(code) || "OTHER".equals(code);
    }

    private static ProjectUsageSnapshot redactAudit(ProjectUsageSnapshot snapshot) {
        List<ProjectUsageItem> usage = snapshot.usage().stream()
                .map(item -> "AUDIT".equals(item.module())
                        ? new ProjectUsageItem(
                                item.module(),
                                item.label(),
                                null,
                                ProjectUsageItem.CountState.FORBIDDEN,
                                null,
                                item.blocksDeletion(),
                                false)
                        : item)
                .toList();
        List<ProjectDeletionBlocker> blockers = snapshot.deletionBlockers().stream()
                .map(blocker -> "AUDIT".equals(blocker.code())
                        ? new ProjectDeletionBlocker(
                                "AUDIT", "Связанные данные", null)
                        : blocker)
                .toList();
        return new ProjectUsageSnapshot(usage, blockers, snapshot.deletable());
    }

    private ProjectSummaryResponse toSummary(
            ProjectCatalogQueryRow project,
            RequestIdentity identity
    ) {
        return new ProjectSummaryResponse(
                project.id(),
                project.name(),
                project.description(),
                project.confluenceUrl(),
                project.jiraProjectKey(),
                project.status(),
                project.createdBy(),
                project.createdAt(),
                project.updatedAt(),
                project.totalTestCases(),
                capabilities(project.id(), project.createdBy(), project.status(), identity)
        );
    }

    private ProjectCapabilities capabilities(
            ProjectResponse project,
            RequestIdentity identity
    ) {
        return capabilities(
                project.id(), project.createdBy(), project.status(), identity);
    }

    private ProjectCapabilities capabilities(
            UUID projectId,
            String createdBy,
            TestCaseProject.ProjectStatus status,
            RequestIdentity identity
    ) {
        return accessPolicy.capabilities(
                identity,
                projectId,
                createdBy,
                status);
    }

    private static TestCaseProject.ProjectStatus parseStatus(String status) {
        String normalized = status == null || status.isBlank()
                ? "ACTIVE"
                : status.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(normalized)) {
            return null;
        }
        try {
            return TestCaseProject.ProjectStatus.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            throw new ProjectValidationException("Недопустимый статус проекта");
        }
    }

    private static String normalizeQuery(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 200) {
            throw new ProjectValidationException("Поисковый запрос слишком длинный");
        }
        return normalized;
    }

    private static String normalizeSort(String sort) {
        String normalized = sort == null || sort.isBlank()
                ? "updatedAt"
                : sort.trim();
        if (!("name".equals(normalized)
                || "updatedAt".equals(normalized)
                || "createdAt".equals(normalized))) {
            throw new ProjectValidationException("Недопустимое поле сортировки");
        }
        return normalized;
    }

    private static ProjectCatalogQuery.Sort querySort(String sort) {
        return switch (sort) {
            case "name" -> ProjectCatalogQuery.Sort.NAME;
            case "createdAt" -> ProjectCatalogQuery.Sort.CREATED_AT;
            case "updatedAt" -> ProjectCatalogQuery.Sort.UPDATED_AT;
            default -> throw new ProjectValidationException("Недопустимое поле сортировки");
        };
    }

    private static ProjectCatalogQuery.Scope queryScope(RequestIdentity identity) {
        boolean administrator = identity.authorities().stream()
                .filter(Objects::nonNull)
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(GLOBAL_AUTHORITIES::contains);
        Set<UUID> projectIds = identity.projectIds().stream()
                .map(ProjectCatalogService::tryParseUuid)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        return new ProjectCatalogQuery.Scope(
                administrator,
                identity.userId(),
                identity.username(),
                projectIds);
    }

    private static UUID tryParseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return null;
        }
    }

    private static boolean parseDirection(String direction) {
        String normalized = direction == null || direction.isBlank()
                ? "desc"
                : direction.trim().toLowerCase(Locale.ROOT);
        if (!("asc".equals(normalized) || "desc".equals(normalized))) {
            throw new ProjectValidationException("Недопустимое направление сортировки");
        }
        return "desc".equals(normalized);
    }

    private static int normalizePage(int page) {
        if (page < 0 || page > MAX_PAGE) {
            throw new ProjectValidationException("Недопустимый номер страницы");
        }
        return page;
    }

    private static int normalizeLimit(int limit) {
        int effective = limit <= 0 ? DEFAULT_LIMIT : limit;
        if (effective > MAX_LIMIT) {
            throw new ProjectValidationException("Размер страницы превышает допустимый предел");
        }
        return effective;
    }

    private static void validatePatch(ProjectPatchRequest request) {
        if (request.expectedUpdatedAt() == null) {
            throw new ProjectValidationException(
                    "Ожидаемая версия проекта обязательна");
        }
        if (request.hasName()) {
            validateLength(request.name(), MAX_NAME_LENGTH,
                    "Название не должно превышать 255 символов");
            if (normalizeNullable(request.name()) == null) {
                throw new ProjectValidationException("Название проекта обязательно");
            }
        }
        if (request.hasDescription()) {
            validateLength(request.description(), MAX_DESCRIPTION_LENGTH,
                    "Описание не должно превышать 10000 символов");
        }
        if (request.hasConfluenceUrl() && request.confluenceUrl() != null) {
            validateLength(request.confluenceUrl(), MAX_CONFLUENCE_URL_LENGTH,
                    "URL Confluence не должен превышать 1024 символа");
            validateUrl(request.confluenceUrl());
        }
        if (request.hasJiraProjectKey()) {
            validateLength(request.jiraProjectKey(), MAX_JIRA_PROJECT_KEY_LENGTH,
                    "Jira Project Key не должен превышать 50 символов");
        }
    }

    private static void validateCreate(ProjectCreateRequest request) {
        validateLength(request.name(), MAX_NAME_LENGTH,
                "Название не должно превышать 255 символов");
        validateLength(request.description(), MAX_DESCRIPTION_LENGTH,
                "Описание не должно превышать 10000 символов");
        validateLength(request.confluenceUrl(), MAX_CONFLUENCE_URL_LENGTH,
                "URL Confluence не должен превышать 1024 символа");
        validateLength(request.jiraProjectKey(), MAX_JIRA_PROJECT_KEY_LENGTH,
                "Jira Project Key не должен превышать 50 символов");
        normalizeRequired(request.name());
        if (request.confluenceUrl() != null) {
            validateUrl(request.confluenceUrl());
        }
    }

    private static void validateLength(String value, int maxLength, String message) {
        if (value != null && value.length() > maxLength) {
            throw new ProjectValidationException(message);
        }
    }

    private static void validateUrl(String value) {
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            if (scheme == null
                    || !("http".equalsIgnoreCase(scheme)
                    || "https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            throw new ProjectValidationException(
                    "URL Confluence должен быть корректным http(s) URL");
        }
    }

    private static String normalizeRequired(String value) {
        String normalized = value == null ? null : value.trim();
        if (normalized == null || normalized.isEmpty()) {
            throw new ProjectValidationException("Название проекта обязательно");
        }
        return normalized;
    }

    private static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private static String actor(RequestIdentity identity) {
        return identity.userId() == null ? identity.username() : identity.userId();
    }
}
