package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.application.IamAdminService;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IamAdminControllerDeferredAuthorizationTest {

    @Test
    void everyDeniedControlPlaneRouteStopsBeforeCallingApplicationService() {
        IamAdminService adminService = mock(IamAdminService.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.requireAdminControlPlane(anyString()))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));
        IamAdminController controller = new IamAdminController(adminService, permissions);
        UUID targetUser = UUID.randomUUID();
        UUID targetRole = UUID.randomUUID();
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(mock(IamUserPrincipal.class));

        assertDenied(controller.users(null, null, null, 0, 25, "username", "asc"));
        assertDenied(controller.createUser(
                new CreateUserRequest("new.user", "New User", null, "test"), null, null));
        assertDenied(controller.user(targetUser));
        assertDenied(controller.updateUser(
                targetUser,
                new UpdateUserRequest("Updated", null, UpdateUserRequest.UserStatus.ACTIVE, 1, "test"),
                null,
                null
        ));
        assertDenied(controller.deleteUser(
                targetUser,
                new DeleteUserRequest(1, "test"),
                authentication,
                null
        ));
        assertDenied(controller.replaceAccess(
                targetUser,
                new UpdateUserAccessRequest(Set.of(targetRole), Set.of(), 1, "test", true),
                authentication,
                null
        ));
        assertDenied(controller.resetTemporaryPassword(
                targetUser, new IamReasonRequest("test"), authentication, null));
        assertDenied(controller.revokeSessions(targetUser, new IamReasonRequest("test"), null, null));
        assertDenied(controller.roles());
        assertDenied(controller.role(targetRole));
        assertDenied(controller.replaceRolePermissions(
                targetRole,
                new UpdateRolePermissionsRequest(Set.of(), 1, "test"),
                null,
                null
        ));
        assertDenied(controller.permissionCatalog());

        verifyNoInteractions(adminService);
    }

    private void assertDenied(org.reactivestreams.Publisher<?> publisher) {
        StepVerifier.create(publisher)
                .expectError(AccessDeniedException.class)
                .verify();
    }
}
