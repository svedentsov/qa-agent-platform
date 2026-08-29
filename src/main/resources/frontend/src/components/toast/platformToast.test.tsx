import { act, cleanup, render, screen, waitFor } from '@testing-library/react';
import toast from 'react-hot-toast';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CspHotToaster } from '../CspHotToaster';
import { notify, platformToast, usePlatformToast } from './platformToast';

describe('platformToast', () => {
  afterEach(() => {
    cleanup();
    act(() => toast.remove());
  });

  it('renders semantic content and actions through the single CSP-safe host', async () => {
    const onAction = vi.fn();
    const { container } = render(<CspHotToaster />);

    act(() => {
      notify('Проверка требует внимания', {
        intent: 'warning',
        body: 'Откройте отчёт и подтвердите найденное отклонение.',
        actionLabel: 'Открыть отчёт',
        onAction,
        timeout: Number.POSITIVE_INFINITY,
      });
    });

    expect(await screen.findByRole('status')).toBeTruthy();
    expect(screen.getByText('Откройте отчёт и подтвердите найденное отклонение.')).toBeTruthy();
    screen.getByRole('button', { name: 'Открыть отчёт' }).click();
    expect(onAction).toHaveBeenCalledTimes(1);
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('uses assertive alert semantics for errors and exposes provider-free helpers', async () => {
    render(<CspHotToaster />);
    expect(usePlatformToast().notify).toBe(notify);

    act(() => {
      platformToast.error('Не удалось сохранить', { timeout: Number.POSITIVE_INFINITY });
    });

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('Не удалось сохранить');
    await waitFor(() => expect(alert.className).toContain('visible'));
  });
});
