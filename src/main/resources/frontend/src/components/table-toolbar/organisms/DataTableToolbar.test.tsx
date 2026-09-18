import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DataTableToolbar } from './DataTableToolbar';

const globalTableStyles = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');
const toolbarStyles = readFileSync(
  join(
    process.cwd(),
    'src/components/table-toolbar/organisms/DataTableToolbar.module.css',
  ),
  'utf8',
);

describe('DataTableToolbar', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('owns the table layout and multiple grouping toggles', () => {
    const onEvaluatorGroupingChange = vi.fn();
    const onRowGroupingChange = vi.fn();
    const { container } = render(
      <DataTableToolbar
        layout="table"
        left={<span data-testid="search">Поиск</span>}
        filtering={<span data-testid="filters">Фильтры</span>}
        sorting={<span data-testid="sorting">Сортировка</span>}
        right={<span data-testid="actions">Действия</span>}
        grouping={[
          {
            enabled: true,
            onChange: onEvaluatorGroupingChange,
            iconOnly: true,
            icon: 'tree',
            label: 'Группировка по проверке',
          },
          {
            enabled: false,
            onChange: onRowGroupingChange,
            iconOnly: true,
            icon: 'rows',
            label: 'Группировка по строкам',
          },
        ]}
      />,
    );

    const toolbar = container.querySelector<HTMLElement>(
      '[data-table-toolbar-layout="table"]',
    );
    expect(toolbar).toBeTruthy();
    expect(toolbar?.getAttribute('data-table-toolbar')).toBe('true');
    const primaryControls = toolbar?.querySelector(
      '[data-table-toolbar-primary-controls="true"]',
    );
    const trailingActions = toolbar?.querySelector(
      '[data-table-toolbar-actions="true"]',
    );
    const filterRegion = toolbar?.querySelector(
      '[data-table-toolbar-filter-region="true"]',
    );
    expect(primaryControls?.contains(screen.getByTestId('search'))).toBe(true);
    expect(primaryControls?.contains(screen.getByTestId('filters'))).toBe(true);
    expect(filterRegion?.contains(screen.getByTestId('filters'))).toBe(true);
    expect(filterRegion?.querySelector('[data-toggle-group-nav="true"]'))
      .not.toBeNull();
    expect(filterRegion?.querySelector('[data-toggle-group-nav-scroller="true"]'))
      .not.toBeNull();
    expect(primaryControls?.contains(screen.getByTestId('sorting'))).toBe(false);
    expect(trailingActions?.contains(screen.getByTestId('sorting'))).toBe(true);
    expect(trailingActions?.contains(screen.getByTestId('actions'))).toBe(true);
    expect(screen.getByTestId('sorting').compareDocumentPosition(
      screen.getByTestId('actions'),
    ) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const evaluatorGrouping = screen.getByRole('button', {
      name: 'Группировка по проверке: включена',
    });
    const rowGrouping = screen.getByRole('button', {
      name: 'Группировка по строкам: выключена',
    });
    expect(trailingActions?.contains(evaluatorGrouping)).toBe(true);
    expect(trailingActions?.contains(rowGrouping)).toBe(true);
    expect(evaluatorGrouping.getAttribute('aria-pressed')).toBe('true');
    expect(rowGrouping.getAttribute('aria-pressed')).toBe('false');
    const evaluatorIcon = evaluatorGrouping.querySelector('svg');
    const rowIcon = rowGrouping.querySelector('svg');
    expect(evaluatorIcon).toBeTruthy();
    expect(rowIcon).toBeTruthy();
    expect(rowIcon?.innerHTML).not.toBe(evaluatorIcon?.innerHTML);

    fireEvent.click(evaluatorGrouping);
    fireEvent.click(rowGrouping);

    expect(onEvaluatorGroupingChange).toHaveBeenCalledWith(false);
    expect(onRowGroupingChange).toHaveBeenCalledWith(true);
  });

  it('uses the global 8px toolbar-to-table spacing contract', () => {
    expect(globalTableStyles).toContain('--data-table-toolbar-table-gap: 8px');
    expect(globalTableStyles).toContain(
      '--data-table-block-gap: var(--data-table-toolbar-table-gap);',
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-section="true"\]\.table-section-shell\s*\{[^}]*gap:\s*var\(--data-table-toolbar-table-gap,\s*8px\);/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-section="true"\]\.table-section-shell\s+\.data-table-frame\s*\{[^}]*margin-block:\s*0;/s,
    );
  });

  it('lets primary controls claim the inline space left by trailing actions', () => {
    expect(toolbarStyles).toMatch(
      /\.left\s*\{[^}]*min-width:\s*0;[^}]*flex:\s*1 1 auto;/s,
    );
  });

  it('keeps the table toolbar on one row and clips the shrinking primary group', () => {
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\]\s*\{[^}]*width:\s*calc\([\s\S]*?data-table-toolbar-inline-gutter[\s\S]*?\);[^}]*flex-flow:\s*row nowrap;[^}]*overflow:\s*hidden;/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\]\s*\{[^}]*margin-inline:\s*var\(--data-table-toolbar-inline-gutter,\s*0px\);[^}]*margin-block:\s*0;/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-toolbar-primary-controls="true"\]\s*\{[^}]*min-width:\s*0;[^}]*flex:\s*1 1 auto;[^}]*flex-wrap:\s*nowrap;[^}]*overflow:\s*hidden;/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-toolbar-actions="true"\]\s*\{[^}]*flex:\s*0 0 auto;[^}]*flex-wrap:\s*nowrap;/s,
    );
  });

  it('keeps table filter labels intrinsic while the primary group clips overflow', () => {
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-toolbar-filter-region="true"\][\s\S]*?\[data-toggle-group-nav-content="true"\]\s*>\s*\*:not\(\[data-table-status-filter="true"\]\)\s*\{[^}]*flex:\s*0 0 auto;[^}]*max-width:\s*none;/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-toolbar-primary-controls="true"\][\s\S]*?>\s*\[data-table-filter-control="true"\]\s*\{[^}]*flex:\s*0 0 auto;[^}]*max-width:\s*none;/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-filter-trigger="true"\]\s*\{[^}]*flex:\s*0 0 auto;[^}]*max-width:\s*none;/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-filter-trigger="true"\]\s*>\s*span\s*\{[^}]*overflow:\s*visible;[^}]*text-overflow:\s*clip;/s,
    );
  });

  it('reserves count-badge clearance inside the horizontally scrolling filter rail', () => {
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-toolbar-filter-region="true"\]\s*>\s*\[data-toggle-group-nav="true"\]\s*\{[^}]*height:\s*40px;[^}]*min-height:\s*40px;/s,
    );
    expect(globalTableStyles).toMatch(
      /\[data-toggle-group-nav="true"\]\s*>\s*\[data-toggle-group-nav-scroller="true"\]\s*\{[^}]*display:\s*flex;[^}]*height:\s*40px;[^}]*min-height:\s*40px;[^}]*align-items:\s*center;/s,
    );
    expect(globalTableStyles).toMatch(
      /\[data-toggle-group-nav-content="true"\]\s*\{[^}]*padding-inline-end:\s*4px;/s,
    );
  });

  it('owns the active filter underlay in the global table toolbar contract', () => {
    expect(globalTableStyles).toContain('--data-table-filter-underlay-shadow:');
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-status-filter="true"\][\s\S]*?\[data-toggle-group-nav-scroller="true"\][\s\S]*?>\s*div\s*>\s*\[aria-hidden="true"\]\s*\{[^}]*z-index:\s*1;[^}]*background:\s*hsl\(var\(--background\)\);[^}]*box-shadow:\s*var\(--data-table-filter-underlay-shadow\);/s,
    );
    expect(globalTableStyles).toMatch(
      /body\s+\[data-table-filter-trigger="true"\]:is\([\s\S]*?\[aria-pressed="true"\],[\s\S]*?\[aria-expanded="true"\][\s\S]*?\)\s*\{[^}]*z-index:\s*1;[^}]*background:\s*hsl\(var\(--background\)\);[^}]*box-shadow:\s*var\(--data-table-filter-underlay-shadow\);/s,
    );
  });

  it('uses the global inset press contract without moving toolbar buttons', () => {
    expect(globalTableStyles).toContain(
      '--control-inset-shadow:',
    );
    expect(globalTableStyles).toContain(
      "[data-table-toolbar-button='true']",
    );
    expect(globalTableStyles).toContain(
      'box-shadow: var(--control-inset-shadow);',
    );
    expect(globalTableStyles).toMatch(
      /\[data-table-toolbar-button='true'\][^{]*:active\s*\{/s,
    );
    expect(globalTableStyles).not.toMatch(
      /\[data-table-toolbar-button='true'\][^{]*\[aria-(?:pressed|selected|current)/s,
    );
    expect(globalTableStyles).toMatch(
      /\[data-table-toolbar-button='true'\][^{]*\{[^}]*transform:\s*none;/s,
    );
    expect(globalTableStyles).not.toMatch(
      /\[data-table-toolbar-button='true'\][^{]*\{[^}]*translateY/s,
    );
  });
});
