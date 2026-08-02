import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ConfirmationDialogHost } from './ConfirmationDialog';
import {
  alertAction,
  confirmAction,
  dismissPendingConfirmations,
  promptAction,
} from './confirmAction';

describe('ConfirmationDialogHost', () => {
  afterEach(() => {
    dismissPendingConfirmations();
    cleanup();
  });

  it('renders destructive actions in the shared dialog and resolves confirmation', async () => {
    render(<ConfirmationDialogHost />);

    let result!: Promise<boolean>;
    act(() => {
      result = confirmAction('Удалить проект "Payments"? Это действие нельзя отменить.');
    });

    const dialog = screen.getByRole('alertdialog', { name: 'Подтвердите удаление' });
    expect(dialog.textContent).toContain('Удалить проект "Payments"?');

    const cancelButton = screen.getByRole('button', { name: 'Отмена' });
    await waitFor(() => expect(document.activeElement).toBe(cancelButton));

    fireEvent.click(screen.getByRole('button', { name: 'Удалить' }));
    await expect(result).resolves.toBe(true);
    expect(screen.queryByRole('alertdialog')).toBeNull();
  });

  it('cancels the action with Escape', async () => {
    render(<ConfirmationDialogHost />);
    const backgroundKeyHandler = vi.fn();
    document.addEventListener('keydown', backgroundKeyHandler);

    let result!: Promise<boolean>;
    act(() => {
      result = confirmAction('Архивировать проект "Payments"?');
    });

    expect(screen.getByRole('alertdialog', { name: 'Подтвердите архивацию' })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });

    await expect(result).resolves.toBe(false);
    expect(backgroundKeyHandler).not.toHaveBeenCalled();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    document.removeEventListener('keydown', backgroundKeyHandler);
  });

  it('shows concurrent confirmation requests one at a time', async () => {
    render(<ConfirmationDialogHost />);

    let first!: Promise<boolean>;
    let second!: Promise<boolean>;
    act(() => {
      first = confirmAction('Удалить первый объект?');
      second = confirmAction('Восстановить версию v2?');
    });

    expect(screen.getByText('Удалить первый объект?')).toBeTruthy();
    expect(screen.queryByText('Восстановить версию v2?')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Отмена' }));
    await expect(first).resolves.toBe(false);
    expect(await screen.findByText('Восстановить версию v2?')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Восстановить' }));
    await expect(second).resolves.toBe(true);
  });

  it('collects text without using the browser prompt', async () => {
    render(<ConfirmationDialogHost />);

    let result!: Promise<string | null>;
    act(() => {
      result = promptAction({
        title: 'Название представления',
        defaultValue: 'Моё представление',
        confirmLabel: 'Сохранить',
      });
    });

    const dialog = screen.getByRole('dialog', { name: 'Название представления' });
    const input = screen.getByRole('textbox', { name: 'Название представления' });
    await waitFor(() => expect(document.activeElement).toBe(input));
    expect(input).toHaveProperty('value', 'Моё представление');

    fireEvent.change(input, { target: { value: 'Командное представление' } });
    fireEvent.submit(dialog.querySelector('form')!);

    await expect(result).resolves.toBe('Командное представление');
  });

  it('renders application alerts and resolves them on close', async () => {
    render(<ConfirmationDialogHost />);

    let result!: Promise<void>;
    act(() => {
      result = alertAction({
        title: 'Удаление недоступно',
        message: 'Модель используется активной ролью.',
      });
    });

    expect(screen.getByRole('alertdialog', {
      name: 'Удаление недоступно',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Понятно' }));

    await expect(result).resolves.toBeUndefined();
  });
});
