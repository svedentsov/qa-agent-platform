import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { PageState, type PageStateKind } from './PageState';

describe('PageState', () => {
  it.each<[PageStateKind, 'status' | 'alert', string]>([
    ['loading', 'status', 'Загружаем данные…'],
    ['empty', 'status', 'Данных пока нет'],
    ['error', 'alert', 'Не удалось загрузить данные'],
    ['denied', 'status', 'Нет доступа'],
  ])('renders the %s state with an accessible default message', (kind, role, title) => {
    const { container } = render(<PageState kind={kind} />);

    const state = screen.getByRole(role, { name: title });
    expect(state.getAttribute('data-kind')).toBe(kind);
    expect(state.getAttribute('aria-live')).toBe(kind === 'error' ? 'assertive' : 'polite');
    expect(state.getAttribute('aria-busy')).toBe(kind === 'loading' ? 'true' : null);
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('uses a local CSP-safe loader and ignores actions while loading', () => {
    render(
      <PageState
        kind="loading"
        onRetry={vi.fn()}
        primaryAction={{ label: 'Создать', onClick: vi.fn() }}
      />,
    );

    expect(document.querySelector('[data-page-state-loader]')).toBeTruthy();
    expect(screen.queryByRole('group', { name: 'Действия состояния страницы' })).toBeNull();
  });

  it('renders retry and primary actions and forwards their states', () => {
    const onRetry = vi.fn();
    const onPrimary = vi.fn();
    render(
      <PageState
        kind="error"
        title="Сервис временно недоступен"
        onRetry={onRetry}
        retryLabel="Повторить запрос"
        primaryAction={{
          label: 'Открыть журнал',
          ariaLabel: 'Открыть журнал ошибок',
          onClick: onPrimary,
        }}
      />,
    );

    const group = screen.getByRole('group', { name: 'Действия состояния страницы' });
    const primary = screen.getByRole('button', { name: 'Открыть журнал ошибок' });
    const retry = screen.getByRole('button', { name: 'Повторить запрос' });
    expect(group.contains(primary)).toBe(true);
    expect(group.contains(retry)).toBe(true);

    fireEvent.click(primary);
    fireEvent.click(retry);
    expect(onPrimary).toHaveBeenCalledTimes(1);
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it('supports compact layout and long internationalized descriptions', () => {
    const description = 'У вас нет разрешения просматривать результаты этой проверки. Обратитесь к администратору проекта и укажите идентификатор запуска QA-2026-08-23. 追加のアクセス権が必要です。';
    render(
      <PageState
        kind="denied"
        variant="compact"
        title="Доступ ограничен политикой проекта"
        description={description}
      />,
    );

    const state = screen.getByRole('status', { name: 'Доступ ограничен политикой проекта' });
    expect(state.getAttribute('data-variant')).toBe('compact');
    expect(state.getAttribute('aria-describedby')).toBe(screen.getByText(description).id);
  });
});
