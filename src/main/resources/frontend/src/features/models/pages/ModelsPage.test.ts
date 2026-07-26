import { describe, expect, it } from 'vitest';
import { MODEL_COLUMNS } from './ModelsPage';

describe('ModelsPage table configuration', () => {
  it('keeps model actions out of the visible table columns', () => {
    const configurableColumns = MODEL_COLUMNS.filter(column => column.key !== 'checkbox');

    expect(MODEL_COLUMNS.some(column => column.key === 'actions')).toBe(false);
    expect(configurableColumns).toHaveLength(7);
    expect(configurableColumns.every(column => column.visible)).toBe(true);
  });
});
