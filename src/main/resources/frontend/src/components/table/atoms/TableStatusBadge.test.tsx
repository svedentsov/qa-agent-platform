import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { TableStatusBadge } from './TableStatusBadge';

afterEach(cleanup);

describe('TableStatusBadge', () => {
  it('exposes the shared table status contract and semantic tone', () => {
    render(<TableStatusBadge tone="success">Готово</TableStatusBadge>);

    const badge = screen.getByText('Готово');
    expect(badge.getAttribute('data-table-status-badge')).toBe('true');
    expect(badge.getAttribute('data-tone')).toBe('success');
    expect(badge.className).toMatch(/statusBadge/);
  });
});
