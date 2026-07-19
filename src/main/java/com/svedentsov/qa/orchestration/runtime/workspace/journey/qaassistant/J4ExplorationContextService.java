package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.J4DeploymentProofGate;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LocalExploratoryBrowserProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LoopbackTestAddressPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.AllowedOrigin;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserScheme;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.*;

@Service
public final class J4ExplorationContextService {

    private static final int MINIMUM_TIMEBOX_MINUTES = 1;
    private static final int MAXIMUM_TIMEBOX_MINUTES = 240;
    private static final String ENVIRONMENT_LABEL = "Локальная изолированная среда";
    private static final List<BrowserActionKind> ALLOWED_ACTIONS = List.of(
            BrowserActionKind.READ_PAGE,
            BrowserActionKind.ACCESSIBILITY_SCAN,
            BrowserActionKind.TAKE_SCREENSHOT,
            BrowserActionKind.CAPTURE_HAR,
            BrowserActionKind.READ_CONSOLE);
    private static final List<String> ACTION_LABELS = List.of(
            "чтение страницы",
            "проверка доступности",
            "очищенный снимок",
            "очищенный журнал сети",
            "очищенный журнал консоли");

    private final J4ExplorationContextRepository repository;
    private final SecurityContextAccessor securityContext;
    private final OrchestrationIdSource ids;
    private final ObjectProvider<LocalExploratoryBrowserProperties> properties;
    private final ObjectProvider<LoopbackTestAddressPolicy> addressPolicies;
    private final ObjectProvider<J4DeploymentProofGate> deploymentProofGates;

    public J4ExplorationContextService(
            J4ExplorationContextRepository repository,
            SecurityContextAccessor securityContext,
            OrchestrationIdSource ids,
            ObjectProvider<LocalExploratoryBrowserProperties> properties,
            ObjectProvider<LoopbackTestAddressPolicy> addressPolicies,
            ObjectProvider<J4DeploymentProofGate> deploymentProofGates
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.ids = Objects.requireNonNull(ids, "ids");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.addressPolicies = Objects.requireNonNull(addressPolicies, "addressPolicies");
        this.deploymentProofGates = Objects.requireNonNull(
                deploymentProofGates, "deploymentProofGates");
    }

    public PolicyView policy(AssistantScope scope) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        LocalExploratoryBrowserProperties configured = properties.getIfAvailable();
        LoopbackTestAddressPolicy policy = addressPolicies.getIfAvailable();
        J4DeploymentProofGate deployment = deploymentProofGates.getIfAvailable();
        boolean available = configured != null && configured.enabled() && policy != null
                && deployment != null && deployment.available();
        String defaultUrl = configured == null ? "" : configured.startUri();
        if (available) {
            try {
                validateTarget(defaultUrl, policy);
            } catch (RuntimeException error) {
                available = false;
            }
        }
        return new PolicyView(
                exactScope.workspaceId(), available, ENVIRONMENT_LABEL, defaultUrl,
                MINIMUM_TIMEBOX_MINUTES, MAXIMUM_TIMEBOX_MINUTES, ACTION_LABELS,
                available ? "" : "J4_CONTEXT_POLICY_UNAVAILABLE");
    }

    public Mono<CaptureView> create(
            AssistantScope scope,
            J4ExplorationContextApiDtos.CreateRequest request
    ) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        J4ExplorationContextApiDtos.CreateRequest value = Objects.requireNonNull(request, "request");
        LocalExploratoryBrowserProperties configured = properties.getIfAvailable();
        LoopbackTestAddressPolicy addressPolicy = addressPolicies.getIfAvailable();
        J4DeploymentProofGate deployment = deploymentProofGates.getIfAvailable();
        if (configured == null || !configured.enabled() || addressPolicy == null
                || deployment == null || !deployment.available()) {
            return Mono.error(new IllegalStateException("J4_CONTEXT_POLICY_UNAVAILABLE"));
        }
        if (value.timeboxMinutes() < MINIMUM_TIMEBOX_MINUTES
                || value.timeboxMinutes() > MAXIMUM_TIMEBOX_MINUTES) {
            return Mono.error(new IllegalArgumentException("J4_CONTEXT_TIMEBOX_INVALID"));
        }
        ValidatedTarget target;
        try {
            target = validateTarget(value.startUrl(), addressPolicy);
        } catch (RuntimeException error) {
            return Mono.error(new IllegalArgumentException("J4_CONTEXT_TARGET_NOT_ALLOWED", error));
        }
        return trustedActor().flatMap(actor -> repository.create(new CreateCommand(
                ids.next("j4-context-capture"),
                ids.next("j4-context-run"),
                ids.next("j4-context-charter-step"),
                ids.next("j4-context-charter-task"),
                ids.next("j4-context-charter-artifact"),
                ids.next("j4-context-charter-receipt"),
                ids.next("j4-context-charter-evidence"),
                ids.next("j4-context-environment-step"),
                ids.next("j4-context-environment-task"),
                ids.next("j4-context-environment-artifact"),
                ids.next("j4-context-environment-receipt"),
                ids.next("j4-context-environment-evidence"),
                exactScope, value.objective(), target.startUrl(), target.allowedOrigin(),
                value.expectedChecks(), value.stopConditions(), value.timeboxMinutes(),
                ALLOWED_ACTIONS.stream().map(Enum::name).toList(),
                ENVIRONMENT_LABEL, POLICY_VERSION,
                deployment.currentProof(target.allowedOrigin()), actor,
                value.idempotencyKey())));
    }

    public Mono<CaptureView> find(AssistantScope scope, java.util.UUID captureId) {
        return repository.find(Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"));
    }

    private ValidatedTarget validateTarget(String rawUrl, LoopbackTestAddressPolicy addressPolicy) {
        URI parsed = URI.create(Objects.requireNonNull(rawUrl, "startUrl").strip()).normalize();
        if (!parsed.isAbsolute() || parsed.getHost() == null || parsed.getUserInfo() != null
                || parsed.getRawQuery() != null || parsed.getRawFragment() != null) {
            throw new IllegalArgumentException("J4_CONTEXT_TARGET_NOT_ALLOWED");
        }
        BrowserScheme scheme = BrowserScheme.valueOf(
                parsed.getScheme().toUpperCase(Locale.ROOT));
        int port = parsed.getPort() > 0
                ? parsed.getPort() : scheme == BrowserScheme.HTTPS ? 443 : 80;
        AllowedOrigin origin = new AllowedOrigin(scheme, parsed.getHost(), port, false);
        String canonicalStart = parsed.toASCIIString();
        addressPolicy.validate(List.of(origin), canonicalStart);
        try {
            String canonicalOrigin = new URI(
                    parsed.getScheme().toLowerCase(Locale.ROOT), null,
                    parsed.getHost(), port, null, null, null).toASCIIString();
            return new ValidatedTarget(canonicalStart, canonicalOrigin);
        } catch (URISyntaxException error) {
            throw new IllegalArgumentException("J4_CONTEXT_TARGET_NOT_ALLOWED", error);
        }
    }

    private Mono<String> trustedActor() {
        return securityContext.getCurrentTrustedIdentity()
                .flatMap(identity -> {
                    String actor = hasText(identity.userId()) ? identity.userId() : identity.username();
                    return hasText(actor) ? Mono.just(actor.strip()) : Mono.empty();
                })
                .switchIfEmpty(Mono.error(new SecurityException(
                        "QA_ASSISTANT_TRUSTED_J4_CONTEXT_ACTOR_REQUIRED")));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record ValidatedTarget(String startUrl, String allowedOrigin) {
    }
}
