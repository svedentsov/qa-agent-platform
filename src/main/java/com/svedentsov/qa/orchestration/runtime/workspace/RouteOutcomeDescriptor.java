package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.List;

/**
 * Хранит компактный набор данных Route Outcome Descriptor, передаваемый внутри контура рабочих областей agent runtime.
 */
public record RouteOutcomeDescriptor(
        List<String> resultItems,
        String safetyNotice,
        List<String> evidenceRequirements
) {
    public RouteOutcomeDescriptor {
        resultItems = List.copyOf(resultItems == null ? List.of() : resultItems);
        safetyNotice = safetyNotice == null ? "" : safetyNotice;
        evidenceRequirements = List.copyOf(evidenceRequirements == null ? List.of() : evidenceRequirements);
    }

    public static RouteOutcomeDescriptor empty() {
        return new RouteOutcomeDescriptor(List.of(), "", List.of());
    }
}
