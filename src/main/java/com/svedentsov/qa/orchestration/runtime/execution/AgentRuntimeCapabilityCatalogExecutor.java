package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityDiscovery;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityInputSchema;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailabilityStatus;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeCapabilityCatalogArguments;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.LinkedHashMap;
import java.util.Map;

/** Read-only capability catalog search and exact-schema describe operations. */
final class AgentRuntimeCapabilityCatalogExecutor {

    AgentRuntimeObservation search(AgentRuntimeDecision decision, AgentRuntimeState state) {
        AgentRuntimeCapabilityCatalogArguments arguments = AgentRuntimeCapabilityCatalogArguments.from(decision);
        AgentCapabilityDiscovery.Query query = new AgentCapabilityDiscovery.Query(
                arguments.query(),
                arguments.type(),
                arguments.tag(),
                arguments.domain(),
                arguments.scope(),
                arguments.limit()
        );
        AgentCapabilityDiscovery.SearchResult result = AgentCapabilityDiscovery.search(
                state == null ? null : state.catalog(),
                query
        );
        Map<String, Object> details = new AgentRuntimeCapabilitySearchDetails(
                arguments.query(),
                arguments.type(),
                arguments.tag(),
                arguments.domain(),
                arguments.scope(),
                result.matches(),
                result.traceSummary(),
                arguments.limit()
        ).toMap();
        return new AgentRuntimeObservation(
                "CAPABILITY_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "Найдено возможностей: " + result.matches().size() + ".",
                details
        );
    }

    AgentRuntimeObservation describe(AgentRuntimeDecision decision, AgentRuntimeState state) {
        String target = decision == null ? null : decision.target();
        if (!hasText(target)) {
            return new AgentRuntimeObservation(
                    "CAPABILITY_DESCRIBE",
                    AgentRuntimeObservation.Status.FAILURE,
                    "Нужно указать название возможности.",
                    AgentRuntimeCapabilityDescribeFailureDetails.missingTarget().toMap()
            );
        }
        AgentCapability capability = findCapability(state == null ? null : state.catalog(), target);
        if (capability == null) {
            if (isTaskBoardWorkerAction(target)) {
                CapabilityProfile currentProfile = state == null || state.catalog() == null
                        ? CapabilityProfile.AGENT
                        : state.catalog().profile();
                return new AgentRuntimeObservation(
                        "CAPABILITY_DESCRIBE",
                        AgentRuntimeObservation.Status.UNSUPPORTED,
                        "Возможность доступна только исполнителю task-board и скрыта из обычного чата.",
                        AgentRuntimeCapabilityDescribeFailureDetails.workerOnly(target, currentProfile).toMap()
                );
            }
            return new AgentRuntimeObservation(
                    "CAPABILITY_DESCRIBE",
                    AgentRuntimeObservation.Status.UNSUPPORTED,
                    "Возможность отсутствует в текущем каталоге.",
                    Map.of(
                            "failureCode", "CAPABILITY_NOT_FOUND",
                            "requestedCapability", target,
                            "schemaLoadedBeforeExecute", false
                    )
            );
        }
        if (!capability.availability().isAvailable()) {
            return unavailableDescription(capability);
        }
        AgentCapabilityInputSchema inputSchema = AgentCapabilityInputSchema.from(capability);
        Map<String, Object> details = new LinkedHashMap<>(
                AgentRuntimeCapabilityDetails.description(capability).toMap()
        );
        details.putAll(inputSchema.describeDetails());
        return new AgentRuntimeObservation(
                "CAPABILITY_DESCRIBE",
                AgentRuntimeObservation.Status.SUCCESS,
                "Возможность " + capability.name() + ": " + capability.description(),
                details
        );
    }

    private AgentRuntimeObservation unavailableDescription(AgentCapability capability) {
        CapabilityAvailabilityStatus status = capability.availability().status();
        String failureCode = switch (status) {
            case FORBIDDEN -> "CAPABILITY_FORBIDDEN";
            case REQUIRES_CONFIGURATION -> "CAPABILITY_REQUIRES_CONFIGURATION";
            case UNAVAILABLE -> "CAPABILITY_UNAVAILABLE";
            case AVAILABLE -> "CAPABILITY_AVAILABLE";
        };
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("failureCode", failureCode);
        details.put("availabilityStatus", status.name());
        details.put("requestedCapability", capability.name());
        if (status == CapabilityAvailabilityStatus.REQUIRES_CONFIGURATION
                && capability.availability().requiredIntegration() != null) {
            details.put("requiredIntegration", capability.availability().requiredIntegration());
        }
        details.put("schemaLoadedBeforeExecute", false);
        return new AgentRuntimeObservation(
                "CAPABILITY_DESCRIBE",
                AgentRuntimeObservation.Status.UNSUPPORTED,
                "Возможность недоступна для выполнения в текущем контуре.",
                details
        );
    }

    private AgentCapability findCapability(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || !hasText(target)) {
            return null;
        }
        String normalized = target.trim();
        return catalog.allCapabilities().stream()
                .filter(capability -> capability != null && normalized.equals(capability.name()))
                .findFirst()
                .orElse(null);
    }

    private boolean isTaskBoardWorkerAction(String target) {
        return "TASK_BOARD_HEARTBEAT".equals(target)
                || "TASK_BOARD_COMPLETE".equals(target)
                || "TASK_BOARD_FAIL".equals(target)
                || "TASK_BOARD_LINK_RESULT".equals(target);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
