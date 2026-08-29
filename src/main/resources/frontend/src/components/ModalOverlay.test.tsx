import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { __resetCspBodyClassesForTests } from '../security/cspBodyClasses';
import { ModalOverlay } from './ModalOverlay';

describe('ModalOverlay', () => {
  afterEach(() => {
    cleanup();
    __resetCspBodyClassesForTests();
    document.body.removeAttribute('style');
  });

  it('renders through document.body so parent stacking contexts cannot cover the backdrop', () => {
    const { container } = render(
      <div style={{ position: 'relative', zIndex: 10 }}>
        <ModalOverlay isOpen onClose={vi.fn()} title="Spaces">
          <div>Modal content</div>
        </ModalOverlay>
      </div>
    );

    const dialog = screen.getByRole('dialog', { name: 'Spaces' });

    expect(container.contains(dialog)).toBe(false);
    expect(document.body.contains(dialog)).toBe(true);
    expect(screen.getByText('Modal content')).toBeTruthy();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(true);
    expect(document.body.hasAttribute('style')).toBe(false);
    expect(dialog.hasAttribute('style')).toBe(false);
  });

  it('traps focus, closes with Escape, and restores the opener', async () => {
    const onClose = vi.fn();
    const { rerender } = render(
      <>
        <button type="button">Открыть настройки</button>
        <ModalOverlay isOpen={false} onClose={onClose} title="Настройки">
          <button type="button">Сохранить</button>
          <button type="button">Отменить</button>
        </ModalOverlay>
      </>,
    );
    const opener = screen.getByRole('button', { name: 'Открыть настройки' });
    opener.focus();

    rerender(
      <>
        <button type="button">Открыть настройки</button>
        <ModalOverlay isOpen onClose={onClose} title="Настройки">
          <button type="button">Сохранить</button>
          <button type="button">Отменить</button>
        </ModalOverlay>
      </>,
    );

    const close = screen.getByRole('button', { name: 'Закрыть окно' });
    const cancel = screen.getByRole('button', { name: 'Отменить' });
    await waitFor(() => expect(document.activeElement).toBe(close));

    cancel.focus();
    fireEvent.keyDown(document, { key: 'Tab' });
    expect(document.activeElement).toBe(close);

    fireEvent.keyDown(document, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);
    rerender(
      <>
        <button type="button">Открыть настройки</button>
        <ModalOverlay isOpen={false} onClose={onClose} title="Настройки">
          <button type="button">Сохранить</button>
        </ModalOverlay>
      </>,
    );
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Открыть настройки' }));
  });

  it('gives untitled dialogs an accessible name', () => {
    render(
      <ModalOverlay isOpen onClose={vi.fn()} ariaLabel="Подтверждение удаления">
        Содержимое
      </ModalOverlay>,
    );

    expect(screen.getByRole('dialog', { name: 'Подтверждение удаления' })).toBeTruthy();
  });
});
