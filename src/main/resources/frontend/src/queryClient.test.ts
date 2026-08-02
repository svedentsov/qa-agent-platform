import { describe, expect, it } from 'vitest';
import { createQueryClient, queryClient } from './queryClient';

describe('production QueryClient policy', () => {
  it('is shared by the singleton and test clients', () => {
    const singletonQueries = queryClient.getDefaultOptions().queries;
    const testQueries = createQueryClient().getDefaultOptions().queries;

    expect(testQueries?.staleTime).toBe(1_000 * 60 * 5);
    expect(testQueries?.gcTime).toBe(1_000 * 60 * 30);
    expect(testQueries?.refetchOnWindowFocus).toBe(false);
    expect(singletonQueries).toMatchObject({
      staleTime: testQueries?.staleTime,
      gcTime: testQueries?.gcTime,
      refetchOnWindowFocus: testQueries?.refetchOnWindowFocus,
    });

    const placeholder = testQueries?.placeholderData as
      | ((previousData: unknown) => unknown)
      | undefined;
    expect(placeholder?.({ projectId: 'project-a' })).toEqual({
      projectId: 'project-a',
    });
  });

  it('merges deterministic test overrides without dropping production defaults', () => {
    const client = createQueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    const defaults = client.getDefaultOptions();

    expect(defaults.queries).toMatchObject({
      retry: false,
      staleTime: 1_000 * 60 * 5,
      gcTime: 1_000 * 60 * 30,
      refetchOnWindowFocus: false,
    });
    expect(defaults.queries?.placeholderData).toBeTypeOf('function');
    expect(defaults.mutations?.retry).toBe(false);
  });
});
