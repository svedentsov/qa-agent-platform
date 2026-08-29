import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Tooltip } from './Tooltip';

describe('Tooltip', () => {
  beforeEach(() => {
    const root = document.createElement('div');
    root.id = 'tooltip-root';
    document.body.append(root);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('describes the focused control and keeps dynamic position CSP-safe', async () => {
    render(
      <Tooltip content="Запустить повторную проверку">
        <button type="button" aria-describedby="existing-description">Повторить</button>
      </Tooltip>,
    );

    const button = screen.getByRole('button', { name: 'Повторить' });
    const tooltip = screen.getByRole('tooltip', { hidden: true });
    button.focus();

    await waitFor(() => {
      expect(tooltip.getAttribute('aria-hidden')).toBe('false');
      expect(button.getAttribute('aria-describedby')).toContain(tooltip.id);
    });
    expect(button.getAttribute('aria-describedby')).toContain('existing-description');
    expect(tooltip.hasAttribute('style')).toBe(false);

    fireEvent.keyDown(button, { key: 'Escape' });
    await waitFor(() => {
      expect(tooltip.getAttribute('aria-hidden')).toBe('true');
      expect(button.getAttribute('aria-describedby')).toBe('existing-description');
    });
  });

  it('dismisses an action tooltip after the trigger is activated', async () => {
    render(
      <Tooltip content="Удалить запись" dismissOnClick>
        <button type="button">Удалить</button>
      </Tooltip>,
    );

    const button = screen.getByRole('button', { name: 'Удалить' });
    fireEvent.mouseEnter(button.parentElement!);
    await waitFor(() => expect(screen.getByRole('tooltip').getAttribute('aria-hidden')).toBe('false'));
    fireEvent.click(button);
    expect(screen.getByRole('tooltip', { hidden: true }).getAttribute('aria-hidden')).toBe('true');
  });
});
