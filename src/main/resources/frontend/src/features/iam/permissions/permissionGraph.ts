import type {
  IamEffectivePermission,
  IamPermissionItem,
  IamPermissionSource,
  IamRoleSummary,
} from '../api/iamApiTypes';

const byCode = (catalog: IamPermissionItem[]): Map<string, IamPermissionItem> =>
  new Map(catalog.map((permission) => [permission.code, permission]));

export const addWithDependencies = (
  selected: Iterable<string>,
  code: string,
  catalog: IamPermissionItem[],
): Set<string> => {
  const result = new Set(selected);
  const definitions = byCode(catalog);
  const visit = (candidate: string) => {
    if (result.has(candidate)) return;
    result.add(candidate);
    definitions.get(candidate)?.dependencies.forEach(visit);
  };
  visit(code);
  return result;
};

export const removeWithDependents = (
  selected: Iterable<string>,
  code: string,
  catalog: IamPermissionItem[],
): { selected: Set<string>; removed: string[] } => {
  const result = new Set(selected);
  const removed = new Set<string>();
  const remove = (candidate: string) => {
    if (!result.delete(candidate)) return;
    removed.add(candidate);
    catalog
      .filter((permission) => result.has(permission.code) && permission.dependencies.includes(candidate))
      .forEach((dependent) => remove(dependent.code));
  };
  remove(code);
  return { selected: result, removed: [...removed] };
};

export const permissionDiff = (before: Iterable<string>, after: Iterable<string>) => {
  const previous = new Set(before);
  const next = new Set(after);
  return {
    added: [...next].filter((code) => !previous.has(code)).sort(),
    removed: [...previous].filter((code) => !next.has(code)).sort(),
  };
};

export const assignableHumanPermissions = (catalog: IamPermissionItem[], direct: boolean) =>
  catalog.filter((permission) => permission.enabled
    && permission.audience === 'HUMAN'
    && (permission.grantPolicy === 'ASSIGNABLE' || (!direct && permission.grantPolicy === 'BASELINE'))
    && (!direct || permission.directGrantAllowed));

type PreviewRole = Pick<IamRoleSummary, 'id' | 'code' | 'permissions'>;

/**
 * Mirrors the server-side effective-access resolver for the unsaved role/direct
 * selection. The server remains authoritative after save; this preview only
 * prevents the editor from showing stale counts and provenance while dirty.
 */
export const resolveEffectivePermissionPreview = (
  selectedRoleIds: Iterable<string>,
  roles: PreviewRole[],
  directPermissions: Iterable<string>,
  catalog: IamPermissionItem[],
): IamEffectivePermission[] => {
  const selectedIds = new Set(selectedRoleIds);
  const selectedRoles = roles.filter((role) => selectedIds.has(role.id));
  const orderedCatalog = [...catalog].sort((left, right) =>
    left.displayOrder - right.displayOrder || left.code.localeCompare(right.code));

  if (selectedRoles.some((role) => role.code === 'ADMIN')) {
    return orderedCatalog
      .filter((permission) => permission.enabled && permission.audience === 'HUMAN')
      .map((permission) => ({
        code: permission.code,
        sources: [{ source: 'ADMIN_WILDCARD', sourceCode: 'ADMIN' }],
      }));
  }

  const definitions = byCode(catalog);
  const sourcesByCode = new Map<string, IamPermissionSource[]>();
  const sourceKey = (source: IamPermissionSource) =>
    `${source.source}:${source.sourceId ?? ''}:${source.sourceCode ?? ''}`;

  const add = (code: string, source: IamPermissionSource) => {
    const definition = definitions.get(code);
    if (!definition?.enabled || definition.audience !== 'HUMAN') return;

    const sources = sourcesByCode.get(code) ?? [];
    if (sources.some((candidate) => sourceKey(candidate) === sourceKey(source))) return;
    sources.push(source);
    sourcesByCode.set(code, sources);

    definition.dependencies.forEach((dependency) => add(dependency, {
      source: 'DEPENDENCY',
      sourceId: source.sourceId,
      sourceCode: code,
    }));
  };

  selectedRoles.forEach((role) => role.permissions.forEach((code) => add(code, {
    source: 'ROLE',
    sourceId: role.id,
    sourceCode: role.code,
  })));
  [...directPermissions].forEach((code) => add(code, { source: 'DIRECT' }));

  return orderedCatalog
    .filter((permission) => sourcesByCode.has(permission.code))
    .map((permission) => ({
      code: permission.code,
      sources: sourcesByCode.get(permission.code) ?? [],
    }));
};
