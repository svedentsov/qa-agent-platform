package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IamLoginLifecycleServiceTest {

    @Test
    void passwordUpgradeReturnsPrincipalWithRefreshedAuthorizationStamp() {
        IamIdentityRepository repository = mock(IamIdentityRepository.class);
        DatabaseReactiveUserDetailsService userDetailsService = mock(DatabaseReactiveUserDetailsService.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        UUID userId = UUID.randomUUID();
        IamUserPrincipal stalePrincipal = principal(userId, "{bcrypt}legacy", "stamp-before-upgrade");
        IamUserPrincipal refreshedPrincipal = principal(userId, "{argon2}upgraded", "stamp-after-upgrade");
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                stalePrincipal, null, stalePrincipal.getAuthorities()
        );

        when(repository.recordSuccessfulLogin(eq(userId), any(Instant.class))).thenReturn(Mono.empty());
        when(passwordEncoder.upgradeEncoding("{bcrypt}legacy")).thenReturn(true);
        when(passwordEncoder.encode("valid-password")).thenReturn("{argon2}upgraded");
        when(repository.replacePassword(userId, "{bcrypt}legacy", "{argon2}upgraded", false))
                .thenReturn(Mono.just(true));
        when(userDetailsService.findByUsername("qa.user")).thenReturn(Mono.just(refreshedPrincipal));

        IamLoginLifecycleService service = new IamLoginLifecycleService(
                repository, userDetailsService, passwordEncoder
        );

        StepVerifier.create(service.completeSuccessfulAuthentication(authentication, "valid-password"))
                .assertNext(upgradedAuthentication -> {
                    assertThat(upgradedAuthentication.isAuthenticated()).isTrue();
                    assertThat(upgradedAuthentication.getPrincipal()).isSameAs(refreshedPrincipal);
                    assertThat(((IamUserPrincipal) upgradedAuthentication.getPrincipal()).authorizationStamp())
                            .isEqualTo("stamp-after-upgrade");
                })
                .verifyComplete();

        verify(userDetailsService).findByUsername("qa.user");
    }

    private IamUserPrincipal principal(UUID userId, String passwordHash, String authorizationStamp) {
        List<SimpleGrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        Instant now = Instant.now();
        return new IamUserPrincipal(
                userId,
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "qa.user",
                "QA User",
                "qa.user@example.test",
                passwordHash,
                IamUserStatus.ACTIVE,
                true,
                false,
                null,
                null,
                authorizationStamp,
                now,
                now,
                List.of("ROLE_USER"),
                Set.of("PLATFORM_USE"),
                List.copyOf(authorities)
        );
    }
}
