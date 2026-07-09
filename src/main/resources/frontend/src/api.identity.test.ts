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

  it('sends stored AgentOps permissions with Curator requests', () => {
    window.localStorage.setItem('agentops.permissions', 'AGENTOPS_MODEL_EDIT');

    const headers = buildIdentityHeaders('/agent-skill-curator/proposals');

    expect(headers['X-AgentOps-Permissions']).toBe('AGENTOPS_MODEL_EDIT');
  });

  it('sends stored AgentOps permissions with Agent Learning requests', () => {
    window.localStorage.setItem('agentops.permissions', 'AGENTOPS_MODEL_PUBLISH');

    const headers = buildIdentityHeaders('/orchestrator/agent-runtime/learning/candidates');

    expect(headers['X-AgentOps-Permissions']).toBe('AGENTOPS_MODEL_PUBLISH');
  });

  it('sends stored AgentOps permissions with Agent Experience Memory requests', () => {
    window.localStorage.setItem('agentops.permissions', 'AGENTOPS_MODEL_EDIT');

    const headers = buildIdentityHeaders('/agent-experience-memory/records');

    expect(headers['X-AgentOps-Permissions']).toBe('AGENTOPS_MODEL_EDIT');
  });

  it('sends stored AgentOps permissions with Agent Doctor requests', () => {
    window.localStorage.setItem('agentops.permissions', 'AGENTOPS_MODEL_EDIT');

    const headers = buildIdentityHeaders('/agent-doctor/diagnostics');

    expect(headers['X-AgentOps-Permissions']).toBe('AGENTOPS_MODEL_EDIT');
  });

  it('sends project and tenant scopes when stored locally', () => {
    window.localStorage.setItem('identity.projectIds', 'project-a, project-b');
    window.localStorage.setItem('identity.tenantIds', 'tenant-1;tenant-2');

    const headers = buildIdentityHeaders('/orchestrator/ask-stream');

    expect(headers['X-Project-Ids']).toBe('project-a,project-b');
    expect(headers['X-Tenant-Ids']).toBe('tenant-1,tenant-2');
  });
});
