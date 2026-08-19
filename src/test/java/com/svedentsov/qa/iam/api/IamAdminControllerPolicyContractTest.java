package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IamAdminControllerPolicyContractTest {

    @Test
    void everyAdminHandlerDeclaresAKnownControlPlanePermission() {
        List<Method> handlers = Arrays.stream(IamAdminController.class.getDeclaredMethods())
                .filter(method -> AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class))
                .toList();

        assertThat(handlers).isNotEmpty();
        assertThat(handlers).allSatisfy(method -> {
            IamAdminPermission policy = method.getAnnotation(IamAdminPermission.class);
            assertThat(policy)
                    .as("explicit policy on %s", method.getName())
                    .isNotNull();
            assertThat(IamPermissionCatalog.codes()).contains(policy.value());
            assertThat(policy.value()).startsWith("IAM_");
        });
    }

    @Test
    void temporaryPasswordEndpointRequiresFreshAuthentication() throws Exception {
        Method endpoint = IamAdminController.class.getDeclaredMethod(
                "resetTemporaryPassword",
                java.util.UUID.class,
                IamReasonRequest.class,
                org.springframework.security.core.Authentication.class,
                org.springframework.web.server.ServerWebExchange.class
        );

        assertThat(endpoint.getAnnotation(IamAdminPermission.class).freshAuthentication()).isTrue();
    }

    @Test
    void userDeletionRequiresFreshAuthentication() throws Exception {
        Method endpoint = IamAdminController.class.getDeclaredMethod(
                "deleteUser",
                java.util.UUID.class,
                DeleteUserRequest.class,
                org.springframework.security.core.Authentication.class,
                org.springframework.web.server.ServerWebExchange.class
        );

        assertThat(endpoint.getAnnotation(IamAdminPermission.class).freshAuthentication()).isTrue();
    }

    @Test
    void projectMembershipMutationsRequireFreshAuthentication() throws Exception {
        Method grant = IamAdminController.class.getDeclaredMethod(
                "grantProjectMembership",
                java.util.UUID.class,
                java.util.UUID.class,
                GrantProjectMembershipRequest.class,
                org.springframework.security.core.Authentication.class,
                org.springframework.web.server.ServerWebExchange.class
        );
        Method revoke = IamAdminController.class.getDeclaredMethod(
                "revokeProjectMembership",
                java.util.UUID.class,
                java.util.UUID.class,
                RevokeProjectMembershipRequest.class,
                org.springframework.security.core.Authentication.class,
                org.springframework.web.server.ServerWebExchange.class
        );

        assertThat(grant.getAnnotation(IamAdminPermission.class).freshAuthentication())
                .isTrue();
        assertThat(revoke.getAnnotation(IamAdminPermission.class).freshAuthentication())
                .isTrue();
    }
}
