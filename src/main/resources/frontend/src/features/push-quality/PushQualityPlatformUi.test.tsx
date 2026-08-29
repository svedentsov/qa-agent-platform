import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import {
  PushPageState,
  PushStatusBadge,
} from './PushQualityPlatformUi';

afterEach(cleanup);

describe('PushQualityPlatformUi extraction contracts', () => {
  it('keeps contextual layout hooks on the shared status badge', () => {
    render(
      <PushStatusBadge className="context-badge" tone="success">
        Готово
      </PushStatusBadge>,
    );

    const badge = screen.getByText('Готово');
    expect(badge.classList.contains('context-badge')).toBe(true);
    expect(badge.getAttribute('data-app-status-badge')).toBe('true');
    expect(badge.getAttribute('data-tone')).toBe('success');
  });

  it('forwards compact density to the shared page-state component', () => {
    render(
      <PushPageState
        kind="empty"
        title="Пока пусто"
        description="Добавьте первый объект."
        variant="compact"
      />,
    );

    const state = screen.getByRole('status');
    expect(state.getAttribute('data-kind')).toBe('empty');
    expect(state.getAttribute('data-variant')).toBe('compact');
  });
});
