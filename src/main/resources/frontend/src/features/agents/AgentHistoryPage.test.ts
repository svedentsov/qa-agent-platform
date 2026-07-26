import { describe, expect, it } from 'vitest';
import { AGENT_HISTORY_COLUMNS } from './AgentHistoryPage';

describe('AgentHistoryPage table configuration', () => {
  it('keeps execution actions outside the visible table columns', () => {
    expect(AGENT_HISTORY_COLUMNS.some(column => column.key === 'actions')).toBe(false);
    expect(AGENT_HISTORY_COLUMNS).toHaveLength(6);
    expect(AGENT_HISTORY_COLUMNS.every(column => column.visible)).toBe(true);
  });
});
