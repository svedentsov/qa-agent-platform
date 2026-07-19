import { afterEach, describe, expect, it } from 'vitest';
import { buildIdentityHeaders } from './api';

describe('buildIdentityHeaders', () => {
  afterEach(() => window.localStorage.clear());

  it('never turns mutable browser values into authentication claims', () => {
    window.localStorage.setItem('user.profile', JSON.stringify({ roles: ['ADMIN'] }));
    window.localStorage.setItem('user.roles', 'ADMIN');
    window.localStorage.setItem('user.permissions', 'AGENTOPS_MANAGE');
    window.localStorage.setItem('agentops.permissions', 'AGENTOPS_MODEL_EDIT');

    const headers = buildIdentityHeaders('/agentops/evaluation-models');

    expect(headers['X-User-Id']).toBeUndefined();
    expect(headers['X-User-Name']).toBeUndefined();
    expect(headers['X-User-Roles']).toBeUndefined();
    expect(headers['X-User-Permissions']).toBeUndefined();
    expect(headers['X-AgentOps-Permissions']).toBeUndefined();
  });

  it('does not turn browser project and tenant values into scope claims', () => {
    window.localStorage.setItem('identity.projectIds', 'project-a, project-b');
    window.localStorage.setItem('identity.tenantIds', 'tenant-1;tenant-2');

    const headers = buildIdentityHeaders('/orchestrator/ask-stream');

    expect(headers['X-Project-Ids']).toBeUndefined();
    expect(headers['X-Tenant-Ids']).toBeUndefined();
  });
});
