import { afterEach, describe, expect, it, vi } from 'vitest';
import { savePushDownload } from './pushQualityDownloads';
import {
  formatPushClockDuration,
  formatPushDateTime,
  formatPushDuration,
  formatPushReliability,
} from './pushQualityFormatting';

afterEach(() => {
  vi.restoreAllMocks();
});

describe('push quality formatting utilities', () => {
  it('keeps invalid timestamps explicit and formats bounded values', () => {
    expect(formatPushDateTime(null)).toBe('—');
    expect(formatPushDateTime('not-a-date')).toBe('not-a-date');
    expect(formatPushDuration(0)).toBe('—');
    expect(formatPushDuration(1_500)).toBe('1.5 сек');
    expect(formatPushDuration(61_000)).toBe('1 мин 1 сек');
    expect(formatPushClockDuration(0)).toBe('00:00:00');
    expect(formatPushClockDuration(80_000)).toBe('00:01:20');
    expect(formatPushClockDuration(503_000)).toBe('00:08:23');
    expect(formatPushClockDuration(4_986_000)).toBe('01:23:06');
    expect(formatPushReliability(null)).toBe('число недоступно');
    expect(formatPushReliability(0.875)).toBe('87.5%');
  });
});

describe('savePushDownload', () => {
  it('uses a hidden anchor and always releases the object URL', () => {
    const originalCreateObjectURL = URL.createObjectURL;
    const originalRevokeObjectURL = URL.revokeObjectURL;
    const createObjectURL = vi.fn(() => 'blob:push-download');
    const revokeObjectURL = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', {
      configurable: true,
      value: createObjectURL,
    });
    Object.defineProperty(URL, 'revokeObjectURL', {
      configurable: true,
      value: revokeObjectURL,
    });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(() => undefined);

    try {
      savePushDownload(new Blob(['payload']), 'report.csv');

      expect(createObjectURL).toHaveBeenCalledTimes(1);
      expect(click).toHaveBeenCalledTimes(1);
      expect(revokeObjectURL).toHaveBeenCalledWith('blob:push-download');
      expect(document.querySelector('a[download="report.csv"]')).toBeNull();
    } finally {
      if (originalCreateObjectURL) {
        Object.defineProperty(URL, 'createObjectURL', {
          configurable: true,
          value: originalCreateObjectURL,
        });
      } else {
        Reflect.deleteProperty(URL, 'createObjectURL');
      }
      if (originalRevokeObjectURL) {
        Object.defineProperty(URL, 'revokeObjectURL', {
          configurable: true,
          value: originalRevokeObjectURL,
        });
      } else {
        Reflect.deleteProperty(URL, 'revokeObjectURL');
      }
    }
  });
});
