import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { buildIdentityHeaders } from './api';
import { DEFAULT_USER_PROFILE, useUserStore } from './state/useUserStore';

describe('buildIdentityHeaders', () => {
  beforeEach(() => {
    window.localStorage.clear();
    useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
  });

  afterEach(() => {
    window.localStorage.clear();
    useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
  });

  it('sends local administrator authorities with AgentOps requests', () => {
    const headers = buildIdentityHeaders('/agentops/evaluation-models');

    expect(headers['X-User-Name']).toBe('svedentsov@gmail.com');
    expect(headers['X-User-Roles']).toBe('ADMIN');
    expect(headers['X-User-Permissions']).toBe('AGENTOPS_MANAGE');
  });

  it('sends project and tenant scopes when stored locally', () => {
    window.localStorage.setItem('identity.projectIds', 'project-a, project-b');
    window.localStorage.setItem('identity.tenantIds', 'tenant-1;tenant-2');

    const headers = buildIdentityHeaders('/orchestrator/ask-stream');

    expect(headers['X-Project-Ids']).toBe('project-a,project-b');
    expect(headers['X-Tenant-Ids']).toBe('tenant-1,tenant-2');
  });
});
