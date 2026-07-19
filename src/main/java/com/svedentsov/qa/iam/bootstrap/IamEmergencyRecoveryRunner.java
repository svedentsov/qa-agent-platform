package com.svedentsov.qa.iam.bootstrap;

import com.svedentsov.qa.iam.application.IamAdminProvisioningService;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@ConditionalOnProperty(name = "app.security.iam.recovery.enabled", havingValue = "true")
public class IamEmergencyRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IamEmergencyRecoveryRunner.class);

    private final ApplicationContext applicationContext;
    private final IamAdminProvisioningService provisioningService;
    private final IamSecurityProperties properties;

    public IamEmergencyRecoveryRunner(
            ApplicationContext applicationContext,
            IamAdminProvisioningService provisioningService,
            IamSecurityProperties properties
    ) {
        this.applicationContext = applicationContext;
        this.provisioningService = provisioningService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (applicationContext instanceof org.springframework.boot.web.context.WebServerApplicationContext) {
            throw new IllegalStateException(
                    "Emergency IAM recovery requires spring.main.web-application-type=none"
            );
        }
        IamSecurityProperties.Recovery recovery = properties.getRecovery();
        IamAdminProvisioningService.ProvisioningResult result = provisioningService.recover(
                new IamAdminProvisioningService.RecoveryCommand(
                        recovery.getUsername(), recovery.getDisplayName(), recovery.getEmail(),
                        recovery.getTemporaryPassword(), recovery.getOperator(), recovery.getReason(),
                        recovery.getChangeTicket(), "recovery-" + UUID.randomUUID()
                )
        ).block();
        recovery.setTemporaryPassword("");
        if (result == null || !result.changed()) {
            throw new IllegalStateException("Emergency IAM recovery did not complete");
        }
        log.warn("Emergency IAM administrator recovery completed; rotate/remove recovery secrets and review the audit event");
    }
}
