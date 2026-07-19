package com.svedentsov.qa.iam.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record EffectiveAccess(
        List<IamRoleGrant> roles,
        Set<String> permissions,
        Map<String, List<PermissionProvenance>> provenance,
        String authorizationStamp
) {

    public Set<String> roleCodes() {
        return roles.stream().map(IamRoleGrant::code).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
