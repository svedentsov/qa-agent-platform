package com.svedentsov.qa.iam.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

class IamSecurityMetricsTest {

    @Test
    void recordsOnlyBoundedOutcomeActionAndPermissionTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        IamSecurityMetrics metrics = new IamSecurityMetrics(registry);

        metrics.authentication("login_success", "admin");
        metrics.authorization("IAM_USERS_VIEW", false);
        metrics.trackAdminMutation("create_user", Mono.just("created")).block();
        StepVerifier.create(metrics.trackAdminMutation("create_user", Mono.error(new IllegalStateException())))
                .expectError(IllegalStateException.class)
                .verify();

        assertThat(registry.get("iam.authentication.events")
                .tag("outcome", "login_success").tag("principal_class", "admin").counter().count())
                .isEqualTo(1d);
        assertThat(registry.get("iam.authorization.decisions")
                .tag("permission", "iam_users_view").tag("decision", "denied").counter().count())
                .isEqualTo(1d);
        assertThat(registry.get("iam.admin.mutations")
                .tag("action", "create_user").tag("outcome", "success").counter().count())
                .isEqualTo(1d);
        assertThat(registry.get("iam.admin.mutations")
                .tag("action", "create_user").tag("outcome", "failure").counter().count())
                .isEqualTo(1d);
        assertThat(registry.getMeters()).allMatch(meter -> meter.getId().getTags().stream()
                .noneMatch(tag -> tag.getKey().equals("user_id")
                        || tag.getKey().equals("username")
                        || tag.getKey().equals("email")
                        || tag.getKey().equals("ip")
                        || tag.getKey().equals("ip_address")
                        || tag.getKey().equals("remote_address")));
    }
}
