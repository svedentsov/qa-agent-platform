package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.PolicyView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.J6LocalTestDataControl;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.LocalJ6TestDataProperties;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J6TestDataContextServiceBoundaryTest {
    private final AssistantScope scope = new AssistantScope("tenant", uuid(1), uuid(2), uuid(3));

    @Test
    void missingConfigurationOrControlProducesSafeFallbackPolicy() {
        PolicyView noConfiguration = service(null, null, null).policy(scope).block();
        assertThat(noConfiguration.available()).isFalse();
        assertThat(noConfiguration.maximumRows()).isEqualTo(10_000);
        assertThat(noConfiguration.maximumRetentionSeconds()).isEqualTo(7 * 24 * 3_600L);
        assertThat(noConfiguration.environmentId()).isEmpty();
        assertThat(noConfiguration.environmentClass()).isEmpty();
        assertThat(noConfiguration.strategies()).hasSize(3);

        LocalJ6TestDataProperties configured = properties();
        PolicyView missingControl = service(configured, null, null).policy(scope).block();
        assertThat(missingControl.available()).isFalse();
        assertThat(missingControl.maximumRows()).isEqualTo(configured.maximumRows());
        assertThat(missingControl.maximumRetentionSeconds())
            .isEqualTo(configured.maximumRetentionSeconds());
        assertThat(missingControl.environmentId()).isEqualTo(configured.environmentId());
        assertThat(missingControl.environmentLabel()).isEqualTo(configured.environmentLabel());
    }

    @Test
    void privatePolicyProjectionCoversAvailableAndUnavailableConfiguredVariants() {
        J6TestDataContextService service = service(null, null, null);
        PolicyView fallback = policyView(service, false, null, "unavailable");
        assertThat(fallback.available()).isFalse();
        assertThat(fallback.unavailableReason()).isEqualTo("unavailable");

        LocalJ6TestDataProperties configured = properties();
        PolicyView available = policyView(service, true, configured, "");
        assertThat(available.available()).isTrue();
        assertThat(available.environmentClass()).isEqualTo("LOCAL_SYNTHETIC_ISOLATED");
        assertThat(available.maximumRows()).isEqualTo(321);
        assertThat(available.maximumRetentionSeconds()).isEqualTo(Duration.ofDays(2).toSeconds());
        assertThat(available.strategies()).first().satisfies(strategy -> {
            assertThat(strategy.available()).isTrue();
            assertThat(strategy.unavailableReason()).isEmpty();
        });

        PolicyView unavailableConfigured = policyView(service, false, configured, "off");
        assertThat(unavailableConfigured.environmentClass()).isEmpty();
        assertThat(unavailableConfigured.strategies()).first().satisfies(strategy -> {
            assertThat(strategy.available()).isFalse();
            assertThat(strategy.unavailableReason()).isNotBlank();
        });
    }

    @Test
    void trustedActorPrefersUserIdFallsBackToUsernameAndRejectsAnonymousIdentity() {
        assertThat(trustedActor(identity(" username ", " user-id "))).isEqualTo("user-id");
        assertThat(trustedActor(identity(" username ", " "))).isEqualTo("username");
        assertThatThrownBy(() -> trustedActor(identity(" ", " ")))
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("QA_ASSISTANT_TRUSTED_J6_CONTEXT_ACTOR_REQUIRED");
        assertThatThrownBy(() -> trustedActor(null))
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("QA_ASSISTANT_TRUSTED_J6_CONTEXT_ACTOR_REQUIRED");
    }

    @Test
    void constructorRequiresAllSixDependencies() {
        J6TestDataContextRepository repository = mock(J6TestDataContextRepository.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        OrchestrationIdSource ids = namespace -> UUID.randomUUID();
        ObjectProvider<LocalJ6TestDataProperties> properties = provider(null);
        ObjectProvider<J6LocalTestDataControl> controls = provider(null);
        DatabaseClient database = mock(DatabaseClient.class);
        assertThatThrownBy(() -> new J6TestDataContextService(
            null, security, ids, properties, controls, database)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6TestDataContextService(
            repository, null, ids, properties, controls, database)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6TestDataContextService(
            repository, security, null, properties, controls, database)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6TestDataContextService(
            repository, security, ids, null, controls, database)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6TestDataContextService(
            repository, security, ids, properties, null, database)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J6TestDataContextService(
            repository, security, ids, properties, controls, null)).isInstanceOf(NullPointerException.class);
    }

    private J6TestDataContextService service(
        LocalJ6TestDataProperties configured,
        J6LocalTestDataControl control,
        RequestIdentity identity
    ) {
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        when(security.getCurrentTrustedIdentity()).thenReturn(
            identity == null ? Mono.empty() : Mono.just(identity));
        return new J6TestDataContextService(
            mock(J6TestDataContextRepository.class), security,
            namespace -> UUID.nameUUIDFromBytes(namespace.getBytes()),
            provider(configured), provider(control), mock(DatabaseClient.class));
    }

    private LocalJ6TestDataProperties properties() {
        return new LocalJ6TestDataProperties(
            true, "k".repeat(32), 2, "key-v2", 321,
            Duration.ofDays(2), Duration.ofHours(3), "j6-test", "J6 Test Storage");
    }

    @SuppressWarnings("unchecked")
    private <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }

    private PolicyView policyView(
        J6TestDataContextService service,
        boolean available,
        LocalJ6TestDataProperties configured,
        String reason
    ) {
        return (PolicyView) invoke(service, "policyView",
            new Class<?>[]{UUID.class, boolean.class, LocalJ6TestDataProperties.class, String.class},
            scope.workspaceId(), available, configured, reason);
    }

    private String trustedActor(RequestIdentity identity) {
        J6TestDataContextService service = service(null, null, identity);
        @SuppressWarnings("unchecked")
        Mono<String> actor = (Mono<String>) invoke(service, "trustedActor", new Class<?>[]{});
        return actor.block();
    }

    private RequestIdentity identity(String username, String userId) {
        return new RequestIdentity(username, userId, List.of(), List.of());
    }

    private Object invoke(
        J6TestDataContextService target,
        String name,
        Class<?>[] parameterTypes,
        Object... arguments
    ) {
        try {
            Method method = J6TestDataContextService.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static UUID uuid(long value) {
        return new UUID(0, value);
    }
}
