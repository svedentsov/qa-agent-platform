package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.J4DeploymentProofGate;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LocalExploratoryBrowserProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LoopbackTestAddressPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.PolicyView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Mono;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J4ExplorationContextServiceBoundaryTest {
    private final AssistantScope scope = new AssistantScope(
        "tenant", uuid(1), uuid(2), uuid(3));

    @Test
    void policyRequiresEveryRuntimeBoundaryAndValidatesConfiguredTarget() {
        assertThat(service(null, null, null, null).policy(scope).available()).isFalse();

        LocalExploratoryBrowserProperties disabled = properties(false, "http://127.0.0.1:8080/");
        assertThat(service(disabled, mock(LoopbackTestAddressPolicy.class), gate(true), null)
            .policy(scope).available()).isFalse();
        assertThat(service(properties(true, "http://127.0.0.1:8080/"), null, gate(true), null)
            .policy(scope).available()).isFalse();
        assertThat(service(properties(true, "http://127.0.0.1:8080/"),
            mock(LoopbackTestAddressPolicy.class), null, null).policy(scope).available()).isFalse();
        assertThat(service(properties(true, "http://127.0.0.1:8080/"),
            mock(LoopbackTestAddressPolicy.class), gate(false), null).policy(scope).available()).isFalse();

        LoopbackTestAddressPolicy address = mock(LoopbackTestAddressPolicy.class);
        PolicyView available = service(
            properties(true, "http://127.0.0.1:8080/"), address, gate(true), null).policy(scope);
        assertThat(available.available()).isTrue();
        assertThat(available.defaultStartUrl()).isEqualTo("http://127.0.0.1:8080/");
        assertThat(available.unavailableReason()).isEmpty();

        LoopbackTestAddressPolicy rejecting = mock(LoopbackTestAddressPolicy.class);
        doThrow(new SecurityException("rejected")).when(rejecting).validate(any(), anyString());
        PolicyView rejected = service(
            properties(true, "http://127.0.0.1:8080/"), rejecting, gate(true), null).policy(scope);
        assertThat(rejected.available()).isFalse();
        assertThat(rejected.unavailableReason()).isEqualTo("J4_CONTEXT_POLICY_UNAVAILABLE");
    }

    @Test
    void targetValidationCanonicalizesSchemesDefaultPortsAndExplicitPorts() {
        J4ExplorationContextService service = service(null, null, null, null);
        LoopbackTestAddressPolicy policy = mock(LoopbackTestAddressPolicy.class);
        assertThat(validate(service, "http://LOCALHOST/path", policy).toString())
            .contains("http://LOCALHOST/path", "http://LOCALHOST:80");
        assertThat(validate(service, "https://LOCALHOST/path", policy).toString())
            .contains("https://LOCALHOST/path", "https://LOCALHOST:443");
        assertThat(validate(service, "http://localhost:9090/path", policy).toString())
            .contains("http://localhost:9090/path", "http://localhost:9090");
    }

    @Test
    void targetValidationRejectsEveryUnsafeUriCoordinate() {
        J4ExplorationContextService service = service(null, null, null, null);
        LoopbackTestAddressPolicy policy = mock(LoopbackTestAddressPolicy.class);
        assertInvalidTarget(service, null, policy, NullPointerException.class);
        assertInvalidTarget(service, "/relative", policy, IllegalArgumentException.class);
        assertInvalidTarget(service, "file:///tmp/test", policy, IllegalArgumentException.class);
        assertInvalidTarget(service, "http://user@localhost/path", policy, IllegalArgumentException.class);
        assertInvalidTarget(service, "http://localhost/path?q=1", policy, IllegalArgumentException.class);
        assertInvalidTarget(service, "http://localhost/path#fragment", policy, IllegalArgumentException.class);
        assertInvalidTarget(service, "ftp://localhost/path", policy, IllegalArgumentException.class);

        LoopbackTestAddressPolicy rejecting = mock(LoopbackTestAddressPolicy.class);
        doThrow(new SecurityException("outside-loopback")).when(rejecting).validate(any(), anyString());
        assertInvalidTarget(service, "http://localhost/path", rejecting, SecurityException.class);
    }

    @Test
    void trustedActorPrefersUserIdFallsBackToUsernameAndRejectsAnonymousIdentity() {
        assertThat(trustedActor(identity(" username ", " user-id "))).isEqualTo("user-id");
        assertThat(trustedActor(identity(" username ", " "))).isEqualTo("username");
        assertThatThrownBy(() -> trustedActor(identity(" ", " ")))
            .isInstanceOf(SecurityException.class)
            .hasMessage("QA_ASSISTANT_TRUSTED_J4_CONTEXT_ACTOR_REQUIRED");
        assertThatThrownBy(() -> trustedActor(null))
            .isInstanceOf(SecurityException.class)
            .hasMessage("QA_ASSISTANT_TRUSTED_J4_CONTEXT_ACTOR_REQUIRED");
    }

    @Test
    void constructorRequiresAllSixDependencies() {
        J4ExplorationContextRepository repository = mock(J4ExplorationContextRepository.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        OrchestrationIdSource ids = namespace -> UUID.randomUUID();
        ObjectProvider<LocalExploratoryBrowserProperties> properties = provider(null);
        ObjectProvider<LoopbackTestAddressPolicy> policies = provider(null);
        ObjectProvider<J4DeploymentProofGate> deployments = provider(null);
        assertThatThrownBy(() -> new J4ExplorationContextService(
            null, security, ids, properties, policies, deployments)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J4ExplorationContextService(
            repository, null, ids, properties, policies, deployments)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J4ExplorationContextService(
            repository, security, null, properties, policies, deployments)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J4ExplorationContextService(
            repository, security, ids, null, policies, deployments)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J4ExplorationContextService(
            repository, security, ids, properties, null, deployments)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new J4ExplorationContextService(
            repository, security, ids, properties, policies, null)).isInstanceOf(NullPointerException.class);
    }

    private J4ExplorationContextService service(
        LocalExploratoryBrowserProperties configured,
        LoopbackTestAddressPolicy address,
        J4DeploymentProofGate deployment,
        RequestIdentity identity
    ) {
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        when(security.getCurrentTrustedIdentity()).thenReturn(
            identity == null ? Mono.empty() : Mono.just(identity));
        return new J4ExplorationContextService(
            mock(J4ExplorationContextRepository.class),
            security,
            namespace -> UUID.nameUUIDFromBytes(namespace.getBytes()),
            provider(configured), provider(address), provider(deployment));
    }

    private LocalExploratoryBrowserProperties properties(boolean enabled, String startUri) {
        return new LocalExploratoryBrowserProperties(
            enabled, Path.of("build", "j4-boundary"), Duration.ofSeconds(20),
            Duration.ofSeconds(10), Duration.ZERO, 1_024, true, startUri, Duration.ofMinutes(15));
    }

    private J4DeploymentProofGate gate(boolean available) {
        J4DeploymentProofGate gate = mock(J4DeploymentProofGate.class);
        when(gate.available()).thenReturn(available);
        return gate;
    }

    @SuppressWarnings("unchecked")
    private <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }

    private Object validate(
        J4ExplorationContextService service,
        String url,
        LoopbackTestAddressPolicy policy
    ) {
        return invoke(service, "validateTarget",
            new Class<?>[]{String.class, LoopbackTestAddressPolicy.class}, url, policy);
    }

    private void assertInvalidTarget(
        J4ExplorationContextService service,
        String url,
        LoopbackTestAddressPolicy policy,
        Class<? extends Throwable> type
    ) {
        assertThatThrownBy(() -> validate(service, url, policy)).isInstanceOf(type);
    }

    private String trustedActor(RequestIdentity identity) {
        J4ExplorationContextService service = service(null, null, null, identity);
        @SuppressWarnings("unchecked")
        Mono<String> actor = (Mono<String>) invoke(service, "trustedActor", new Class<?>[]{});
        return actor.block();
    }

    private RequestIdentity identity(String username, String userId) {
        return new RequestIdentity(username, userId, List.of(), List.of());
    }

    private Object invoke(
        J4ExplorationContextService target,
        String name,
        Class<?>[] parameterTypes,
        Object... arguments
    ) {
        try {
            Method method = J4ExplorationContextService.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static UUID uuid(long value) {
        return new UUID(0, value);
    }
}
