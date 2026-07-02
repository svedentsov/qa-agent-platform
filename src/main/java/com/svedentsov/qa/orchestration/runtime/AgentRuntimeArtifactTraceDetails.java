package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная модель трассы для наблюдения, подкрепленного артефактом, без сырого содержимого.
 */
record AgentRuntimeArtifactTraceDetails(
        AgentRuntimeArtifact artifact,
        String artifactReason,
        int aggregateOutputBudgetChars,
        int aggregateOutputCharsBefore,
        int aggregateOutputCharsAfter
) {

    AgentRuntimeArtifactTraceDetails {
        artifactReason = artifactReason == null || artifactReason.isBlank()
                ? "runtime_output_budget"
                : AgentRuntimeRedactor.redactText(artifactReason);
        aggregateOutputBudgetChars = Math.max(0, aggregateOutputBudgetChars);
        aggregateOutputCharsBefore = Math.max(0, aggregateOutputCharsBefore);
        aggregateOutputCharsAfter = Math.max(0, aggregateOutputCharsAfter);
    }

    static AgentRuntimeArtifactTraceDetails from(
            AgentRuntimeArtifact artifact,
            String artifactReason,
            int aggregateOutputBudgetChars,
            int aggregateOutputCharsBefore,
            int aggregateOutputCharsAfter
    ) {
        return new AgentRuntimeArtifactTraceDetails(
                artifact,
                artifactReason,
                aggregateOutputBudgetChars,
                aggregateOutputCharsBefore,
                aggregateOutputCharsAfter
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("artifactBacked", true);
        details.put("artifactReason", artifactReason);
        details.put("artifactId", AgentRuntimeRedactor.redactText(artifact.artifactId()));
        details.put("artifactContentHash", AgentRuntimeRedactor.redactText(artifact.contentHash()));
        details.put("artifactOriginalLength", artifact.originalLength());
        details.put("artifactPreviewLength", artifact.preview().length());
        details.put("artifactPreview", AgentRuntimeRedactor.redactText(artifact.preview()));
        details.put("artifactPreviewTruncated", artifact.preview().length() < artifact.originalLength());
        details.put("artifactPreviewRedacted", true);
        details.put("artifactRawContentInTrace", false);
        details.put("aggregateOutputBudgetApplied", true);
        details.put("aggregateOutputBudgetChars", aggregateOutputBudgetChars);
        details.put("aggregateOutputCharsBefore", aggregateOutputCharsBefore);
        details.put("aggregateOutputCharsAfter", aggregateOutputCharsAfter);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
