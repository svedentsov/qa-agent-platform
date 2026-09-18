import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { FeedbackBanner, type FeedbackBannerTone } from './FeedbackBanner';

describe('FeedbackBanner', () => {
  it.each<[FeedbackBannerTone, 'status' | 'alert', string, string]>([
    ['info', 'status', 'polite', 'Информация'],
    ['success', 'status', 'polite', 'Успешно'],
    ['warning', 'status', 'polite', 'Предупреждение'],
    ['error', 'alert', 'assertive', 'Ошибка'],
  ])('renders %s through text, icon and correct live-region semantics', (
    tone,
    role,
    live,
    visibleTone,
  ) => {
    const { container } = render(
      <FeedbackBanner tone={tone} title="Состояние операции" body="Подробности сообщения" />,
    );

    const banner = screen.getByRole(role, { name: `${visibleTone}: Состояние операции` });
    expect(banner.getAttribute('data-tone')).toBe(tone);
    expect(banner.getAttribute('aria-live')).toBe(live);
    expect(screen.getByText(`${visibleTone}:`).hasAttribute('data-feedback-tone-label')).toBe(true);
    expect(screen.getByText('Подробности сообщения')).toBeTruthy();
    expect(container.querySelector('[style]')).toBeNull();
    expect(banner.firstElementChild?.contains(screen.getByText('Подробности сообщения'))).toBe(true);
    expect(banner.children[1]?.getAttribute('aria-hidden')).toBe('true');
  });

  it('keeps long Russian copy intact and groups responsive actions', () => {
    const body = 'Текущий снимок результатов остаётся доступным, но после его создания появились новые события. Обновите данные, когда закончите проверку открытой выдачи, чтобы не потерять контекст принятого решения.';
    render(
      <FeedbackBanner
        tone="warning"
        title="Снимок данных устарел"
        body={body}
        actions={<button type="button">Обновить снимок</button>}
      />,
    );

    expect(screen.getByText(body).textContent).toBe(body);
    expect(screen.getByRole('group', { name: 'Действия уведомления' }).contains(
      screen.getByRole('button', { name: 'Обновить снимок' }),
    )).toBe(true);
  });

  it('supports children as the body and exposes an accessible dismiss action', () => {
    const onDismiss = vi.fn();
    render(
      <FeedbackBanner title="Экспорт готов" onDismiss={onDismiss}>
        Файл можно скачать в течение суток.
      </FeedbackBanner>,
    );

    expect(screen.getByText('Файл можно скачать в течение суток.')).toBeTruthy();
    const dismiss = screen.getByRole('button', { name: 'Закрыть уведомление' });
    expect(dismiss.getAttribute('title')).toBe('Закрыть уведомление');
    fireEvent.click(dismiss);
    expect(onDismiss).toHaveBeenCalledTimes(1);
  });
});
