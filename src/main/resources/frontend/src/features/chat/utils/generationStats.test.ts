import { describe, expect, it } from 'vitest';
import {
  formatGenerationDuration,
  formatTokenSpeed,
  formatTokenTotal,
  normalizeGenerationStats,
  summarizeGenerationStats,
} from './generationStats';

describe('generationStats utils', () => {
  it('treats fast-route zero tokens and zero speed as not applicable while keeping duration', () => {
    expect(normalizeGenerationStats({
      model: ' fast-indexed-extractive ',
      totalTokens: 0,
      durationMs: 8,
      tokensPerSecond: 0,
    })).toEqual({
      model: 'fast-indexed-extractive',
      totalTokens: null,
      durationMs: 8,
      tokensPerSecond: null,
      tokenMetricsApplicable: false,
    });
  });

  it('drops zero duration to avoid visible 0 ms metrics', () => {
    expect(normalizeGenerationStats({
      model: 'fast-indexed-extractive',
      totalTokens: 0,
      durationMs: 0,
      tokensPerSecond: 0,
    })).toEqual({
      model: 'fast-indexed-extractive',
      totalTokens: null,
      durationMs: null,
      tokensPerSecond: null,
      tokenMetricsApplicable: false,
    });
  });

  it('summarizes fast duration without diluting token speed', () => {
    const summary = summarizeGenerationStats([
      { model: 'fast-indexed-extractive', totalTokens: 0, durationMs: 8, tokensPerSecond: 0, tokenMetricsApplicable: false },
      { model: 'llama3.2', totalTokens: 100, durationMs: 1000, tokensPerSecond: 100, tokenMetricsApplicable: true },
    ]);

    expect(summary).toEqual({
      totalTokens: 100,
      totalDurationMs: 1008,
      latestModel: 'llama3.2',
      responseCount: 2,
      tokensPerSecond: 100,
    });
  });

  it('formats only meaningful metric values', () => {
    expect(formatTokenTotal(0)).toBeNull();
    expect(formatTokenTotal(128)).toBe('128 токенов');
    expect(formatGenerationDuration(0)).toBeNull();
    expect(formatGenerationDuration(8)).toBe('8 ms');
    expect(formatTokenSpeed(0)).toBeNull();
    expect(formatTokenSpeed(64)).toBe('64,00 ток/с');
  });
});
