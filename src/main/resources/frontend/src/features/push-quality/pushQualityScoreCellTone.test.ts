import { describe, expect, it } from 'vitest';
import { pushQualityScoreCellTone } from './pushQualityScoreCellTone';

describe('pushQualityScoreCellTone', () => {
  it.each([
    [null, 'missing'],
    [79.99, 'risk'],
    [80, 'watch'],
    [94.99, 'watch'],
    [95, 'good'],
    [98.99, 'good'],
    [99, 'excellent'],
    [100, 'excellent'],
  ] as const)('maps %s to %s', (score, expected) => {
    expect(pushQualityScoreCellTone(score)).toBe(expected);
  });
});
