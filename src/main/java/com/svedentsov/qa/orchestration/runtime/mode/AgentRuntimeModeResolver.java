package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;

/**
 * Выбирает эффективный runtime mode из request, isolation envelope и внутреннего context payload.
 *
 * <p>Resolver не доверяет пользовательскому вводу как источнику прав. Явно запрошенный режим
 * применяется только если он известен и не зарезервирован для системного источника. Служебные
 * источники вроде task board и webhook имеют приоритет над пользовательским выбором.</p>
 */
@Component
public class AgentRuntimeModeResolver {

    public static final String REQUESTED_RUNTIME_MODE_KEY = "runtimeMode";
    public static final String REQUESTED_RUNTIME_MODE_ID_KEY = "runtimeModeId";
    public static final String REQUESTED_AGENT_RUNTIME_MODE_KEY = "agentRuntimeMode";

    private final AgentRuntimeModeRegistry registry;
    private final AgentRuntimeModeFingerprintService fingerprintService;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeModeMetrics runtimeModeMetrics;

    public AgentRuntimeModeResolver() {
        this(new AgentRuntimeModeRegistry(), new AgentRuntimeModeFingerprintService(), new AgentWorkflowProperties());
    }

    public AgentRuntimeModeResolver(
        AgentRuntimeModeRegistry registry,
        AgentRuntimeModeFingerprintService fingerprintService,
        AgentWorkflowProperties workflowProperties
    ) {
        this(registry, fingerprintService, workflowProperties, AgentRuntimeModeMetrics.noop());
    }

    @Autowired
    public AgentRuntimeModeResolver(
        AgentRuntimeModeRegistry registry,
        AgentRuntimeModeFingerprintService fingerprintService,
        AgentWorkflowProperties workflowProperties,
        AgentRuntimeModeMetrics runtimeModeMetrics
    ) {
        this.registry = registry == null ? new AgentRuntimeModeRegistry() : registry;
        this.fingerprintService = fingerprintService == null
            ? new AgentRuntimeModeFingerprintService()
            : fingerprintService;
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.runtimeModeMetrics = runtimeModeMetrics == null ? AgentRuntimeModeMetrics.noop() : runtimeModeMetrics;
    }

    public AgentRuntimeModeResolution resolve(
        UniversalRequest request,
        AgentRuntimeIsolationEnvelope envelope,
        Map<String, Object> payload
    ) {
        CapabilityProfile profile = capabilityProfile(request, envelope, payload);
        String requestSource = envelope == null ? "" : envelope.requestSource();
        String requested = requestedMode(payload);
        if (!workflowProperties.isRuntimeModesEnabled()) {
            return selected(
                requested,
                registry.defaultForProfile(profile),
                AgentRuntimeModeSelectionSource.FEATURE_FLAG_DISABLED,
                requested.isBlank() ? null : requested,
                "RUNTIME_MODES_DISABLED"
            );
        }

        if (profile == CapabilityProfile.TASK_WORKER) {
            return selected(
                requested,
                registry.required(AgentRuntimeModeRegistry.TASK_WORKER),
                AgentRuntimeModeSelectionSource.TASK_BOARD_ASSIGNMENT,
                null,
                null
            );
        }
        if (profile == CapabilityProfile.WEBHOOK_SAFE || isWebhookSource(requestSource)) {
            return selected(
                requested,
                registry.required(AgentRuntimeModeRegistry.WEBHOOK_SAFE),
                AgentRuntimeModeSelectionSource.WEBHOOK_SOURCE,
                null,
                null
            );
        }
        if (!requested.isBlank()) {
            AgentRuntimeModeSpec requestedSpec = registry.find(requested).orElse(null);
            if (requestedSpec != null && !registry.isReservedForInternalSource(requestedSpec.id())) {
                return selected(requested, requestedSpec, AgentRuntimeModeSelectionSource.USER_REQUEST, null, null);
            }
            AgentRuntimeModeSpec fallback = registry.defaultForProfile(profile);
            return selected(
                requested,
                fallback,
                AgentRuntimeModeSelectionSource.CAPABILITY_PROFILE,
                requested,
                requestedSpec == null ? "UNKNOWN_RUNTIME_MODE" : "MODE_RESERVED_FOR_INTERNAL_SOURCE"
            );
        }
        if (profile != null) {
            return selected(
                "",
                registry.defaultForProfile(profile),
                AgentRuntimeModeSelectionSource.CAPABILITY_PROFILE,
                null,
                null
            );
        }
        InteractionMode interactionMode = request == null ? null : request.mode();
        CapabilityProfile fallbackProfile = interactionMode == InteractionMode.AGENT
            ? CapabilityProfile.AGENT
            : CapabilityProfile.CHAT;
        return selected(
            "",
            registry.defaultForProfile(fallbackProfile),
            AgentRuntimeModeSelectionSource.INTERACTION_MODE_FALLBACK,
            null,
            null
        );
    }

    private AgentRuntimeModeResolution selected(
        String requested,
        AgentRuntimeModeSpec mode,
        AgentRuntimeModeSelectionSource selectedBy,
        String fallbackFrom,
        String fallbackReason
    ) {
        AgentRuntimeModeResolution resolution = new AgentRuntimeModeResolution(
            requested,
            mode,
            selectedBy,
            fallbackFrom,
            fallbackReason,
            fingerprintService.fingerprint(mode),
            workflowProperties.isRuntimeModesEnabled() && workflowProperties.isRuntimeModesStrictEnforcement()
        );
        runtimeModeMetrics.recordSelected(resolution);
        return resolution;
    }

    private static CapabilityProfile capabilityProfile(
        UniversalRequest request,
        AgentRuntimeIsolationEnvelope envelope,
        Map<String, Object> payload
    ) {
        CapabilityProfile fromPayload = capabilityProfileFromPayload(payload);
        if (fromPayload != null) {
            return fromPayload;
        }
        if (envelope != null && envelope.capabilityProfile() != null) {
            return envelope.capabilityProfile();
        }
        return CapabilityProfile.from(request);
    }

    private static CapabilityProfile capabilityProfileFromPayload(Map<String, Object> payload) {
        if (payload == null) {
            return null;
        }
        Object raw = payload.get("capabilityProfile");
        if (raw instanceof CapabilityProfile profile) {
            return profile;
        }
        if (raw instanceof String value && !value.isBlank()) {
            try {
                return CapabilityProfile.valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String requestedMode(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return "";
        }
        return firstText(
            payload.get(REQUESTED_RUNTIME_MODE_KEY),
            payload.get(REQUESTED_RUNTIME_MODE_ID_KEY),
            payload.get(REQUESTED_AGENT_RUNTIME_MODE_KEY)
        );
    }

    private static String firstText(Object... values) {
        if (values == null) {
            return "";
        }
        for (Object value : values) {
            if (value != null && !value.toString().isBlank()) {
                return value.toString().trim();
            }
        }
        return "";
    }

    private static boolean isWebhookSource(String requestSource) {
        return requestSource != null && requestSource.toLowerCase(Locale.ROOT).contains("webhook");
    }
}
