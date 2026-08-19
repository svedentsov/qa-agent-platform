package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.application.IamAdminService;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.infrastructure.IamAdminRepository;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
public class IamAdminController {

    private final IamAdminService adminService;
    private final PermissionDecisionService permissions;
    private final IamSecurityMetrics metrics;

    @Autowired
    public IamAdminController(
            IamAdminService adminService,
            PermissionDecisionService permissions,
            IamSecurityMetrics metrics
    ) {
        this.adminService = adminService;
        this.permissions = permissions;
        this.metrics = metrics;
    }

    public IamAdminController(IamAdminService adminService, PermissionDecisionService permissions) {
        this(adminService, permissions, null);
    }

    @GetMapping("/users")
    @IamAdminPermission(IamPermissionCatalog.IAM_USERS_VIEW)
    public Mono<IamAdminDtos.UserPage> users(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String role,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "username") String sort,
            @RequestParam(defaultValue = "asc") String direction
    ) {
        IamAdminRepository.UserQuery query = new IamAdminRepository.UserQuery(
                search, status, role, Math.max(0, page), Math.max(1, Math.min(size, 100)), sort, direction
        );
        return permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_VIEW)
                .then(Mono.defer(() -> adminService.listUsers(query)));
    }

    @PostMapping("/users")
    @IamAdminPermission(IamPermissionCatalog.IAM_USERS_MANAGE)
    public Mono<ResponseEntity<IamAdminDtos.CreatedUser>> createUser(
            @Valid @RequestBody CreateUserRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        return mutation("create_user", permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE)
                .then(Mono.defer(() -> adminService.createUser(request, actor(authentication, exchange)))))
                .map(created -> ResponseEntity.status(HttpStatus.CREATED)
                        .cacheControl(CacheControl.noStore())
                        .body(created));
    }

    @GetMapping("/users/{userId}")
    @IamAdminPermission(IamPermissionCatalog.IAM_USERS_VIEW)
    public Mono<IamAdminDtos.UserDetail> user(@PathVariable UUID userId) {
        return permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_VIEW)
                .then(Mono.defer(() -> adminService.getUser(userId)));
    }

    @PatchMapping("/users/{userId}")
    @IamAdminPermission(IamPermissionCatalog.IAM_USERS_MANAGE)
    public Mono<IamAdminDtos.UserDetail> updateUser(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        return mutation("update_user", permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE)
                .then(Mono.defer(() -> adminService.updateUser(
                        userId, request, actor(authentication, exchange)))));
    }

    @DeleteMapping("/users/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @IamAdminPermission(value = IamPermissionCatalog.IAM_USERS_MANAGE, freshAuthentication = true)
    public Mono<Void> deleteUser(
            @PathVariable UUID userId,
            @Valid @RequestBody DeleteUserRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        return mutation("delete_user", permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE)
                .then(Mono.defer(() -> adminService.deleteUser(
                        userId, request, actor(principal, exchange), principal
                ))));
    }

    @PutMapping("/users/{userId}/access")
    @IamAdminPermission(IamPermissionCatalog.IAM_USERS_MANAGE)
    public Mono<IamAdminDtos.UserDetail> replaceAccess(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserAccessRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        return mutation("replace_user_access", permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE)
                .then(Mono.defer(() -> adminService.replaceAccess(
                        userId, request, actor(principal, exchange), principal
                ))));
    }

    @PostMapping("/users/{userId}/temporary-password")
    @IamAdminPermission(value = IamPermissionCatalog.IAM_USERS_MANAGE, freshAuthentication = true)
    public Mono<ResponseEntity<IamAdminDtos.TemporaryPassword>> resetTemporaryPassword(
            @PathVariable UUID userId,
            @Valid @RequestBody(required = false) IamReasonRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        String reason = request == null ? null : request.reason();
        return mutation("reset_temporary_password", permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE)
                .then(Mono.defer(() -> adminService.resetTemporaryPassword(
                        userId, reason, actor(principal, exchange), principal
                ))))
                .map(result -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(result));
    }

    @PostMapping("/users/{userId}/sessions/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @IamAdminPermission(IamPermissionCatalog.IAM_USERS_MANAGE)
    public Mono<Void> revokeSessions(
            @PathVariable UUID userId,
            @Valid @RequestBody(required = false) IamReasonRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        String reason = request == null ? null : request.reason();
        return mutation("revoke_sessions", permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE)
                .then(Mono.defer(() -> adminService.revokeSessions(
                        userId, reason, actor(authentication, exchange)
                ))));
    }

    @GetMapping("/projects/{projectId}/memberships")
    @IamAdminPermission(IamPermissionCatalog.IAM_USERS_VIEW)
    public Mono<List<IamAdminDtos.ProjectMembership>> projectMemberships(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "false") boolean includeRevoked
    ) {
        return permissions.requireAdminControlPlane(
                        IamPermissionCatalog.IAM_USERS_VIEW)
                .then(Mono.defer(() -> adminService.listProjectMemberships(
                        projectId, includeRevoked)));
    }

    @PutMapping("/projects/{projectId}/memberships/{userId}")
    @IamAdminPermission(
            value = IamPermissionCatalog.IAM_USERS_MANAGE,
            freshAuthentication = true
    )
    public Mono<IamAdminDtos.ProjectMembershipMutation> grantProjectMembership(
            @PathVariable UUID projectId,
            @PathVariable UUID userId,
            @Valid @RequestBody GrantProjectMembershipRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        return mutation(
                "grant_project_membership",
                permissions.requireAdminControlPlane(
                                IamPermissionCatalog.IAM_USERS_MANAGE)
                        .then(Mono.defer(() -> adminService.grantProjectMembership(
                                projectId,
                                userId,
                                request,
                                actor(principal, exchange),
                                principal
                        )))
        );
    }

    @DeleteMapping("/projects/{projectId}/memberships/{membershipId}")
    @IamAdminPermission(
            value = IamPermissionCatalog.IAM_USERS_MANAGE,
            freshAuthentication = true
    )
    public Mono<IamAdminDtos.ProjectMembershipMutation> revokeProjectMembership(
            @PathVariable UUID projectId,
            @PathVariable UUID membershipId,
            @Valid @RequestBody RevokeProjectMembershipRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        IamUserPrincipal principal = principal(authentication);
        return mutation(
                "revoke_project_membership",
                permissions.requireAdminControlPlane(
                                IamPermissionCatalog.IAM_USERS_MANAGE)
                        .then(Mono.defer(() -> adminService.revokeProjectMembership(
                                projectId,
                                membershipId,
                                request,
                                actor(principal, exchange),
                                principal
                        )))
        );
    }

    @GetMapping("/roles")
    @IamAdminPermission(IamPermissionCatalog.IAM_ROLES_VIEW)
    public Mono<List<IamAdminDtos.RoleSummary>> roles() {
        return permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_ROLES_VIEW)
                .then(Mono.defer(adminService::listRoles));
    }

    @GetMapping("/roles/{roleId}")
    @IamAdminPermission(IamPermissionCatalog.IAM_ROLES_VIEW)
    public Mono<IamAdminDtos.RoleSummary> role(@PathVariable UUID roleId) {
        return permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_ROLES_VIEW)
                .then(Mono.defer(() -> adminService.getRole(roleId)));
    }

    @PutMapping("/roles/{roleId}/permissions")
    @IamAdminPermission(IamPermissionCatalog.IAM_ROLES_MANAGE)
    public Mono<IamAdminDtos.RoleImpact> replaceRolePermissions(
            @PathVariable UUID roleId,
            @Valid @RequestBody UpdateRolePermissionsRequest request,
            Authentication authentication,
            ServerWebExchange exchange
    ) {
        return mutation("replace_role_permissions", permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_ROLES_MANAGE)
                .then(Mono.defer(() -> adminService.replaceRolePermissions(
                        roleId, request, actor(authentication, exchange)
                ))));
    }

    @GetMapping("/permissions")
    @IamAdminPermission(IamPermissionCatalog.IAM_ROLES_VIEW)
    public Mono<List<IamAdminDtos.PermissionItem>> permissionCatalog() {
        return permissions.requireAdminControlPlane(IamPermissionCatalog.IAM_ROLES_VIEW)
                .then(Mono.defer(adminService::listPermissions));
    }

    private IamAdminService.Actor actor(Authentication authentication, ServerWebExchange exchange) {
        return actor(principal(authentication), exchange);
    }

    private IamAdminService.Actor actor(IamUserPrincipal principal, ServerWebExchange exchange) {
        String correlationId = limited(
                exchange.getRequest().getHeaders().getFirst("X-Correlation-ID"), 100
        );
        if (correlationId == null) {
            correlationId = "iam-" + UUID.randomUUID();
        }
        return new IamAdminService.Actor(
                principal.userId(), principal.getUsername(), correlationId,
                limited(remoteAddress(exchange), 64)
        );
    }

    private IamUserPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof IamUserPrincipal principal)) {
            throw new IamApiException(
                    HttpStatus.FORBIDDEN,
                    "IAM_TRUSTED_PRINCIPAL_REQUIRED",
                    "A trusted database-backed administrator identity is required."
            );
        }
        return principal;
    }

    private String remoteAddress(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote == null) {
            return "unknown";
        }
        InetAddress address = remote.getAddress();
        return address == null ? remote.getHostString() : address.getHostAddress();
    }

    private <T> Mono<T> mutation(String action, Mono<T> operation) {
        return metrics == null ? operation : metrics.trackAdminMutation(action, operation);
    }

    private String limited(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }
}
