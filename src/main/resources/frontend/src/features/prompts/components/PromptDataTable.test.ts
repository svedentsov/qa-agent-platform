import { describe, expect, it } from 'vitest';
import { PROMPT_COLUMNS } from './PromptDataTable';

describe('PromptDataTable configuration', () => {
  it('keeps prompt actions outside the visible table columns', () => {
    const configurableColumns = PROMPT_COLUMNS.filter(column => column.key !== 'checkbox');

    expect(PROMPT_COLUMNS.some(column => column.key === 'actions')).toBe(false);
    expect(configurableColumns).toHaveLength(6);
    expect(configurableColumns.filter(column => column.visible)).toHaveLength(5);
  });
});
