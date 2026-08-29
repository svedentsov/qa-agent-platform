import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { __resetCspBodyClassesForTests } from '../security/cspBodyClasses';
import { Modal } from './Modal';

describe('Modal', () => {
  afterEach(() => {
    cleanup();
    __resetCspBodyClassesForTests();
  });

  it('uses a labelled modal surface without CSP-blocked inline styles', () => {
    const onClose = vi.fn();
    render(
      <Modal isOpen onClose={onClose} title="Очень длинное название инженерной проверки" maxWidth="720px">
        Содержимое проверки
      </Modal>,
    );

    const dialog = screen.getByRole('dialog', { name: 'Очень длинное название инженерной проверки' });
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(dialog.hasAttribute('style')).toBe(false);
    expect(dialog.getAttribute('aria-labelledby')).toBeTruthy();

    fireEvent.click(dialog);
    expect(onClose).not.toHaveBeenCalled();
    fireEvent.click(dialog.parentElement!);
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('allocates a unique title relationship for every mounted dialog', () => {
    render(
      <>
        <Modal isOpen onClose={vi.fn()} title="Первый диалог">Первый</Modal>
        <Modal isOpen onClose={vi.fn()} title="Второй диалог">Второй</Modal>
      </>,
    );

    const dialogs = screen.getAllByRole('dialog');
    expect(dialogs[0].getAttribute('aria-labelledby')).not.toBe(dialogs[1].getAttribute('aria-labelledby'));
  });

  it('routes accidental dismissals through the dirty-form guard', async () => {
    const onClose = vi.fn();
    const beforeClose = vi.fn().mockResolvedValue(false);
    render(
      <Modal isOpen onClose={onClose} beforeClose={beforeClose} title="Форма с изменениями">
        <input aria-label="Значение" />
      </Modal>,
    );

    const dialog = screen.getByRole('dialog', { name: 'Форма с изменениями' });
    fireEvent.click(dialog.parentElement!);
    fireEvent.keyDown(document, { key: 'Escape' });

    await waitFor(() => expect(beforeClose).toHaveBeenCalledWith('backdrop'));
    expect(beforeClose).toHaveBeenCalledTimes(1);
    expect(onClose).not.toHaveBeenCalled();
  });

  it('closes after an asynchronous dirty-form guard allows dismissal', async () => {
    const onClose = vi.fn();
    render(
      <Modal isOpen onClose={onClose} beforeClose={async () => true} title="Безопасное закрытие">
        Содержимое
      </Modal>,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Закрыть окно' }));
    await waitFor(() => expect(onClose).toHaveBeenCalledOnce());
  });
});
