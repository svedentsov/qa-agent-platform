import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import React, { useState } from 'react';
import { afterEach, describe, expect, it } from 'vitest';
import { TableStatusFilterTabs } from './TableStatusFilterTabs';

afterEach(cleanup);

describe('TableStatusFilterTabs', () => {
  it('renders one subdued, accessible and controlled status selector', () => {
    const Harness = () => {
      const [value, setValue] = useState('all');
      return (
        <TableStatusFilterTabs
          ariaLabel="Фильтр результатов"
          options={[
            { id: 'all', label: 'Все', count: 12 },
            { id: 'attention', label: 'Требуют внимания', count: 3 },
            { id: 'empty', label: 'Без решения', count: 0 },
          ]}
          value={value}
          onChange={setValue}
        />
      );
    };

    render(<Harness />);

    const tablist = screen.getByRole('tablist', { name: 'Фильтр результатов' });
    const root = tablist.closest('[data-table-status-filter="true"]');
    expect(root).not.toBeNull();
    expect(root?.getAttribute('data-emphasis')).toBe('subtle');
    expect(root?.getAttribute('data-scroll-indicator-wrapper')).toBe('true');
    expect(tablist.closest('[data-toggle-group-nav="true"]')).not.toBeNull();
    expect(root?.querySelector(
      '[data-toggle-group-nav-scroller="true"] > div > [aria-hidden="true"]',
    )).not.toBeNull();
    expect(within(tablist).getByText('0').getAttribute('data-count-positive'))
      .toBe('false');

    const attention = within(tablist).getByRole('tab', {
      name: 'Требуют внимания 3',
    });
    expect(attention.getAttribute('data-button-height')).toBe('auto');
    fireEvent.click(attention);
    expect(attention.getAttribute('aria-selected')).toBe('true');
    expect(within(tablist).getByRole('tab', { name: 'Все 12' })
      .getAttribute('aria-selected')).toBe('false');

    fireEvent.keyDown(attention, { key: 'End' });
    expect(within(tablist).getByRole('tab', { name: 'Без решения 0' })
      .getAttribute('aria-selected')).toBe('true');
  });
});
