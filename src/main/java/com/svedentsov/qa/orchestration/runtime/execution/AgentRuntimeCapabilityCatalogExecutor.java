package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeCapabilityCatalogArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Исполняет операции чтения каталога возможностей для агентской среды.
 *
 * <p>Executor не запускает capabilities и не имеет побочных эффектов: он только
 * ищет доступные возможности и возвращает безопасное описание для планировщика
 * и UI. Это держит логику обнаружения отдельно от основного фасада выполнения.</p>
 */
final class AgentRuntimeCapabilityCatalogExecutor {

    private static final int MAX_CAPABILITY_SEARCH_RESULTS = 10;

    AgentRuntimeObservation search(AgentRuntimeDecision decision, AgentRuntimeState state) {
        AgentRuntimeCapabilityCatalogArguments arguments = AgentRuntimeCapabilityCatalogArguments.from(decision);
        List<AgentCapability> matches = allCapabilities(state == null ? null : state.catalog())
                .filter(capability -> matchesCapabilitySearch(capability, arguments.query(), arguments.type(), arguments.tag()))
                .limit(MAX_CAPABILITY_SEARCH_RESULTS)
                .toList();

        Map<String, Object> details = new AgentRuntimeCapabilitySearchDetails(
                arguments.query(),
                arguments.type(),
                arguments.tag(),
                matches
        ).toMap();
        return new AgentRuntimeObservation(
                "CAPABILITY_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "Найдено возможностей: " + matches.size() + ".",
                details
        );
    }

    AgentRuntimeObservation describe(AgentRuntimeDecision decision, AgentRuntimeState state) {
        String target = decision.target();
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
                        "Возможность " + target + " доступна только исполнителю task-board и скрыта из обычного чата.",
                        AgentRuntimeCapabilityDescribeFailureDetails.workerOnly(target, currentProfile).toMap()
                );
            }
            return AgentRuntimeObservation.unsupported(
                    "CAPABILITY_DESCRIBE",
                    "Возможность недоступна в текущем каталоге: " + target
            );
        }
        return new AgentRuntimeObservation(
                "CAPABILITY_DESCRIBE",
                AgentRuntimeObservation.Status.SUCCESS,
                "Возможность " + capability.name() + ": " + capability.description(),
                AgentRuntimeCapabilityDetails.description(capability).toMap()
        );
    }

    private Stream<AgentCapability> allCapabilities(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return Stream.empty();
        }
        return Stream.concat(catalog.visible().stream(), catalog.deferrable().stream());
    }

    private boolean matchesCapabilitySearch(AgentCapability capability, String query, String type, String tag) {
        if (capability == null) {
            return false;
        }
        return matchesType(capability, type)
                && matchesTag(capability, tag)
                && matchesText(capability, query);
    }

    private boolean matchesType(AgentCapability capability, String type) {
        if (!hasText(type)) {
            return true;
        }
        String normalizedType = normalizeForSearch(type);
        return normalizeForSearch(capability.type().name()).equals(normalizedType)
                || normalizeForSearch(capability.type().name()).contains(normalizedType);
    }

    private boolean matchesTag(AgentCapability capability, String tag) {
        if (!hasText(tag)) {
            return true;
        }
        String normalizedTag = normalizeForSearch(tag);
        return capability.tags().stream()
                .map(this::normalizeForSearch)
                .anyMatch(value -> value.equals(normalizedTag) || value.contains(normalizedTag));
    }

    private boolean matchesText(AgentCapability capability, String query) {
        if (!hasText(query)) {
            return true;
        }
        String haystack = normalizeForSearch(String.join(" ",
                capability.name(),
                capability.type().name(),
                capability.description(),
                String.join(" ", capability.tags())
        ));
        for (String token : normalizeForSearch(query).split("\\s+")) {
            if (hasText(token) && !haystack.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private AgentCapability findCapability(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || !hasText(target)) {
            return null;
        }
        String normalizedTarget = target.trim();
        return allCapabilities(catalog)
                .filter(capability -> normalizedTarget.equals(capability.name()))
                .findFirst()
                .orElse(null);
    }

    private boolean isTaskBoardWorkerAction(String target) {
        return "TASK_BOARD_HEARTBEAT".equals(target)
                || "TASK_BOARD_COMPLETE".equals(target)
                || "TASK_BOARD_FAIL".equals(target)
                || "TASK_BOARD_LINK_RESULT".equals(target);
    }

    private String normalizeForSearch(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
