package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityInputSchema;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailabilityStatus;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Resolves one exact executable capability and loads its full schema before any side effect. */
final class AgentRuntimeExecutableCapabilityResolver {

    private static final Set<AgentCapabilityType> AGENT_TYPES = Set.of(
            AgentCapabilityType.SYSTEM_AGENT,
            AgentCapabilityType.TOOL_AGENT,
            AgentCapabilityType.CUSTOM_AGENT
    );

    private AgentRuntimeExecutableCapabilityResolver() {
    }

    static Resolution agentResolution(AgentCapabilityCatalog catalog, String target) {
        return resolve(catalog, target, AGENT_TYPES);
    }

    static Resolution delegatedAgentResolution(AgentCapabilityCatalog catalog, String target) {
        Resolution resolution = resolve(catalog, target, Set.of(
                AgentCapabilityType.SYSTEM_AGENT,
                AgentCapabilityType.TOOL_AGENT
        ));
        if (resolution.status() == ResolutionStatus.TYPE_MISMATCH
                && resolution.capability() != null
                && resolution.capability().type() == AgentCapabilityType.CUSTOM_AGENT) {
            return resolution.withFailureCode("CAPABILITY_DELEGATION_SCOPE_DENIED");
        }
        return resolution;
    }

    static Resolution pipelineResolution(AgentCapabilityCatalog catalog, String target) {
        return resolve(catalog, target, Set.of(AgentCapabilityType.PIPELINE));
    }

    /** Compatibility helper. Schema loading still happens before the capability is returned. */
    static AgentCapability agent(AgentCapabilityCatalog catalog, String target) {
        Resolution resolution = agentResolution(catalog, target);
        return resolution.executable() ? resolution.capability() : null;
    }

    private static Resolution resolve(
            AgentCapabilityCatalog catalog,
            String target,
            Set<AgentCapabilityType> allowedTypes
    ) {
        if (catalog == null || target == null || target.isBlank()) {
            return Resolution.failure(ResolutionStatus.NOT_FOUND, target, null, "CAPABILITY_NOT_FOUND");
        }
        String exactTarget = target.trim();
        AgentCapability capability = catalog.allCapabilities().stream()
                .filter(item -> item != null && exactTarget.equals(item.name()))
                .sorted(Comparator.comparing(item -> item.type().name()))
                .findFirst()
                .orElse(null);
        if (capability == null) {
            return Resolution.failure(ResolutionStatus.NOT_FOUND, exactTarget, null, "CAPABILITY_NOT_FOUND");
        }
        if (!allowedTypes.contains(capability.type())) {
            return Resolution.failure(
                    ResolutionStatus.TYPE_MISMATCH,
                    exactTarget,
                    capability,
                    "CAPABILITY_TYPE_MISMATCH"
            );
        }
        CapabilityAvailabilityStatus availability = capability.availability() == null
                ? CapabilityAvailabilityStatus.UNAVAILABLE
                : capability.availability().status();
        if (availability != CapabilityAvailabilityStatus.AVAILABLE) {
            return switch (availability) {
                case FORBIDDEN -> Resolution.failure(
                        ResolutionStatus.FORBIDDEN, exactTarget, capability, "CAPABILITY_FORBIDDEN"
                );
                case REQUIRES_CONFIGURATION -> Resolution.failure(
                        ResolutionStatus.REQUIRES_CONFIGURATION,
                        exactTarget,
                        capability,
                        "CAPABILITY_REQUIRES_CONFIGURATION"
                );
                case UNAVAILABLE -> Resolution.failure(
                        ResolutionStatus.UNAVAILABLE, exactTarget, capability, "CAPABILITY_UNAVAILABLE"
                );
                case AVAILABLE -> throw new IllegalStateException("Unexpected available capability branch");
            };
        }
        AgentCapabilityInputSchema schema = AgentCapabilityInputSchema.from(capability);
        return new Resolution(
                ResolutionStatus.EXECUTABLE,
                exactTarget,
                capability,
                schema,
                null
        );
    }

    enum ResolutionStatus {
        EXECUTABLE,
        NOT_FOUND,
        UNAVAILABLE,
        REQUIRES_CONFIGURATION,
        FORBIDDEN,
        TYPE_MISMATCH
    }

    record Resolution(
            ResolutionStatus status,
            String requestedTarget,
            AgentCapability capability,
            AgentCapabilityInputSchema inputSchema,
            String failureCode
    ) {

        Resolution {
            status = status == null ? ResolutionStatus.NOT_FOUND : status;
            requestedTarget = requestedTarget == null ? "" : requestedTarget.trim();
            failureCode = failureCode == null ? null : failureCode.trim();
            if (status == ResolutionStatus.EXECUTABLE && (capability == null || inputSchema == null)) {
                throw new IllegalArgumentException("Executable resolution requires capability and loaded schema");
            }
        }

        static Resolution failure(
                ResolutionStatus status,
                String target,
                AgentCapability capability,
                String failureCode
        ) {
            return new Resolution(status, target, capability, null, failureCode);
        }

        boolean executable() {
            return status == ResolutionStatus.EXECUTABLE;
        }

        Resolution withFailureCode(String code) {
            return new Resolution(status, requestedTarget, capability, inputSchema, code);
        }

        Map<String, Object> failureDetails() {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("failureCode", failureCode == null ? "CAPABILITY_NOT_EXECUTABLE" : failureCode);
            details.put("resolutionStatus", status.name());
            details.put("requestedCapability", requestedTarget);
            details.put("schemaLoadedBeforeExecute", false);
            if (capability != null) {
                details.put("actualCapabilityType", capability.type().name());
                details.put("availabilityStatus", capability.availability().status().name());
                if (status == ResolutionStatus.REQUIRES_CONFIGURATION
                        && capability.availability().requiredIntegration() != null) {
                    details.put("requiredIntegration", capability.availability().requiredIntegration());
                }
            }
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
        }

        AgentRuntimeObservation withSchemaTrace(AgentRuntimeObservation observation) {
            if (!executable() || observation == null) {
                return observation;
            }
            Map<String, Object> details = new LinkedHashMap<>(observation.details());
            details.put("capabilitySchema", inputSchema.traceSummary());
            return new AgentRuntimeObservation(
                    observation.capabilityName(),
                    observation.status(),
                    observation.summary(),
                    details,
                    observation.messageRole(),
                    observation.messageName(),
                    observation.messageContent(),
                    observation.plannerMessageContent()
            );
        }
    }
}
