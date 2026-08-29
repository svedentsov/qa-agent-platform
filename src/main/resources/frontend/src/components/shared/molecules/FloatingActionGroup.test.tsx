import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';

import { FloatingActionGroup } from './FloatingActionGroup';

describe('FloatingActionGroup', () => {
  afterEach(cleanup);

  it('exposes one reusable floating action surface without replacing semantics', () => {
    render(
      <FloatingActionGroup aria-label="Действия" role="group">
        <button type="button">Открыть</button>
      </FloatingActionGroup>,
    );

    const group = screen.getByRole('group', { name: 'Действия' });
    expect(group.getAttribute('data-floating-action-group')).toBe('true');
    expect(screen.getByRole('button', { name: 'Открыть' })).toBeTruthy();
  });
});
