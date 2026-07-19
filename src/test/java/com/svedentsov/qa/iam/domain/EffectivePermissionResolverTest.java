package com.svedentsov.qa.iam.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EffectivePermissionResolverTest {

    private final EffectivePermissionResolver resolver = new EffectivePermissionResolver();

    @Test
    void combinesRolesDirectGrantsAndTransitiveDependenciesWithProvenance() {
        IamRoleGrant userRole = role("USER", 3);
        EffectiveAccess access = resolver.resolve(
                user(7),
                List.of(userRole),
                List.of(
                        new StoredPermissionGrant(
                                IamPermissionCatalog.PLATFORM_USE,
                                PermissionProvenance.Source.ROLE,
                                userRole.id(),
                                userRole.code()
                        ),
                        new StoredPermissionGrant(
                                IamPermissionCatalog.AGENTOPS_MODEL_PUBLISH,
                                PermissionProvenance.Source.DIRECT,
                                UUID.randomUUID(),
                                "DIRECT"
                        )
                ),
                11
        );

        assertThat(access.permissions()).contains(
                IamPermissionCatalog.PLATFORM_USE,
                IamPermissionCatalog.AGENTOPS_MODEL_PUBLISH,
                IamPermissionCatalog.AGENTOPS_MODEL_EDIT,
                IamPermissionCatalog.AGENTOPS_VIEW
        );
        assertThat(access.provenance().get(IamPermissionCatalog.AGENTOPS_VIEW))
                .extracting(PermissionProvenance::source)
                .containsOnly(PermissionProvenance.Source.DEPENDENCY);
    }

    @Test
    void adminWildcardIncludesAdminOnlyButNeverServiceCapabilities() {
        EffectiveAccess access = resolver.resolve(
                user(1),
                List.of(role("ADMIN", 1)),
                List.of(),
                1
        );

        assertThat(access.permissions())
                .contains(IamPermissionCatalog.IAM_USERS_MANAGE)
                .doesNotContain(IamPermissionCatalog.ORCHESTRATION_WORKER);
    }

    @Test
    void unsafeStoredGrantFailsClosedAndStampChangesForEveryVersionInput() {
        IamUserRecord user = user(1);
        IamRoleGrant role = role("USER", 1);
        assertThatThrownBy(() -> resolver.resolve(
                user,
                List.of(role),
                List.of(new StoredPermissionGrant(
                        IamPermissionCatalog.IAM_USERS_MANAGE,
                        PermissionProvenance.Source.DIRECT,
                        user.id(),
                        "DIRECT"
                )),
                1
        )).isInstanceOf(IllegalStateException.class);

        String baseline = resolver.resolve(user, List.of(role), List.of(), 1).authorizationStamp();
        assertThat(resolver.resolve(user(2), List.of(role), List.of(), 1).authorizationStamp())
                .isNotEqualTo(baseline);
        assertThat(resolver.resolve(user, List.of(role("USER", 2)), List.of(), 1).authorizationStamp())
                .isNotEqualTo(baseline);
        assertThat(resolver.resolve(user, List.of(role), List.of(), 2).authorizationStamp())
                .isNotEqualTo(baseline);
    }

    private IamRoleGrant role(String code, long securityVersion) {
        return new IamRoleGrant(
                UUID.nameUUIDFromBytes(code.getBytes()), code, code, true,
                !"ADMIN".equals(code), securityVersion
        );
    }

    private IamUserRecord user(long securityVersion) {
        Instant now = Instant.parse("2026-07-16T00:00:00Z");
        return new IamUserRecord(
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                IamAccountType.HUMAN, IamIdentitySource.LOCAL,
                "user", "user", null, null, "User", "{argon2}hash",
                IamUserStatus.ACTIVE, true, false, null, null,
                securityVersion, now, null, null, now, now, 0
        );
    }
}
