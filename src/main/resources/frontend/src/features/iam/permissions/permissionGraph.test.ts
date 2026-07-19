import { describe, expect, it } from 'vitest';
import type { IamPermissionItem, IamRoleSummary } from '../api/iamApiTypes';
import {
  addWithDependencies,
  permissionDiff,
  removeWithDependents,
  resolveEffectivePermissionPreview,
} from './permissionGraph';

const permission = (code: string, dependencies: string[] = []): IamPermissionItem => ({
  id: code,
  code,
  name: code,
  category: 'TEST',
  riskLevel: 'LOW',
  audience: 'HUMAN',
  grantPolicy: 'ASSIGNABLE',
  directGrantAllowed: true,
  displayOrder: 1,
  enabled: true,
  dependencies,
});

const catalog = [permission('VIEW'), permission('EDIT', ['VIEW']), permission('PUBLISH', ['EDIT'])];

describe('permission dependency graph', () => {
  it('adds the complete transitive prerequisite closure', () => {
    expect([...addWithDependencies([], 'PUBLISH', catalog)].sort()).toEqual(['EDIT', 'PUBLISH', 'VIEW']);
  });

  it('removes every selected dependent when a prerequisite is removed', () => {
    const result = removeWithDependents(['VIEW', 'EDIT', 'PUBLISH'], 'VIEW', catalog);
    expect([...result.selected]).toEqual([]);
    expect(result.removed.sort()).toEqual(['EDIT', 'PUBLISH', 'VIEW']);
  });

  it('creates a deterministic impact diff', () => {
    expect(permissionDiff(['VIEW', 'EDIT'], ['VIEW', 'PUBLISH'])).toEqual({ added: ['PUBLISH'], removed: ['EDIT'] });
  });

  it('previews unsaved direct permissions and dependency provenance', () => {
    const role: Pick<IamRoleSummary, 'id' | 'code' | 'permissions'> = {
      id: 'user-role',
      code: 'USER',
      permissions: [],
    };

    expect(resolveEffectivePermissionPreview(
      [role.id],
      [role],
      ['VIEW', 'EDIT'],
      catalog,
    )).toEqual([
      {
        code: 'EDIT',
        sources: [{ source: 'DIRECT' }],
      },
      {
        code: 'VIEW',
        sources: [
          { source: 'DIRECT' },
          { source: 'DEPENDENCY', sourceId: undefined, sourceCode: 'EDIT' },
        ],
      },
    ]);

    expect(resolveEffectivePermissionPreview([role.id], [role], ['VIEW'], catalog)).toEqual([
      { code: 'VIEW', sources: [{ source: 'DIRECT' }] },
    ]);
  });

  it('previews the ADMIN wildcard from the active HUMAN catalog', () => {
    const admin: Pick<IamRoleSummary, 'id' | 'code' | 'permissions'> = {
      id: 'admin-role',
      code: 'ADMIN',
      permissions: [],
    };

    expect(resolveEffectivePermissionPreview([admin.id], [admin], [], catalog))
      .toHaveLength(catalog.length);
    expect(resolveEffectivePermissionPreview([admin.id], [admin], [], catalog)[0].sources)
      .toEqual([{ source: 'ADMIN_WILDCARD', sourceCode: 'ADMIN' }]);
  });
});
