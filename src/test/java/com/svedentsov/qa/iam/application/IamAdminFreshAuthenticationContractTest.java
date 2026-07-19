package com.svedentsov.qa.iam.application;

import com.svedentsov.qa.iam.api.IamApiException;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamAdminRepository;
import com.svedentsov.qa.iam.infrastructure.IamAuditRepository;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.ReactiveTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class IamAdminFreshAuthenticationContractTest {

    @Test
    void staleAuthenticationUsesForbiddenRecentAuthContract() {
        IamSecurityProperties properties = new IamSecurityProperties();
        IamAdminService service = service(properties);

        assertThatThrownBy(() -> service.requireFresh(principal(
                Instant.now().minus(properties.getRecentAuthenticationWindow()).minusSeconds(1)
        )))
                .isInstanceOfSatisfying(IamApiException.class, exception -> {
                    assertThat(exception.status()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(exception.code()).isEqualTo("RECENT_AUTH_REQUIRED");
                });

        assertThatCode(() -> service.requireFresh(principal(Instant.now()))).doesNotThrowAnyException();
    }

    private IamAdminService service(IamSecurityProperties properties) {
        return new IamAdminService(
                mock(IamAdminRepository.class),
                mock(IamIdentityRepository.class),
                mock(IamAuditRepository.class),
                new IamIdentityNormalizer(),
                new IamPasswordPolicy(),
                mock(TemporaryCredentialGenerator.class),
                mock(PasswordEncoder.class),
                properties,
                mock(ReactiveTransactionManager.class)
        );
    }

    private IamUserPrincipal principal(Instant authenticatedAt) {
        return new IamUserPrincipal(
                UUID.randomUUID(),
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "admin",
                "Admin",
                null,
                null,
                IamUserStatus.ACTIVE,
                true,
                false,
                null,
                null,
                "security-stamp",
                authenticatedAt,
                authenticatedAt,
                List.of("ADMIN"),
                Set.of(),
                List.of()
        );
    }
}
