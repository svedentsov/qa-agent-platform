import { describe, expect, it } from 'vitest';
import {
  PUSH_QUALITY_ACTIVE_POLL_INTERVAL_MS,
  PUSH_QUALITY_HIDDEN_POLL_INTERVAL_MS,
  pushQualityPollInterval,
} from './pushQualityPolling';

describe('pushQualityPollInterval', () => {
  it('stops terminal polling and slows background polling', () => {
    expect(pushQualityPollInterval(false, 'visible')).toBe(false);
    expect(pushQualityPollInterval(true, 'visible'))
      .toBe(PUSH_QUALITY_ACTIVE_POLL_INTERVAL_MS);
    expect(pushQualityPollInterval(true, 'hidden'))
      .toBe(PUSH_QUALITY_HIDDEN_POLL_INTERVAL_MS);
  });
});
