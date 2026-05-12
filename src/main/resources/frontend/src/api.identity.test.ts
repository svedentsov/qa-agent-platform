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
});
