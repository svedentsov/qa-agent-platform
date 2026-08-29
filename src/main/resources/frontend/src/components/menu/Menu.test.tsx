import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { ContextMenu, DropdownMenu } from './molecules';

describe('platform menu foundation', () => {
  it('links the dropdown trigger to the menu and focuses the first enabled action', () => {
    render(
      <DropdownMenu
        triggerLabel="Открыть действия"
        items={[
          { key: 'disabled', label: 'Недоступно', disabled: true },
          { key: 'first', label: 'Первое действие' },
          { key: 'second', label: 'Второе действие' },
        ]}
      />,
    );

    const trigger = screen.getByRole('button', { name: 'Открыть действия' });
    const controlledMenuId = trigger.getAttribute('aria-controls');

    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(controlledMenuId).toBeTruthy();

    fireEvent.click(trigger);

    const menu = screen.getByRole('menu');
    const disabledItem = screen.getByRole('menuitem', { name: 'Недоступно' });
    const firstItem = screen.getByRole('menuitem', { name: 'Первое действие' });

    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    expect(menu.id).toBe(controlledMenuId);
    expect(menu.getAttribute('aria-labelledby')).toBe(trigger.id);
    expect(disabledItem.getAttribute('aria-disabled')).toBe('true');
    expect(document.activeElement).toBe(firstItem);
  });

  it('moves focus with arrows, Home and End while skipping disabled actions', () => {
    render(
      <DropdownMenu
        triggerAriaLabel="Действия строки"
        items={[
          { key: 'disabled-first', label: 'Недоступно в начале', disabled: true },
          { key: 'first', label: 'Первое действие' },
          { key: 'disabled-middle', label: 'Недоступно в середине', disabled: true },
          { key: 'last', label: 'Последнее действие' },
        ]}
      />,
    );

    const trigger = screen.getByRole('button', { name: 'Действия строки' });
    fireEvent.keyDown(trigger, { key: 'ArrowDown' });

    const firstItem = screen.getByRole('menuitem', { name: 'Первое действие' });
    const lastItem = screen.getByRole('menuitem', { name: 'Последнее действие' });
    expect(document.activeElement).toBe(firstItem);

    fireEvent.keyDown(firstItem, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(lastItem);

    fireEvent.keyDown(lastItem, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(firstItem);

    fireEvent.keyDown(firstItem, { key: 'ArrowUp' });
    expect(document.activeElement).toBe(lastItem);

    fireEvent.keyDown(lastItem, { key: 'Home' });
    expect(document.activeElement).toBe(firstItem);

    fireEvent.keyDown(firstItem, { key: 'End' });
    expect(document.activeElement).toBe(lastItem);
  });

  it('closes on Escape and restores focus to the dropdown trigger', () => {
    const onClose = vi.fn();
    render(
      <DropdownMenu
        triggerAriaLabel="Действия"
        onClose={onClose}
        items={[{ key: 'open', label: 'Открыть' }]}
      />,
    );

    const trigger = screen.getByRole('button', { name: 'Действия' });
    fireEvent.click(trigger);
    const item = screen.getByRole('menuitem', { name: 'Открыть' });

    expect(document.activeElement).toBe(item);
    fireEvent.keyDown(item, { key: 'Escape' });

    expect(screen.queryByRole('menu')).toBeNull();
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(trigger);
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('keeps an all-disabled menu keyboard-dismissible', () => {
    render(
      <DropdownMenu
        triggerAriaLabel="Недоступные действия"
        items={[{ key: 'disabled', label: 'Недоступно', disabled: true }]}
      />,
    );

    const trigger = screen.getByRole('button', { name: 'Недоступные действия' });
    fireEvent.click(trigger);
    const menu = screen.getByRole('menu');

    expect(document.activeElement).toBe(menu);
    fireEvent.keyDown(menu, { key: 'Escape' });
    expect(screen.queryByRole('menu')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('opens a context menu from the keyboard and restores the invoking focus', () => {
    render(
      <ContextMenu items={[{ key: 'inspect', label: 'Проверить' }]}>
        <button type="button">Строка</button>
      </ContextMenu>,
    );

    const trigger = screen.getByRole('button', { name: 'Строка' });
    trigger.focus();
    fireEvent.keyDown(trigger, { key: 'F10', shiftKey: true });

    const item = screen.getByRole('menuitem', { name: 'Проверить' });
    expect(document.activeElement).toBe(item);

    fireEvent.keyDown(item, { key: 'Escape' });
    expect(screen.queryByRole('menu')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('positions the portal through a CSP-generated class without an inline style attribute', () => {
    render(
      <DropdownMenu
        triggerAriaLabel="Открыть меню"
        minWidth={240}
        items={[{ key: 'open', label: 'Очень длинное название действия для проверки границ' }]}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Открыть меню' }));
    const menu = screen.getByRole('menu');

    expect(menu.hasAttribute('style')).toBe(false);
    expect(menu.className).toContain('qa-csp-ds-');
  });
});
