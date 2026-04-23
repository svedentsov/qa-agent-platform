import { describe, expect, it } from 'vitest';
import {
  formatCurrency,
  formatDateLabel,
  formatDateTime,
  formatDurationSec,
  formatNumber,
  formatPercent,
} from './formatters';

describe('formatters', () => {
  it('formats currency and numbers', () => {
    expect(formatCurrency(24678.42)).toBe('$24,678.42');
    expect(formatNumber(1234567.89)).toBe('1,234,567.89');
  });

  it('formats percent and duration', () => {
    expect(formatPercent(12.34)).toBe('+12.3%');
    expect(formatPercent(-8.7)).toBe('-8.7%');
    expect(formatDurationSec(2340)).toBe('2.34s');
  });

  it('formats date label and datetime in russian locale', () => {
    expect(formatDateLabel('2026-06-05T10:21:34')).toContain('июн');
    const formattedDateTime = formatDateTime('2026-06-05T10:21:34');
    expect(formattedDateTime).toContain('июн');
    expect(formattedDateTime).toContain('10:21:34');
  });

  it('returns fallback for invalid dates', () => {
    expect(formatDateLabel('not-a-date')).toBe('-');
    expect(formatDateTime('not-a-date')).toBe('-');
  });
});
