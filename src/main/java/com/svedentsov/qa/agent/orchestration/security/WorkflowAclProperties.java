package com.svedentsov.qa.agent.orchestration.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Server-owned workflow ACL grants. Capability metadata declares requirements; it never creates grants.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.security.workflow-acl")
public class WorkflowAclProperties {

    private Map<String, GrantRule> grants = new LinkedHashMap<>();

    @Getter
    @Setter
    public static class GrantRule {

        private List<String> subjects = new ArrayList<>();
        private List<String> authorities = new ArrayList<>();
        private List<String> permissions = new ArrayList<>();
        private List<String> readScopes = new ArrayList<>();
        private List<String> writeScopes = new ArrayList<>();
    }
}
