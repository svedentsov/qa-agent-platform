import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { authApi, AuthApiError } from '../features/auth/authApi';
import { useUserStore } from './useUserStore';

const serverUser = {
  userId: 'user-42',
  username: 'qa.lead@example.test',
  displayName: 'QA Lead',
  roles: ['QA_LEAD'],
  permissions: ['AGENTOPS_VIEW'],
};

describe('useUserStore server session lifecycle', () => {
  beforeEach(() => {
    window.localStorage.clear();
    useUserStore.setState({
      user: null,
      status: 'unknown',
      authIssue: null,
      isAuthenticated: false,
    });
  });

  afterEach(() => vi.restoreAllMocks());

  it('does not create an administrator from localStorage', () => {
    window.localStorage.setItem('user.profile', JSON.stringify({
      id: '1',
      email: 'admin@example.test',
      roles: ['ADMIN'],
    }));

    const state = useUserStore.getState();

    expect(state.status).toBe('unknown');
    expect(state.user).toBeNull();
    expect(state.isAuthenticated).toBe(false);
  });

  it('bootstraps the profile and authorities from /auth/me', async () => {
    vi.spyOn(authApi, 'me').mockResolvedValue(serverUser);

    await expect(useUserStore.getState().bootstrap()).resolves.toMatchObject({ id: 'user-42' });

    expect(useUserStore.getState()).toMatchObject({
      status: 'authenticated',
      isAuthenticated: true,
      user: {
        id: 'user-42',
        name: 'QA Lead',
        roles: ['QA_LEAD'],
        permissions: ['AGENTOPS_VIEW'],
      },
    });
  });

  it('treats an anonymous /auth/me response as a normal anonymous state', async () => {
    vi.spyOn(authApi, 'me').mockRejectedValue(new AuthApiError('Unauthorized', 401, 'UNAUTHORIZED'));

    await expect(useUserStore.getState().bootstrap()).resolves.toBeNull();

    expect(useUserStore.getState()).toMatchObject({
      status: 'anonymous',
      authIssue: null,
      user: null,
      isAuthenticated: false,
    });
  });

  it('stores only the profile returned by login', async () => {
    vi.spyOn(authApi, 'login').mockResolvedValue(serverUser);

    await useUserStore.getState().login({ username: 'qa.lead@example.test', password: 'secret' });

    expect(authApi.login).toHaveBeenCalledWith({ username: 'qa.lead@example.test', password: 'secret' });
    expect(useUserStore.getState().user?.roles).toEqual(['QA_LEAD']);
    expect(window.localStorage.getItem('user.profile')).toBeNull();
  });

  it('does not let a stale bootstrap response restore an expired session', async () => {
    let resolveMe!: (value: typeof serverUser) => void;
    vi.spyOn(authApi, 'me').mockReturnValue(new Promise((resolve) => { resolveMe = resolve; }));

    const bootstrap = useUserStore.getState().bootstrap();
    useUserStore.getState().markAnonymous('session-expired');
    resolveMe(serverUser);
    await bootstrap;

    expect(useUserStore.getState()).toMatchObject({
      status: 'anonymous',
      authIssue: 'session-expired',
      user: null,
    });
  });

  it('marks every unconfirmed server logout as a logout failure', async () => {
    vi.spyOn(authApi, 'logout').mockRejectedValue(
      new AuthApiError('Server failed to invalidate session', 500, 'LOGOUT_FAILED'),
    );
    useUserStore.setState({
      user: { id: 'user-42', name: 'QA Lead', email: 'qa.lead@example.test', initials: 'QL' },
      status: 'authenticated',
      authIssue: null,
      isAuthenticated: true,
    });

    await expect(useUserStore.getState().logout()).rejects.toMatchObject({ status: 500 });

    expect(useUserStore.getState()).toMatchObject({
      status: 'anonymous',
      authIssue: 'logout-failed',
      user: null,
      isAuthenticated: false,
    });
  });
});
