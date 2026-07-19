import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { authApi, AuthApiError } from './authApi';

const json = (body: unknown, status = 200, headers?: HeadersInit) => new Response(JSON.stringify(body), {
  status,
  headers: { 'Content-Type': 'application/json', ...headers },
});

describe('authApi', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=csrf-test-token; path=/';
  });

  afterEach(() => {
    vi.restoreAllMocks();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/';
  });

  it('posts JSON credentials and unwraps the server session envelope', async () => {
    const request = vi.spyOn(window, 'fetch').mockResolvedValue(json({
      user: { userId: '42', username: 'qa@example.test', displayName: 'QA' },
    }));

    await expect(authApi.login({ username: 'qa@example.test', password: 'secret' })).resolves.toMatchObject({
      userId: '42',
      username: 'qa@example.test',
    });

    expect(request).toHaveBeenCalledWith('/api/v1/auth/login', expect.objectContaining({
      method: 'POST',
      credentials: 'same-origin',
      cache: 'no-store',
      body: JSON.stringify({ username: 'qa@example.test', password: 'secret' }),
    }));
  });

  it('accepts a direct profile response from /me', async () => {
    vi.spyOn(window, 'fetch').mockResolvedValue(json({ userId: '42', username: 'qa@example.test' }));

    await expect(authApi.me()).resolves.toMatchObject({ userId: '42' });
  });

  it('updates only the self-service display name and unwraps the refreshed session', async () => {
    const request = vi.spyOn(window, 'fetch').mockResolvedValue(json({
      user: { userId: '42', username: 'qa@example.test', displayName: 'QA Updated' },
    }));

    await expect(authApi.updateProfile({ displayName: 'QA Updated' })).resolves.toMatchObject({
      userId: '42',
      displayName: 'QA Updated',
    });

    expect(request).toHaveBeenCalledWith('/api/v1/users/me', expect.objectContaining({
      method: 'PATCH',
      body: JSON.stringify({ displayName: 'QA Updated' }),
    }));
  });

  it('preserves safe rate-limit metadata', async () => {
    vi.spyOn(window, 'fetch').mockResolvedValue(json({
      code: 'TOO_MANY_ATTEMPTS',
      message: 'Wait',
      retryAfterSeconds: 12,
    }, 429));

    const error = await authApi.login({ username: 'qa', password: 'bad' }).then(() => null, (reason) => reason);

    expect(error).toBeInstanceOf(AuthApiError);
    expect(error).toMatchObject({ status: 429, code: 'TOO_MANY_ATTEMPTS', retryAfterSeconds: 12 });
  });

  it('performs one /me bootstrap retry instead of sending a mutation without CSRF', async () => {
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/';
    const request = vi.spyOn(window, 'fetch').mockResolvedValue(json({ code: 'UNAUTHORIZED' }, 401));

    const error = await authApi.login({ username: 'qa', password: 'secret' }).then(() => null, (reason) => reason);

    expect(request).toHaveBeenCalledTimes(1);
    expect(request.mock.calls[0][0]).toBe('/api/v1/auth/me');
    expect(error).toMatchObject({ code: 'CSRF_UNAVAILABLE' });
  });
});
