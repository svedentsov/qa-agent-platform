package com.svedentsov.qa.iam.bootstrap;

import com.svedentsov.qa.iam.application.IamAdminProvisioningService;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(
        name = {"app.security.identity.jwt.enabled", "app.security.iam.recovery.enabled"},
        havingValue = "false",
        matchIfMissing = true
)
public class IamBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IamBootstrapInitializer.class);

    private final IamIdentityRepository repository;
    private final IamAdminProvisioningService provisioningService;
    private final IamSecurityProperties properties;

    public IamBootstrapInitializer(
            IamIdentityRepository repository,
            IamAdminProvisioningService provisioningService,
            IamSecurityProperties properties
    ) {
        this.repository = repository;
        this.provisioningService = provisioningService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        long users = repository.countUsers().blockOptional().orElseThrow();
        IamSecurityProperties.Bootstrap bootstrap = properties.getBootstrap();
        if (users > 0) {
            if (bootstrap.isEnabled() || !bootstrap.getPassword().isBlank()) {
                log.warn("IAM is already initialized; bootstrap credentials were ignored and must be removed");
            }
            bootstrap.setPassword("");
            return;
        }
        if (!bootstrap.isEnabled()) {
            if (bootstrap.isFailOnEmpty()) {
                throw new IllegalStateException(
                        "IAM has no users and bootstrap is disabled; configure secret-backed APP_SECURITY_IAM_BOOTSTRAP_* values"
                );
            }
            log.warn("IAM has no users. Local login remains fail-closed until a bootstrap administrator is configured");
            return;
        }

        IamAdminProvisioningService.ProvisioningResult result = provisioningService.bootstrap(
                new IamAdminProvisioningService.BootstrapCommand(
                        bootstrap.getUsername(), bootstrap.getDisplayName(), bootstrap.getEmail(),
                        bootstrap.getPassword(), "bootstrap-" + UUID.randomUUID()
                )
        ).block();
        bootstrap.setPassword("");
        if (result == null || !result.changed()) {
            log.warn("IAM bootstrap did not create a user because initialization already completed concurrently");
            return;
        }
        log.info("Initial IAM administrator created; remove all bootstrap secrets now");
    }
}
