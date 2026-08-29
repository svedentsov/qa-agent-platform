import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { TableStatusBadge } from './TableStatusBadge';

afterEach(cleanup);

describe('TableStatusBadge', () => {
  it('exposes the shared table status contract and semantic tone', () => {
    render(<TableStatusBadge tone="success">Готово</TableStatusBadge>);

    const label = screen.getByText('Готово');
    const badge = label.closest(
      '[data-table-status-badge="true"]',
    ) as HTMLElement;
    expect(badge).toBeTruthy();
    expect(badge.getAttribute('data-ui-badge')).toBe('true');
    expect(badge.getAttribute('data-table-status-badge')).toBe('true');
    expect(badge.getAttribute('data-tone')).toBe('success');
    expect(badge.getAttribute('data-variant')).toBe('success');
    expect(badge.className).toMatch(/statusBadge/);
    expect(label.className).toMatch(/statusBadgeLabel/);
  });
});
