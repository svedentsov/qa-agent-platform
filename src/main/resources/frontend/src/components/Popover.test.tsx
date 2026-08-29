import { useRef } from 'react';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Popover } from './Popover';

const PopoverHarness = ({ isOpen, onClose }: { isOpen: boolean; onClose: () => void }) => {
  const triggerRef = useRef<HTMLDivElement>(null);
  return (
    <div ref={triggerRef}>
      <Popover
        isOpen={isOpen}
        onClose={onClose}
        triggerRef={triggerRef}
        trigger={<button type="button">Открыть фильтры</button>}
        ariaLabel="Фильтры проверки"
      >
        <button type="button">Применить фильтры</button>
      </Popover>
    </div>
  );
};

describe('Popover', () => {
  beforeEach(() => {
    const root = document.createElement('div');
    root.id = 'tooltip-root';
    document.body.append(root);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('is a named non-modal surface with a CSP-safe position', async () => {
    const onClose = vi.fn();
    render(<PopoverHarness isOpen onClose={onClose} />);

    const dialog = screen.getByRole('dialog', { name: 'Фильтры проверки' });
    const trigger = screen.getByRole('button', { name: 'Открыть фильтры' });
    expect(dialog.hasAttribute('aria-modal')).toBe(false);
    expect(dialog.hasAttribute('style')).toBe(false);
    expect(trigger.getAttribute('aria-controls')).toBe(dialog.id);
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    await waitFor(() => {
      expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Применить фильтры' }));
    });

    fireEvent.keyDown(document, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('restores focus to the trigger after closing', async () => {
    const onClose = vi.fn();
    const { rerender } = render(<PopoverHarness isOpen={false} onClose={onClose} />);
    const trigger = screen.getByRole('button', { name: 'Открыть фильтры' });
    expect(trigger.hasAttribute('aria-controls')).toBe(false);
    trigger.focus();
    rerender(<PopoverHarness isOpen onClose={onClose} />);
    await waitFor(() => expect(document.activeElement).not.toBe(trigger));
    expect(trigger.getAttribute('aria-controls')).toBe(
      screen.getByRole('dialog', { name: 'Фильтры проверки' }).id,
    );

    rerender(<PopoverHarness isOpen={false} onClose={onClose} />);
    expect(document.activeElement).toBe(trigger);
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(trigger.hasAttribute('aria-controls')).toBe(false);
  });
});
