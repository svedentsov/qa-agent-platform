import { render } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AppDataGrid } from './AppDataGrid';
import { FluentThemeProvider } from './FluentThemeProvider';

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
});
