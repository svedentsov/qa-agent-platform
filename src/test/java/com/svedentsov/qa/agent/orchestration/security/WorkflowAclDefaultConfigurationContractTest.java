package com.svedentsov.qa.agent.orchestration.security;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowAclDefaultConfigurationContractTest {

    @Test
    void authenticatedPlatformAdministratorCanReviewRuntimeApprovalsWithoutDataMaskingGrant() throws Exception {
        MockEnvironment environment = new MockEnvironment();
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);
        WorkflowAclProperties properties = Binder.get(environment)
                .bind("app.security.workflow-acl", WorkflowAclProperties.class)
                .orElseThrow(() -> new IllegalStateException("Default workflow ACL configuration is required"));

        WorkflowAclGrant grant = new WorkflowAclGrantResolver(properties).resolve(new RequestIdentity(
                "platform-owner",
                "4f22aeaa-7535-4aaa-b4b7-2484659122c4",
                List.of("ROLE_ADMIN"),
                List.of("ORCHESTRATION_APPROVE")
        ));

        assertThat(grant.permissions())
                .contains("AGENT_RUNTIME_APPROVAL_REVIEW")
                .doesNotContain("DATA_MASKING_APPROVE");
        assertThat(grant.provenance()).containsExactly("agent-runtime-admin-review");
        assertThat(grant.readScopes()).isEmpty();
        assertThat(grant.writeScopes()).isEmpty();
    }
}
