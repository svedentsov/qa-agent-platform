import { describe, expect, it } from 'vitest';
import {
  DEFAULT_LAYOUT_CONFIG,
  moveLayoutWidget,
  normalizeLayoutConfig,
  toggleLayoutWidgetVisibility,
} from './layout';

describe('layout utils', () => {
  it('normalizes invalid layout config to defaults', () => {
    const normalized = normalizeLayoutConfig({
      mainSectionOrder: ['kpi', 'trends'],
      hiddenSections: ['runs', 'unknown'],
      showSidebar: 'yes',
    } as unknown as Record<string, unknown>);

    expect(normalized.mainSectionOrder).toEqual(DEFAULT_LAYOUT_CONFIG.mainSectionOrder);
    expect(normalized.hiddenSections).toEqual(['runs']);
    expect(normalized.showSidebar).toBe(true);
  });

  it('moves widget down in order', () => {
    const moved = moveLayoutWidget(DEFAULT_LAYOUT_CONFIG, 'kpi', 'down');
    expect(moved.mainSectionOrder).toEqual(['trends', 'kpi', 'groupsModels', 'runs']);
  });

  it('keeps layout unchanged for invalid movement', () => {
    const moved = moveLayoutWidget(DEFAULT_LAYOUT_CONFIG, 'kpi', 'up');
    expect(moved).toEqual(DEFAULT_LAYOUT_CONFIG);
  });

  it('toggles widget visibility', () => {
    const hidden = toggleLayoutWidgetVisibility(DEFAULT_LAYOUT_CONFIG, 'runs');
    expect(hidden.hiddenSections).toContain('runs');

    const shown = toggleLayoutWidgetVisibility(hidden, 'runs');
    expect(shown.hiddenSections).not.toContain('runs');
  });
});
