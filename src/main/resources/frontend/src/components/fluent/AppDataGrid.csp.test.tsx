import { render } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AppDataGrid } from './AppDataGrid';
import { FluentThemeProvider } from './FluentThemeProvider';
import styles from './AppFluent.module.css';

describe('AppDataGrid CSP contract', () => {
  it('uses CSSOM classes for column sizing instead of inline cell widths', () => {
    const { container } = render(
      <FluentThemeProvider>
        <AppDataGrid
          ariaLabel="CSP grid"
          items={[{ id: 'row-1', name: 'Первая строка' }]}
          getRowId={(item) => item.id}
          columns={[
            {
              columnId: 'name',
              label: 'Название',
              minWidth: 120,
              idealWidth: 180,
              renderCell: (item) => item.name,
            },
          ]}
        />
      </FluentThemeProvider>,
    );

    expect(container.querySelector('[style]')).toBeNull();
    const headerCell = container.querySelector('[role="columnheader"]');
    expect(headerCell?.className).toContain('qa-csp-ds-');
    expect(getComputedStyle(headerCell!).width).toBe('180px');
  });

  it('can distribute spare row width proportionally without inline styles', () => {
    const { container } = render(
      <FluentThemeProvider>
        <AppDataGrid
          ariaLabel="Stretch grid"
          items={[{ id: 'row-1', name: 'Первая строка', status: 'Активна' }]}
          getRowId={(item) => item.id}
          fillAvailableWidth
          columns={[
            {
              columnId: 'name',
              label: 'Название',
              minWidth: 180,
              renderCell: (item) => item.name,
            },
            {
              columnId: 'status',
              label: 'Статус',
              minWidth: 120,
              renderCell: (item) => item.status,
            },
          ]}
        />
      </FluentThemeProvider>,
    );

    expect(container.querySelector('[style]')).toBeNull();
    const grid = container.querySelector<HTMLElement>('[role="grid"]');
    const headerRow = container.querySelector<HTMLElement>('[role="row"]');
    const headerCells = container.querySelectorAll<HTMLElement>('[role="columnheader"]');
    expect(getComputedStyle(grid!).getPropertyValue('--app-data-grid-column-template')).toBe('180fr 120fr');
    expect(headerRow?.classList.contains(styles.dataGridFillWidthRow)).toBe(true);
    expect(headerCells[0].classList.contains(styles.dataGridFillWidthCell)).toBe(true);
    expect(headerCells[1].classList.contains(styles.dataGridFillWidthCell)).toBe(true);
  });
});
