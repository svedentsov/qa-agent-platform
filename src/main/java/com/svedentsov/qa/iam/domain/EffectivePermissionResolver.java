package com.svedentsov.qa.iam.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class EffectivePermissionResolver {

    public EffectiveAccess resolve(
            IamUserRecord user,
            List<IamRoleGrant> roles,
            List<StoredPermissionGrant> storedGrants,
            long catalogVersion
    ) {
        List<IamRoleGrant> sortedRoles = roles.stream()
                .sorted(Comparator.comparing(IamRoleGrant::code))
                .toList();
        LinkedHashMap<String, LinkedHashSet<PermissionProvenance>> sources = new LinkedHashMap<>();
        boolean admin = roles.stream().anyMatch(role -> IamRoleCodes.ADMIN.equals(role.code()));

        if (admin) {
            for (String code : IamPermissionCatalog.humanAdminWildcard()) {
                sources.computeIfAbsent(code, ignored -> new LinkedHashSet<>())
                        .add(new PermissionProvenance(
                                PermissionProvenance.Source.ADMIN_WILDCARD,
                                null,
                                IamRoleCodes.ADMIN
                        ));
            }
        } else {
            for (StoredPermissionGrant grant : storedGrants) {
                validateStoredGrant(grant);
                sources.computeIfAbsent(grant.permissionCode(), ignored -> new LinkedHashSet<>())
                        .add(new PermissionProvenance(grant.source(), grant.sourceId(), grant.sourceCode()));
            }
            expandDependencies(sources);
        }

        LinkedHashSet<String> permissions = new LinkedHashSet<>();
        LinkedHashMap<String, List<PermissionProvenance>> provenance = new LinkedHashMap<>();
        IamPermissionCatalog.definitions().stream()
                .map(PermissionDefinition::code)
                .filter(sources::containsKey)
                .forEach(code -> {
                    permissions.add(code);
                    provenance.put(code, List.copyOf(sources.get(code)));
                });

        String stamp = AuthorizationStamp.compute(
                user.id(), user.securityVersion(), sortedRoles, catalogVersion
        );
        return new EffectiveAccess(
                sortedRoles,
                Set.copyOf(permissions),
                Map.copyOf(provenance),
                stamp
        );
    }

    private void validateStoredGrant(StoredPermissionGrant grant) {
        PermissionDefinition permission = IamPermissionCatalog.requireDefinition(grant.permissionCode());
        if (!permission.enabled() || permission.audience() != PermissionAudience.HUMAN) {
            throw new IllegalStateException("Unsafe stored HUMAN grant: " + grant.permissionCode());
        }
        if (grant.source() == PermissionProvenance.Source.DIRECT
                && (!permission.directGrantAllowed()
                || permission.grantPolicy() != PermissionGrantPolicy.ASSIGNABLE)) {
            throw new IllegalStateException("Unsafe direct grant: " + grant.permissionCode());
        }
        if (grant.source() == PermissionProvenance.Source.ROLE
                && permission.grantPolicy() != PermissionGrantPolicy.ASSIGNABLE
                && permission.grantPolicy() != PermissionGrantPolicy.BASELINE) {
            throw new IllegalStateException("Unsafe role grant: " + grant.permissionCode());
        }
    }

    private void expandDependencies(Map<String, LinkedHashSet<PermissionProvenance>> sources) {
        Deque<String> pending = new ArrayDeque<>(sources.keySet());
        Set<String> expanded = new LinkedHashSet<>();
        while (!pending.isEmpty()) {
            String code = pending.removeFirst();
            if (!expanded.add(code)) {
                continue;
            }
            PermissionDefinition definition = IamPermissionCatalog.requireDefinition(code);
            for (String dependency : definition.dependencies()) {
                PermissionDefinition dependencyDefinition = IamPermissionCatalog.requireDefinition(dependency);
                if (dependencyDefinition.audience() != PermissionAudience.HUMAN
                        || (definition.grantPolicy() == PermissionGrantPolicy.ASSIGNABLE
                        && dependencyDefinition.grantPolicy() != PermissionGrantPolicy.ASSIGNABLE
                        && dependencyDefinition.grantPolicy() != PermissionGrantPolicy.BASELINE)) {
                    throw new IllegalStateException("Unsafe permission dependency: " + code + " -> " + dependency);
                }
                List<PermissionProvenance> parents = new ArrayList<>(sources.get(code));
                LinkedHashSet<PermissionProvenance> dependencySources =
                        sources.computeIfAbsent(dependency, ignored -> new LinkedHashSet<>());
                parents.stream()
                        .map(parent -> new PermissionProvenance(
                                PermissionProvenance.Source.DEPENDENCY,
                                parent.sourceId(),
                                code
                        ))
                        .forEach(dependencySources::add);
                pending.addLast(dependency);
            }
        }
    }
}
