import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { TableScoreBadge } from './TableScoreBadge';

afterEach(cleanup);

describe('TableScoreBadge', () => {
  it('exposes the shared score badge contract and semantic tone', () => {
    render(<TableScoreBadge tone="average">75.02</TableScoreBadge>);

    const badge = screen.getByText('75.02');
    expect(badge.getAttribute('data-table-score-badge')).toBe('true');
    expect(badge.getAttribute('data-tone')).toBe('average');
    expect(badge.className).toMatch(/scoreBadge/);
  });
});
