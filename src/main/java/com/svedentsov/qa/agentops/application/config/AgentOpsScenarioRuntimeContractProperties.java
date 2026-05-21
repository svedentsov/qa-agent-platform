package com.svedentsov.qa.agentops.application.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@ConfigurationProperties(prefix = "agentops.scenario-builder.runtime-contract")
public class AgentOpsScenarioRuntimeContractProperties {

    private String version = "2026-05-21.v1";
    private List<PipelineStep> pipelineMapping = new ArrayList<>();

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public List<PipelineStep> getPipelineMapping() {
        return pipelineMapping;
    }

    public void setPipelineMapping(List<PipelineStep> pipelineMapping) {
        this.pipelineMapping = pipelineMapping == null ? new ArrayList<>() : pipelineMapping;
    }

    public static class PipelineStep {

        private String stepKey;
        private String title;
        private String description;
        private String colorToken;
        private List<String> expectedEventTypes;
        private List<String> optionalEventTypes;
        private Boolean required;
        private String missingStatus;
        private String missingReason;

        public String getStepKey() {
            return stepKey;
        }

        public void setStepKey(String stepKey) {
            this.stepKey = stepKey;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public String getColorToken() {
            return colorToken;
        }

        public void setColorToken(String colorToken) {
            this.colorToken = colorToken;
        }

        public List<String> getExpectedEventTypes() {
            return expectedEventTypes;
        }

        public void setExpectedEventTypes(List<String> expectedEventTypes) {
            this.expectedEventTypes = expectedEventTypes;
        }

        public List<String> getOptionalEventTypes() {
            return optionalEventTypes;
        }

        public void setOptionalEventTypes(List<String> optionalEventTypes) {
            this.optionalEventTypes = optionalEventTypes;
        }

        public Boolean getRequired() {
            return required;
        }

        public void setRequired(Boolean required) {
            this.required = required;
        }

        public String getMissingStatus() {
            return missingStatus;
        }

        public void setMissingStatus(String missingStatus) {
            this.missingStatus = missingStatus;
        }

        public String getMissingReason() {
            return missingReason;
        }

        public void setMissingReason(String missingReason) {
            this.missingReason = missingReason;
        }
    }
}
