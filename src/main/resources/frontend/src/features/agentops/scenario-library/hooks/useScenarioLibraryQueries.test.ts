import { describe, expect, it } from 'vitest';
import { scenarioLibraryQueryKey } from './useScenarioLibraryQueries';

describe('scenarioLibraryQueryKey', () => {
  it('includes domain as a primitive cache-key segment', () => {
    const baseKey = scenarioLibraryQueryKey({ sort: 'score', direction: 'desc' });
    const domainKey = scenarioLibraryQueryKey({ domain: 'security', sort: 'score', direction: 'desc' });

    expect(domainKey).not.toEqual(baseKey);
    expect(domainKey).toContain('security');
  });
});
