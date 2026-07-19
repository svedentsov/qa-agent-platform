package com.svedentsov.qa.iam.config;

import com.svedentsov.qa.iam.application.IamIdentityNormalizer;
import com.svedentsov.qa.iam.application.IamPasswordPolicy;
import com.svedentsov.qa.iam.application.TemporaryCredentialGenerator;
import com.svedentsov.qa.iam.domain.EffectivePermissionResolver;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.iam.security.SessionFreshnessWebFilter;
import com.svedentsov.qa.iam.security.LocalAuthorizationRevocationBus;
import com.svedentsov.qa.shared.security.auth.SecurityJsonResponseWriter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRepository;

import java.util.HashMap;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IamSecurityProperties.class)
public class IamSecurityConfiguration {

    @Bean
    @ConditionalOnMissingBean(PasswordEncoder.class)
    PasswordEncoder iamPasswordEncoder() {
        Map<String, PasswordEncoder> encoders = new HashMap<>();
        encoders.put("argon2", Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8());
        encoders.put("bcrypt", new BCryptPasswordEncoder(12));
        DelegatingPasswordEncoder encoder = new DelegatingPasswordEncoder("argon2", encoders);
        encoder.setDefaultPasswordEncoderForMatches(encoders.get("bcrypt"));
        return encoder;
    }

    @Bean
    IamIdentityNormalizer iamIdentityNormalizer() {
        return new IamIdentityNormalizer();
    }

    @Bean
    IamPasswordPolicy iamPasswordPolicy() {
        return new IamPasswordPolicy();
    }

    @Bean
    TemporaryCredentialGenerator temporaryCredentialGenerator() {
        return new TemporaryCredentialGenerator();
    }

    @Bean
    EffectivePermissionResolver effectivePermissionResolver() {
        return new EffectivePermissionResolver();
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
    @ConditionalOnProperty(
            name = "app.security.identity.jwt.enabled",
            havingValue = "false",
            matchIfMissing = true
    )
    SessionFreshnessWebFilter sessionFreshnessWebFilter(
            IamIdentityRepository repository,
            IamSecurityProperties properties,
            ServerSecurityContextRepository securityContextRepository,
            ServerCsrfTokenRepository csrfTokenRepository,
            SecurityJsonResponseWriter responseWriter,
            LocalAuthorizationRevocationBus revocations
    ) {
        return new SessionFreshnessWebFilter(
                repository, properties, securityContextRepository, csrfTokenRepository, responseWriter, revocations
        );
    }
}
