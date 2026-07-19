package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.DeploymentProof;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Optional operator pins; the running application still derives the actual J4 proof itself. */
@ConfigurationProperties("qa.orchestration.j4.deployment-proof")
public record J4DeploymentProofProperties(
        String deploymentRevision,
        String deploymentEvidenceHash
) {
    public J4DeploymentProofProperties {
        deploymentRevision = normalize(deploymentRevision);
        deploymentEvidenceHash = normalize(deploymentEvidenceHash);
    }

    public DeploymentProof proof() {
        return new DeploymentProof(deploymentRevision, deploymentEvidenceHash);
    }

    public boolean empty() {
        return deploymentRevision.isEmpty() && deploymentEvidenceHash.isEmpty();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip();
    }
}
