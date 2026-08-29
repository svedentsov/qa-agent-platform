import { describe, expect, it } from 'vitest';

import {
  TABLE_RUN_COUNT_COLUMN_PRESET,
  TABLE_RUN_COUNT_COLUMN_WIDTH_PX,
  TABLE_WEIGHT_COLUMN_PRESET,
  TABLE_WEIGHT_COLUMN_WIDTH_PX,
} from './types';

describe('shared compact table column presets', () => {
  it('keeps weight columns at the measured 72px default', () => {
    expect(TABLE_WEIGHT_COLUMN_WIDTH_PX).toBe(72);
    expect(TABLE_WEIGHT_COLUMN_PRESET).toEqual({
      width: '72px',
      stretch: false,
      autoFitWidth: 72,
    });
  });

  it('keeps run-count columns at the measured 80px default', () => {
    expect(TABLE_RUN_COUNT_COLUMN_WIDTH_PX).toBe(80);
    expect(TABLE_RUN_COUNT_COLUMN_PRESET).toEqual({
      width: '80px',
      stretch: false,
      autoFitWidth: 80,
    });
  });
});
