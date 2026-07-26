import { afterEach, describe, expect, it, vi } from 'vitest';
import { iamApi, IamApiError } from './iamApi';

describe('IAM API client', () => {
  afterEach(() => vi.restoreAllMocks());

  it('requests sensitive responses with no-store and no client identity claims', async () => {
    const fetchMock = vi.spyOn(window, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      user: { id: 'u1', username: 'new-user' },
      temporaryPassword: 'one-time-secret',
      expiresAt: '2030-01-01T00:00:00Z',
    }), { status: 201, headers: { 'Content-Type': 'application/json' } }));

    const result = await iamApi.createUser({ username: 'new-user', displayName: 'New User' });

    expect(result.temporaryPassword).toBe('one-time-secret');
    expect(fetchMock).toHaveBeenCalledWith('/api/v1/admin/users', expect.objectContaining({
      method: 'POST',
      cache: 'no-store',
      credentials: 'same-origin',
    }));
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(new Headers(init.headers).has('X-User-Name')).toBe(false);
    expect(window.localStorage.length).toBe(0);
  });

  it('preserves machine-readable conflict codes', async () => {
    vi.spyOn(window, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      code: 'IAM_VERSION_CONFLICT',
      message: 'Changed concurrently',
    }), { status: 409, headers: { 'Content-Type': 'application/json' } }));

    await expect(iamApi.getUser('u1')).rejects.toEqual(expect.objectContaining<IamApiError>({
      status: 409,
      code: 'IAM_VERSION_CONFLICT',
      message: 'Changed concurrently',
    }));
  });

  it('deletes a versioned user with an audit reason', async () => {
    const fetchMock = vi.spyOn(window, 'fetch').mockResolvedValue(
      new Response(null, { status: 204 }),
    );

    await expect(iamApi.deleteUser('user/42', {
      version: 7,
      reason: 'Уволен из компании',
    })).resolves.toBeUndefined();

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/admin/users/user%2F42',
      expect.objectContaining({
        method: 'DELETE',
        cache: 'no-store',
        credentials: 'same-origin',
        body: JSON.stringify({
          version: 7,
          reason: 'Уволен из компании',
        }),
      }),
    );
  });

  it('resets login protection without requesting throttle state or exposing a count', async () => {
    const fetchMock = vi.spyOn(window, 'fetch').mockResolvedValue(
      new Response(null, { status: 204 }),
    );

    await expect(iamApi.resetLoginThrottle(
      'demo-operator',
      'Подтверждено обращением SUP-42',
    )).resolves.toBeUndefined();

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/admin/login-throttle/reset',
      expect.objectContaining({
        method: 'POST',
        cache: 'no-store',
        credentials: 'same-origin',
        body: JSON.stringify({
          username: 'demo-operator',
          reason: 'Подтверждено обращением SUP-42',
        }),
      }),
    );
  });
});
