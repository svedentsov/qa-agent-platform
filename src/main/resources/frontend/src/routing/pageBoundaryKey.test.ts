import { describe, expect, it } from 'vitest';
import { getPageBoundaryKey } from './pageBoundaryKey';

describe('getPageBoundaryKey', () => {
  it('keeps one mounted boundary across Push Quality pages and query changes', () => {
    expect(getPageBoundaryKey(
      '/ai-agent-testing/push-quality/dictionaries',
      '?projectId=project-1',
      true,
    )).toBe('/ai-agent-testing/push-quality');
    expect(getPageBoundaryKey(
      '/ai-agent-testing/push-quality/evaluators',
      '?projectId=project-2',
      true,
    )).toBe('/ai-agent-testing/push-quality');
  });

  it('preserves the existing reset keys outside Push Quality', () => {
    expect(getPageBoundaryKey('/ai-agent-testing/scenarios', '?view=grid', true))
      .toBe('/ai-agent-testing/scenarios');
    expect(getPageBoundaryKey('/knowledge', '?page=2', false))
      .toBe('/knowledge?page=2');
  });
});
