import React from 'react';
import { cleanup, render } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { DateCell } from './DateCell';

describe('DateCell', () => {
  afterEach(cleanup);

  it('renders a timestamp as DD.MM.YYYY HH:MM:SS by default', () => {
    const date = new Date(2026, 7, 31, 15, 23, 11);
    const { container } = render(<DateCell date={date} />);
    const time = container.querySelector('time');

    expect(time).not.toBeNull();
    expect(time?.getAttribute('datetime')).toBe(date.toISOString());
    expect(time?.getAttribute('aria-label')).toBe('31.08.2026 15:23:11');
    expect(time?.textContent).toBe('31.08.2026 15:23:11');
  });

  it('can render a date without time when explicitly requested', () => {
    const date = new Date(2026, 7, 13, 15, 46, 7);
    const { container } = render(<DateCell date={date} includeTime={false} />);

    expect(container.querySelector('time')?.textContent).toBe('13.08.2026');
  });

  it('renders the configured placeholder for a missing value', () => {
    const { container } = render(
      <DateCell date={null} emptyValue="Нет данных" includeTime />,
    );

    expect(container.querySelector('time')).toBeNull();
    expect(container.textContent).toBe('Нет данных');
  });
});
