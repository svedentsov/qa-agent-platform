import { beforeEach, describe, expect, it } from 'vitest';
import { createLoginPath, safeReturnTo } from './authNavigation';

describe('auth navigation', () => {
  beforeEach(() => window.history.replaceState({}, '', '/login'));

  it('accepts a same-origin relative deep link', () => {
    expect(safeReturnTo('?returnTo=%2Fchat%3FsessionId%3D42')).toBe('/chat?sessionId=42');
  });

  it.each([
    'https://evil.example/steal',
    '//evil.example/steal',
    '/\\evil.example/steal',
    '/login?returnTo=/chat',
  ])('rejects an unsafe returnTo value: %s', (candidate) => {
    expect(safeReturnTo(`?returnTo=${encodeURIComponent(candidate)}`)).toBe('/welcome');
  });

  it('creates a login URL containing only an encoded internal return path', () => {
    expect(createLoginPath('/tms', '?project=one', 'session-expired')).toBe(
      '/login?returnTo=%2Ftms%3Fproject%3Done&reason=session-expired',
    );
  });
});
