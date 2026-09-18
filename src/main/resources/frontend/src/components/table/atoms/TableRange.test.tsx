import { cleanup, render, screen } from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it } from 'vitest';
import { TableRange, formatTableRange } from './TableRange';

describe('TableRange', () => {
  afterEach(() => {
    cleanup();
  });

  it('renders a parameterized range with the shared table marker and label', () => {
    render(
      <TableRange
        from={1}
        to={10}
        total={63}
        label="Показано"
        data-testid="table-range"
      />,
    );

    const range = screen.getByTestId('table-range');
    expect(range.textContent).toBe('Показано 1-10 из 63');
    expect(range.getAttribute('data-table-range')).toBe('true');
    expect(range.className).toContain('tableRange');
  });

  it('renders an empty table as a stable zero range', () => {
    expect(formatTableRange({ from: 1, to: 10, total: 0 })).toBe('0 из 0');
    render(<TableRange from={1} to={10} total={0} />);
    expect(screen.getByText('0 из 0')).toBeTruthy();
  });
});
