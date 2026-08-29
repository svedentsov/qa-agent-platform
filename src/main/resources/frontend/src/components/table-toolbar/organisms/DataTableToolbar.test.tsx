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
    expect(primaryControls?.contains(screen.getByTestId('search'))).toBe(true);
    expect(primaryControls?.contains(screen.getByTestId('filters'))).toBe(true);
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
      /\[data-table-section="true"\]\.table-section-shell\s*\{[^}]*gap:\s*var\(--data-table-toolbar-table-gap,\s*8px\);/s,
    );
    expect(globalTableStyles).toMatch(
      /\[data-table-section="true"\]\.table-section-shell\s+\.data-table-frame\s*\{[^}]*margin-block:\s*0;/s,
    );
  });

  it('lets primary controls claim the inline space left by trailing actions', () => {
    expect(toolbarStyles).toMatch(
      /\.left\s*\{[^}]*min-width:\s*0;[^}]*flex:\s*1 1 auto;/s,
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
