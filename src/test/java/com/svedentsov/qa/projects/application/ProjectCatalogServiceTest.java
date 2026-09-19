package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.api.ProjectDeletionBlocker;
import com.svedentsov.qa.projects.api.ProjectCreateRequest;
import com.svedentsov.qa.projects.api.ProjectDetailResponse;
import com.svedentsov.qa.projects.api.ProjectPatchRequest;
import com.svedentsov.qa.projects.api.ProjectUsageItem;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.service.ProjectService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectCatalogServiceTest {

    private static final UUID PROJECT_ID =
            UUID.fromString("11111111-1111-7111-8111-111111111111");
    private static final OffsetDateTime EXPECTED_UPDATED_AT =
            OffsetDateTime.parse("2026-09-19T10:15:30Z");
    private static final OffsetDateTime UPDATED_AT =
            OffsetDateTime.parse("2026-09-19T10:16:30Z");

    @Mock
    private ProjectService projectService;
    @Mock
    private ProjectCatalogQueryRepository catalogQueryRepository;
    @Mock
    private SecurityContextAccessor securityContextAccessor;
    @Mock
    private TestCaseProjectRepository projectRepository;
    @Mock
    private PermissionDecisionService permissionDecisions;
    @Mock
    private ProjectUsageRegistry usageRegistry;
    @Mock
    private ProjectDeletionService deletionService;

    private ProjectCatalogService service;

    @BeforeEach
    void setUp() {
        ProjectAccessPolicy accessPolicy = new ProjectAccessPolicy(
                securityContextAccessor, projectRepository, permissionDecisions);
        service = new ProjectCatalogService(
                projectService,
                catalogQueryRepository,
                accessPolicy,
                usageRegistry,
                deletionService,
                permissionDecisions);
    }

    @Test
    void patchRequiresExpectedUpdatedAtBeforeCallingAnyProjectDependency() {
        ProjectPatchRequest request = patchRequest(null);
        request.setName("Новое имя");

        assertThatThrownBy(() -> service.patch(PROJECT_ID, request))
                .isInstanceOf(ProjectValidationException.class)
                .hasMessage("Ожидаемая версия проекта обязательна");

        verifyNoInteractions(
                projectService,
                securityContextAccessor,
                projectRepository,
                permissionDecisions,
                usageRegistry,
                deletionService);
    }

    @Test
    void patchRequiresAtLeastOneMetadataFieldInAdditionToExpectedVersion() {
        ProjectPatchRequest request = patchRequest(EXPECTED_UPDATED_AT);

        StepVerifier.create(service.patch(PROJECT_ID, request))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ProjectValidationException.class)
                        .hasMessage("PATCH должен содержать хотя бы одно поле"))
                .verify();

        verifyNoInteractions(
                projectService,
                securityContextAccessor,
                projectRepository,
                permissionDecisions,
                usageRegistry,
                deletionService);
    }

    @Test
    void patchForwardsPresenceFlagsAndExpectedVersionWithoutFillingOmittedFields() {
        RequestIdentity owner = authenticatedOwner(PROJECT_ID, true);
        stubIdentity(owner);
        when(projectRepository.findById(PROJECT_ID))
                .thenReturn(Mono.just(project(PROJECT_ID, owner.userId())));

        ProjectPatchRequest request = patchRequest(EXPECTED_UPDATED_AT);
        request.setName("Обновлённое имя");
        ProjectResponse updated = projectResponse(
                PROJECT_ID, "Обновлённое имя", owner.userId(), UPDATED_AT);
        when(projectService.patchProject(
                eq(PROJECT_ID), any(ProjectPatchRequest.class), eq(owner.userId())))
                .thenReturn(Mono.just(updated));
        when(usageRegistry.summarize(PROJECT_ID))
                .thenReturn(Mono.just(ProjectUsageSnapshot.empty()));
        when(permissionDecisions.can(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(Mono.just(true));

        StepVerifier.create(service.patch(PROJECT_ID, request))
                .assertNext(detail -> {
                    assertThat(detail.id()).isEqualTo(PROJECT_ID);
                    assertThat(detail.name()).isEqualTo("Обновлённое имя");
                    assertThat(detail.updatedAt()).isEqualTo(UPDATED_AT);
                })
                .verifyComplete();

        ArgumentCaptor<ProjectPatchRequest> forwarded =
                ArgumentCaptor.forClass(ProjectPatchRequest.class);
        verify(projectService).patchProject(
                eq(PROJECT_ID), forwarded.capture(), eq(owner.userId()));
        ProjectPatchRequest captured = forwarded.getValue();
        assertThat(captured.expectedUpdatedAt()).isEqualTo(EXPECTED_UPDATED_AT);
        assertThat(captured.hasName()).isTrue();
        assertThat(captured.name()).isEqualTo("Обновлённое имя");
        assertThat(captured.hasDescription()).isFalse();
        assertThat(captured.hasConfluenceUrl()).isFalse();
        assertThat(captured.hasJiraProjectKey()).isFalse();
    }

    @Test
    void getRedactsAuditUsageAndBlockerWhenAuditViewIsMissing() {
        RequestIdentity member = authenticatedOwner(PROJECT_ID, false);
        stubIdentity(member);
        when(projectRepository.findById(PROJECT_ID))
                .thenReturn(Mono.just(project(PROJECT_ID, "different-owner")));
        when(projectService.getProject(PROJECT_ID))
                .thenReturn(Mono.just(projectResponse(
                        PROJECT_ID, "Каталог", "different-owner", UPDATED_AT)));
        ProjectUsageItem audit = new ProjectUsageItem(
                "AUDIT",
                "Аудит",
                17L,
                ProjectUsageItem.CountState.AVAILABLE,
                "/audit?projectId=" + PROJECT_ID,
                true,
                true);
        ProjectUsageItem testing = new ProjectUsageItem(
                "TESTING",
                "Тестирование",
                4L,
                ProjectUsageItem.CountState.AVAILABLE,
                "/tms/projects/" + PROJECT_ID,
                true,
                true);
        ProjectUsageItem hidden = new ProjectUsageItem(
                "AGENTOPS",
                "AgentOps",
                99L,
                ProjectUsageItem.CountState.AVAILABLE,
                null,
                true,
                false);
        ProjectUsageSnapshot snapshot = new ProjectUsageSnapshot(
                List.of(audit, testing, hidden),
                List.of(
                        new ProjectDeletionBlocker("AUDIT", "Внутренний источник", 17L),
                        ProjectDeletionBlocker.of("TESTING", 4L),
                        ProjectDeletionBlocker.of("AGENTOPS", 99L)),
                false);
        when(usageRegistry.summarize(PROJECT_ID)).thenReturn(Mono.just(snapshot));
        when(permissionDecisions.can(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(Mono.just(false));

        StepVerifier.create(service.get(PROJECT_ID))
                .assertNext(detail -> assertRedactedAudit(detail))
                .verifyComplete();
    }

    @Test
    void listExcludesProjectsOutsideTheAuthenticatedProjectScope() {
        RequestIdentity member = authenticatedOwner(PROJECT_ID, false);
        stubIdentity(member);
        when(catalogQueryRepository.findPage(any(ProjectCatalogQuery.class)))
                .thenReturn(Mono.just(new ProjectCatalogQueryPage(
                        List.of(new ProjectCatalogQueryRow(
                                PROJECT_ID,
                                "Разрешённый",
                                "Описание",
                                null,
                                null,
                                TestCaseProject.ProjectStatus.ACTIVE,
                                "different-owner",
                                EXPECTED_UPDATED_AT,
                                UPDATED_AT,
                                4L)),
                        1L)));

        StepVerifier.create(service.list("ALL", null, "name", "asc", 0, 10))
                .assertNext(page -> {
                    assertThat(page.items()).hasSize(1);
                    assertThat(page.canCreate()).isFalse();
                    assertThat(page.items().getFirst().id()).isEqualTo(PROJECT_ID);
                    assertThat(page.totalItems()).isEqualTo(1);
                    assertThat(page.totalPages()).isEqualTo(1);
                    assertThat(page.hasNext()).isFalse();
                })
                .verifyComplete();

        ArgumentCaptor<ProjectCatalogQuery> query =
                ArgumentCaptor.forClass(ProjectCatalogQuery.class);
        verify(catalogQueryRepository).findPage(query.capture());
        assertThat(query.getValue().sort()).isEqualTo(ProjectCatalogQuery.Sort.NAME);
        assertThat(query.getValue().direction())
                .isEqualTo(ProjectCatalogQuery.Direction.ASC);
        assertThat(query.getValue().scope().administrator()).isFalse();
        assertThat(query.getValue().scope().projectIds()).containsExactly(PROJECT_ID);
    }

    @Test
    void listKeepsPreviousPageAvailableWhenRequestedPageIsEmpty() {
        RequestIdentity administrator = RequestIdentity.authenticated(
                "admin", "admin-id", List.of("ADMIN"), List.of(), List.of(), List.of());
        stubIdentity(administrator);
        when(catalogQueryRepository.findPage(any(ProjectCatalogQuery.class)))
                .thenReturn(Mono.just(new ProjectCatalogQueryPage(List.of(), 1L)));

        StepVerifier.create(service.list("ACTIVE", null, null, null, 4, 10))
                .assertNext(page -> {
                    assertThat(page.items()).isEmpty();
                    assertThat(page.totalPages()).isEqualTo(1);
                    assertThat(page.hasPrevious()).isTrue();
                    assertThat(page.hasNext()).isFalse();
                })
                .verifyComplete();
    }

    @Test
    void directApplicationBoundaryRejectsOversizedProjectMetadata() {
        assertThatThrownBy(() -> service.create(new ProjectCreateRequest(
                        "Проект", "x".repeat(ProjectCatalogService.MAX_DESCRIPTION_LENGTH + 1),
                        null, null)))
                .isInstanceOf(ProjectValidationException.class)
                .hasMessage("Описание не должно превышать 10000 символов");

        ProjectPatchRequest patch = patchRequest(EXPECTED_UPDATED_AT);
        patch.setDescription("x".repeat(ProjectCatalogService.MAX_DESCRIPTION_LENGTH + 1));
        assertThatThrownBy(() -> service.patch(PROJECT_ID, patch))
                .isInstanceOf(ProjectValidationException.class)
                .hasMessage("Описание не должно превышать 10000 символов");
    }

    @Test
    void listRejectsPageLimitAndUnknownSortOrStatusValues() {
        assertThatThrownBy(() -> service.list(
                null, null, null, null,
                ProjectCatalogService.MAX_PAGE + 1,
                ProjectCatalogService.DEFAULT_LIMIT))
                .isInstanceOf(ProjectValidationException.class)
                .hasMessage("Недопустимый номер страницы");
        assertThatThrownBy(() -> service.list(
                null, null, null, null,
                0,
                ProjectCatalogService.MAX_LIMIT + 1))
                .isInstanceOf(ProjectValidationException.class)
                .hasMessage("Размер страницы превышает допустимый предел");
        assertThatThrownBy(() -> service.list(
                "ACTIVE", null, "unknown", "asc", 0, 10))
                .isInstanceOf(ProjectValidationException.class)
                .hasMessage("Недопустимое поле сортировки");
        assertThatThrownBy(() -> service.list(
                "unknown", null, "name", "asc", 0, 10))
                .isInstanceOf(ProjectValidationException.class)
                .hasMessage("Недопустимый статус проекта");
    }

    @Test
    void getAndMutationsReturnSafe404BeforeDelegatingForForbiddenProject() {
        RequestIdentity outsider = RequestIdentity.authenticated(
                "outsider", "outsider-id", List.of(), List.of(), List.of(), List.of());
        stubIdentity(outsider);
        when(projectRepository.findById(PROJECT_ID))
                .thenReturn(Mono.just(project(PROJECT_ID, "owner-id")));
        when(permissionDecisions.recordResourceDenial(
                anyString(), eq("PROJECT"), eq(PROJECT_ID.toString())))
                .thenReturn(Mono.empty());
        ProjectPatchRequest request = patchRequest(EXPECTED_UPDATED_AT);
        request.setName("Новое имя");

        StepVerifier.create(service.get(PROJECT_ID))
                .expectError(NotFoundException.class)
                .verify();
        StepVerifier.create(service.patch(PROJECT_ID, request))
                .expectError(NotFoundException.class)
                .verify();
        StepVerifier.create(service.archive(PROJECT_ID))
                .expectError(NotFoundException.class)
                .verify();
        StepVerifier.create(service.restore(PROJECT_ID))
                .expectError(NotFoundException.class)
                .verify();
        StepVerifier.create(service.delete(PROJECT_ID))
                .expectError(NotFoundException.class)
                .verify();

        verifyNoInteractions(projectService, usageRegistry, deletionService);
        verify(permissionDecisions, org.mockito.Mockito.times(5)).recordResourceDenial(
                "PROJECT_CATALOG_SCOPE", "PROJECT", PROJECT_ID.toString());
    }

    @Test
    void projectMutationsRequireTheirSpecificProjectPermissionsEvenForTheOwner() {
        RequestIdentity owner = authenticatedOwner(PROJECT_ID, false);
        stubIdentity(owner);
        when(projectRepository.findById(PROJECT_ID))
                .thenReturn(Mono.just(project(PROJECT_ID, owner.userId())));
        when(permissionDecisions.recordResourceDenial(
                "PROJECT_CATALOG_SCOPE", "PROJECT", PROJECT_ID.toString()))
                .thenReturn(Mono.empty());
        ProjectPatchRequest request = patchRequest(EXPECTED_UPDATED_AT);
        request.setName("Новое имя");

        StepVerifier.create(service.patch(PROJECT_ID, request))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(service.archive(PROJECT_ID))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(service.restore(PROJECT_ID))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(service.delete(PROJECT_ID))
                .expectError(AccessDeniedException.class)
                .verify();

        verifyNoInteractions(projectService, usageRegistry, deletionService);
        verify(permissionDecisions, org.mockito.Mockito.times(4)).recordResourceDenial(
                "PROJECT_CATALOG_SCOPE", "PROJECT", PROJECT_ID.toString());
    }

    private void assertRedactedAudit(ProjectDetailResponse detail) {
        ProjectUsageItem redactedAudit = detail.usage().stream()
                .filter(item -> "AUDIT".equals(item.module()))
                .findFirst()
                .orElseThrow();
        assertThat(redactedAudit.count()).isNull();
        assertThat(redactedAudit.countState())
                .isEqualTo(ProjectUsageItem.CountState.FORBIDDEN);
        assertThat(redactedAudit.href()).isNull();
        assertThat(redactedAudit.visible()).isFalse();

        ProjectUsageItem visibleTesting = detail.usage().stream()
                .filter(item -> "TESTING".equals(item.module()))
                .findFirst()
                .orElseThrow();
        assertThat(visibleTesting.count()).isEqualTo(4L);
        assertThat(visibleTesting.countState())
                .isEqualTo(ProjectUsageItem.CountState.AVAILABLE);
        assertThat(visibleTesting.visible()).isTrue();

        ProjectUsageItem redactedHidden = detail.usage().stream()
                .filter(item -> "AGENTOPS".equals(item.module()))
                .findFirst()
                .orElseThrow();
        assertThat(redactedHidden.count()).isNull();
        assertThat(redactedHidden.countState())
                .isEqualTo(ProjectUsageItem.CountState.FORBIDDEN);
        assertThat(redactedHidden.href()).isNull();
        assertThat(redactedHidden.visible()).isFalse();

        ProjectDeletionBlocker redactedBlocker = detail.deletionBlockers().stream()
                .filter(blocker -> "AUDIT".equals(blocker.code()))
                .findFirst()
                .orElseThrow();
        assertThat(redactedBlocker.label()).isEqualTo("Связанные данные");
        assertThat(redactedBlocker.count()).isNull();
        ProjectDeletionBlocker hiddenBlocker = detail.deletionBlockers().stream()
                .filter(blocker -> "AGENTOPS".equals(blocker.code()))
                .findFirst()
                .orElseThrow();
        assertThat(hiddenBlocker.label()).isEqualTo("Связанные данные");
        assertThat(hiddenBlocker.count()).isNull();
        assertThat(detail.deletable()).isFalse();
    }

    private void stubIdentity(RequestIdentity identity) {
        when(securityContextAccessor.getCurrentTrustedIdentity())
                .thenReturn(Mono.just(identity));
    }

    private RequestIdentity authenticatedOwner(UUID projectId, boolean withMutationPermissions) {
        List<String> permissions = withMutationPermissions
                ? List.of(
                        IamPermissionCatalog.PROJECT_VIEW,
                        IamPermissionCatalog.PROJECT_CREATE,
                        IamPermissionCatalog.PROJECT_EDIT,
                        IamPermissionCatalog.PROJECT_ARCHIVE)
                : List.of(IamPermissionCatalog.PROJECT_VIEW);
        return RequestIdentity.authenticated(
                "owner",
                "owner-id",
                List.of(),
                permissions,
                List.of(projectId.toString()),
                List.of());
    }

    private ProjectPatchRequest patchRequest(OffsetDateTime expectedUpdatedAt) {
        ProjectPatchRequest request = new ProjectPatchRequest();
        request.setExpectedUpdatedAt(expectedUpdatedAt);
        return request;
    }

    private TestCaseProject project(UUID id, String owner) {
        TestCaseProject project = new TestCaseProject();
        project.setId(id);
        project.setName("Проект " + id);
        project.setCreatedBy(owner);
        project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
        return project;
    }

    private ProjectResponse projectResponse(
            UUID id,
            String name,
            String owner,
            OffsetDateTime updatedAt
    ) {
        return new ProjectResponse(
                id,
                name,
                "Описание",
                null,
                null,
                TestCaseProject.ProjectStatus.ACTIVE,
                0,
                owner,
                EXPECTED_UPDATED_AT,
                updatedAt,
                4,
                2,
                1);
    }
}
