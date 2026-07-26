import { describe, expect, it } from 'vitest';
import { PIPELINE_COLUMNS } from './PipelinesPage';

describe('PipelinesPage table configuration', () => {
  it('keeps row actions outside the visible table columns', () => {
    const configurableColumns = PIPELINE_COLUMNS.filter(column => column.key !== 'checkbox');

    expect(PIPELINE_COLUMNS.some(column => column.key === 'actions')).toBe(false);
    expect(configurableColumns).toHaveLength(4);
    expect(configurableColumns.filter(column => column.visible)).toHaveLength(3);
  });
});
