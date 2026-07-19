package com.svedentsov.qa.shared.security.auth;

import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthControllerReauthenticationTest {

    private static final UUID USER_ID =
            UUID.fromString("50000000-0000-0000-0000-000000000099");
    private static final Instant SESSION_START = Instant.parse("2026-07-19T09:00:00Z");

    @Test
    void repeatedReauthenticationKeepsOriginalAbsoluteDeadlineAndRefreshesAuthenticationTime() {
        Authentication current = authentication(USER_ID, SESSION_START, SESSION_START);
        Authentication first = AuthController.bindReauthenticatedSession(
                current,
                authentication(
                        USER_ID,
                        SESSION_START.plus(Duration.ofHours(1)),
                        SESSION_START.plus(Duration.ofHours(1)),
                        "changed-authorization-stamp",
                        "ADMIN",
                        "AUDIT_ADMIN"
                )
        );
        Authentication second = AuthController.bindReauthenticatedSession(
                first,
                authentication(
                        USER_ID,
                        SESSION_START.plus(Duration.ofHours(2)),
                        SESSION_START.plus(Duration.ofHours(2)),
                        "another-authorization-stamp",
                        "ADMIN",
                        "IAM_ADMIN"
                )
        );

        IamUserPrincipal firstPrincipal = (IamUserPrincipal) first.getPrincipal();
        IamUserPrincipal secondPrincipal = (IamUserPrincipal) second.getPrincipal();
        assertThat(firstPrincipal.authenticatedAt())
                .isEqualTo(SESSION_START.plus(Duration.ofHours(1)));
        assertThat(secondPrincipal.authenticatedAt())
                .isEqualTo(SESSION_START.plus(Duration.ofHours(2)));
        assertThat(firstPrincipal.sessionStartedAt()).isEqualTo(SESSION_START);
        assertThat(secondPrincipal.sessionStartedAt()).isEqualTo(SESSION_START);
        assertThat(firstPrincipal.authorizationStamp()).isEqualTo("authorization-stamp");
        assertThat(secondPrincipal.roles()).containsExactly("USER");
        assertThat(secondPrincipal.permissions()).containsExactly("PLATFORM_USE");
        assertThat(second.getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_USER");
        assertThat(secondPrincipal.sessionStartedAt().plus(Duration.ofHours(8)))
                .isEqualTo(SESSION_START.plus(Duration.ofHours(8)));
    }

    @Test
    void reauthenticationRejectsAnotherIamUser() {
        Authentication current = authentication(USER_ID, SESSION_START, SESSION_START);
        Authentication anotherUser = authentication(
                UUID.fromString("50000000-0000-0000-0000-000000000100"),
                SESSION_START.plusSeconds(1),
                SESSION_START.plusSeconds(1)
        );

        assertThatThrownBy(() -> AuthController.bindReauthenticatedSession(current, anotherUser))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Reauthentication principal does not match the current IAM session")
                .hasMessageNotContaining(USER_ID.toString());
    }

    private Authentication authentication(
            UUID userId,
            Instant authenticatedAt,
            Instant sessionStartedAt
    ) {
        return authentication(
                userId,
                authenticatedAt,
                sessionStartedAt,
                "authorization-stamp",
                "USER",
                "PLATFORM_USE"
        );
    }

    private Authentication authentication(
            UUID userId,
            Instant authenticatedAt,
            Instant sessionStartedAt,
            String authorizationStamp,
            String role,
            String permission
    ) {
        List<SimpleGrantedAuthority> authorities =
                List.of(new SimpleGrantedAuthority("ROLE_" + role));
        IamUserPrincipal principal = new IamUserPrincipal(
                userId,
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "qa.lead@example.test",
                "QA Lead",
                null,
                "{argon2}hash",
                IamUserStatus.ACTIVE,
                true,
                false,
                null,
                null,
                authorizationStamp,
                authenticatedAt,
                sessionStartedAt,
                List.of(role),
                Set.of(permission),
                List.copyOf(authorities)
        );
        return UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
    }
}
