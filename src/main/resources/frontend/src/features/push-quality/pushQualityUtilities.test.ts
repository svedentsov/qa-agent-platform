import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  savePushDownload,
  startPushUrlDownload,
} from './pushQualityDownloads';
import {
  formatPushClockDuration,
  formatPushDateTime,
  formatPushDuration,
  formatPushReliability,
  formatPushScoreBadge,
  humanizePushEvaluatorReason,
  pushScoreTone,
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
    expect(formatPushScoreBadge(100)).toBe('100.0');
    expect(formatPushScoreBadge(2.1)).toBe('02.10');
    expect(formatPushScoreBadge(75.02)).toBe('75.02');
    expect(formatPushScoreBadge(null)).toBe('N/A');
    expect(pushScoreTone(93)).toBe('excellent');
    expect(pushScoreTone(84)).toBe('good');
    expect(pushScoreTone(74)).toBe('average');
    expect(pushScoreTone(64)).toBe('fair');
    expect(pushScoreTone(42)).toBe('poor');
    expect(humanizePushEvaluatorReason(
      'Длина описания 52 кодовых точек Юникода; оценка 0.875 '
      + 'по линейной шкале от 50 до 66.',
    )).toBe(
      'Описание содержит 52 символа — на 2 символа больше рекомендуемого '
      + 'предела 50 символов. Оценка плавно снижается до 0 при длине '
      + '66 символов; результат — 87,5 из 100.',
    );
    expect(humanizePushEvaluatorReason(
      'Длина описания 66 кодовых точек Юникода; оценка 0 '
      + 'по линейной шкале от 50 до 66.',
    )).toBe(
      'Описание содержит 66 символов — на 16 символов больше рекомендуемого '
      + 'предела 50 символов. При длине 66 символов и более оценка равна 0.',
    );
  });
});

describe('savePushDownload', () => {
  it('uses a hidden anchor and releases the object URL after the click', () => {
    vi.useFakeTimers();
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
      expect(revokeObjectURL).not.toHaveBeenCalled();
      vi.runAllTimers();
      expect(revokeObjectURL).toHaveBeenCalledWith('blob:push-download');
      expect(document.querySelector('a[download="report.csv"]')).toBeNull();
    } finally {
      vi.useRealTimers();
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

  it('starts a same-origin URL download during the initiating call', () => {
    let clickedAnchor: HTMLAnchorElement | null = null;
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(function captureAnchor(this: HTMLAnchorElement) {
        clickedAnchor = this;
      });

    try {
      startPushUrlDownload('/api/v1/push-evaluations/run-1/export?format=evaluator_results_csv');

      expect(click).toHaveBeenCalledTimes(1);
      expect(clickedAnchor?.getAttribute('href')).toBe(
        '/api/v1/push-evaluations/run-1/export?format=evaluator_results_csv',
      );
      expect(clickedAnchor?.getAttribute('download')).toBe('');
      expect(clickedAnchor?.isConnected).toBe(false);
    } finally {
      click.mockRestore();
    }
  });
});
