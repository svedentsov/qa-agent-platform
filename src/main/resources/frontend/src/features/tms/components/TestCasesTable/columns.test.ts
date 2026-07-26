import { describe, expect, it } from 'vitest';
import { TEST_CASE_DEFAULT_COLUMNS } from './index';

describe('test-case table columns', () => {
  it('keeps row actions in the context menu instead of a dedicated column', () => {
    expect(TEST_CASE_DEFAULT_COLUMNS.some(column => column.key === 'actions')).toBe(false);
  });
});
