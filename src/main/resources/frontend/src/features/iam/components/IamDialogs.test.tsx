import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { OneTimeCredentialDialog } from './OneTimeCredentialDialog';
import { ReauthenticateDialog } from './ReauthenticateDialog';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('IAM platform dialogs', () => {
  it('renders one-time credentials in the global modal and exposes copy feedback', async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });

    render(
      <OneTimeCredentialDialog
        open
        username="pcqg-user"
        temporaryPassword="temporary-secret"
        expiresAt="2026-08-23T18:00:00.000Z"
        onClose={vi.fn()}
      />,
    );

    expect(screen.getByRole('dialog', { name: 'Временный пароль создан' })).toBeTruthy();
    expect(screen.getByText('temporary-secret')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Скопировать временный пароль' }));

    expect(writeText).toHaveBeenCalledWith('temporary-secret');
    expect(screen.getByRole('button', { name: 'Временный пароль скопирован' })).toBeTruthy();
  });

  it('keeps reauthentication label, validation and modal actions connected', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();

    render(
      <ReauthenticateDialog
        open
        actionLabel="экспорт аудита"
        onClose={onClose}
        onAuthenticated={vi.fn()}
      />,
    );

    expect(screen.getByRole('dialog', { name: 'Подтвердите действие' })).toBeTruthy();
    const password = screen.getByLabelText('Текущий пароль');
    expect(password.getAttribute('aria-describedby')).toBeNull();
    expect((screen.getByRole('button', { name: 'Подтвердить' }) as HTMLButtonElement).disabled).toBe(true);

    fireEvent.change(password, { target: { value: 'Aa1!secure' } });
    expect((screen.getByRole('button', { name: 'Подтвердить' }) as HTMLButtonElement).disabled).toBe(false);
    await user.click(screen.getByRole('button', { name: 'Отмена' }));
    expect(onClose).toHaveBeenCalledOnce();
  });
});
