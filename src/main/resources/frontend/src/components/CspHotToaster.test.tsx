import { act, render, screen, waitFor } from '@testing-library/react';
import toast from 'react-hot-toast';
import { afterEach, describe, expect, it } from 'vitest';
import { CspHotToaster } from './CspHotToaster';

describe('CspHotToaster', () => {
  afterEach(() => {
    act(() => toast.remove());
  });

  it('renders hot-toast notifications without inline style attributes', async () => {
    const { container } = render(<CspHotToaster />);

    act(() => {
      toast.success('Сохранено', { duration: Number.POSITIVE_INFINITY });
    });

    expect(await screen.findByText('Сохранено')).toBeTruthy();
    await waitFor(() => {
      expect(container.querySelector('[style]')).toBeNull();
    });
  });

  it('supports explicit positions and dismissal', async () => {
    render(<CspHotToaster />);

    let toastId = '';
    act(() => {
      toastId = toast.error('Ошибка', {
        position: 'top-left',
        duration: Number.POSITIVE_INFINITY,
      });
    });

    const message = await screen.findByText('Ошибка');
    expect(message.closest('[data-toast-id]')?.getAttribute('data-toast-id')).toBe(toastId);
    act(() => {
      screen.getByRole('button', { name: 'Закрыть уведомление' }).click();
    });
    await waitFor(() => {
      expect(message.closest('[data-toast-id]')?.className).not.toContain('visible');
    });
  });
});
