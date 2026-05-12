import { afterEach, describe, expect, it, vi } from 'vitest';

const importStore = async () => {
  vi.resetModules();
  return import('./useUserStore');
};

describe('useUserStore local administrator profile', () => {
  afterEach(() => {
    window.localStorage.clear();
    vi.resetModules();
  });

  it('adds AgentOps administrator authorities to the default local user', async () => {
    const { useUserStore } = await importStore();

    const user = useUserStore.getState().user;

    expect(user?.email).toBe('svedentsov@gmail.com');
    expect(user?.roles).toContain('ADMIN');
    expect(user?.permissions).toContain('AGENTOPS_MANAGE');
  });

  it('upgrades an old stored default profile that was saved before authorities existed', async () => {
    window.localStorage.setItem('user.profile', JSON.stringify({
      id: '1',
      name: 'Igor',
      email: 'svedentsov@gmail.com',
      initials: 'IS',
    }));

    const { useUserStore } = await importStore();

    const user = useUserStore.getState().user;
    expect(user?.roles).toContain('ADMIN');
    expect(user?.permissions).toContain('AGENTOPS_MANAGE');
  });

  it('does not grant AgentOps administrator authorities to a custom profile', async () => {
    window.localStorage.setItem('user.profile', JSON.stringify({
      id: 'viewer-1',
      name: 'Viewer',
      email: 'viewer@example.test',
      initials: 'VW',
    }));

    const { useUserStore } = await importStore();

    const user = useUserStore.getState().user;
    expect(user?.roles).toBeUndefined();
    expect(user?.permissions).toBeUndefined();
  });
});
