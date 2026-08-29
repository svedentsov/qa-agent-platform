import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { TestCaseStatus } from '../types';
import { StatusBadge } from './StatusBadge';

afterEach(cleanup);

describe('TMS StatusBadge', () => {
  it('uses the shared table status presentation', () => {
    render(<StatusBadge status={TestCaseStatus.ACTIVE} />);

    const badge = screen.getByText('Активен').closest(
      '[data-table-status-badge="true"]',
    );
    expect(badge).not.toBeNull();
    expect(badge.getAttribute('data-table-status-badge')).toBe('true');
    expect(badge.getAttribute('data-tone')).toBe('success');
  });
});
