import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { __resetCspBodyClassesForTests } from '../security/cspBodyClasses';
import { Drawer } from './Drawer';

describe('Drawer', () => {
  afterEach(() => {
    cleanup();
    __resetCspBodyClassesForTests();
  });

  it('renders a named CSP-safe modal surface through document.body', async () => {
    const onClose = vi.fn();
    render(
      <Drawer isOpen onClose={onClose} title="Детали прогона" width="720px">
        <button type="button">Открыть доказательство</button>
      </Drawer>,
    );

    const dialog = screen.getByRole('dialog', { name: 'Детали прогона' });
    expect(document.body.contains(dialog)).toBe(true);
    expect(dialog.hasAttribute('style')).toBe(false);
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(true);
    await waitFor(() => {
      expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Закрыть панель' }));
    });

    fireEvent.click(dialog);
    expect(onClose).not.toHaveBeenCalled();
    fireEvent.click(dialog.parentElement!);
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('supports a labelled drawer without a visible title and protected backdrop', () => {
    const onClose = vi.fn();
    render(
      <Drawer
        isOpen
        onClose={onClose}
        ariaLabel="История изменений"
        closeOnBackdrop={false}
        side="left"
      >
        История
      </Drawer>,
    );

    const dialog = screen.getByRole('dialog', { name: 'История изменений' });
    fireEvent.click(dialog.parentElement!);
    expect(onClose).not.toHaveBeenCalled();
  });

  it('honors an explicit accessible label when a visible title is also present', () => {
    render(
      <Drawer
        isOpen
        onClose={() => undefined}
        title="Состояние источников"
        ariaLabel="Технические сведения об источниках аудита"
      >
        Диагностика
      </Drawer>,
    );

    expect(screen.getByRole('dialog', {
      name: 'Технические сведения об источниках аудита',
    })).toBeTruthy();
  });

  it('keeps a dirty drawer open when its close guard rejects Escape', async () => {
    const onClose = vi.fn();
    const beforeClose = vi.fn().mockReturnValue(false);
    render(
      <Drawer isOpen onClose={onClose} beforeClose={beforeClose} title="Несохранённые изменения">
        <input aria-label="Редактор" />
      </Drawer>,
    );

    fireEvent.keyDown(document, { key: 'Escape' });

    await waitFor(() => expect(beforeClose).toHaveBeenCalledWith('escape'));
    expect(onClose).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog', { name: 'Несохранённые изменения' })).toBeTruthy();
  });
});
