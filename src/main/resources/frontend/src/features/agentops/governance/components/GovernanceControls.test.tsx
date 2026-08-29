import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it } from 'vitest';
import {
  Button,
  Input,
  Menu,
  MenuItem,
  MenuList,
  MenuPopover,
  MenuTrigger,
  Popover,
  PopoverSurface,
  PopoverTrigger,
} from './GovernanceControls';

afterEach(cleanup);

describe('GovernanceControls keyboard contracts', () => {
  it('links a menu trigger to its menu, moves focus through items and restores it on Escape', async () => {
    const user = userEvent.setup();
    render(
      <Menu>
        <MenuTrigger>
          <Button type="button">Действия</Button>
        </MenuTrigger>
        <MenuPopover>
          <MenuList>
            <MenuItem>Назначить</MenuItem>
            <MenuItem>Закрыть</MenuItem>
          </MenuList>
        </MenuPopover>
      </Menu>,
    );

    const trigger = screen.getByRole('button', { name: 'Действия' });
    expect(trigger.getAttribute('aria-expanded')).toBe('false');

    await user.click(trigger);

    const menu = screen.getByRole('menu');
    expect(trigger.getAttribute('aria-controls')).toBe(menu.parentElement?.id);
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole('menuitem', { name: 'Назначить' })));

    await user.keyboard('{ArrowDown}');
    expect(document.activeElement).toBe(screen.getByRole('menuitem', { name: 'Закрыть' }));

    await user.keyboard('{Escape}');
    await waitFor(() => expect(document.activeElement).toBe(trigger));
    expect(screen.queryByRole('menu')).toBeNull();
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('focuses popover content and restores the trigger after Escape', async () => {
    const user = userEvent.setup();
    render(
      <Popover>
        <PopoverTrigger>
          <Button type="button">Настроить</Button>
        </PopoverTrigger>
        <PopoverSurface aria-label="Настройки столбцов">
          <Input aria-label="Поиск столбца" />
        </PopoverSurface>
      </Popover>,
    );

    const trigger = screen.getByRole('button', { name: 'Настроить' });
    await user.click(trigger);

    const surface = screen.getByRole('dialog', { name: 'Настройки столбцов' });
    expect(trigger.getAttribute('aria-controls')).toBe(surface.id);
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole('textbox', { name: 'Поиск столбца' })));

    await user.keyboard('{Escape}');
    await waitFor(() => expect(document.activeElement).toBe(trigger));
    expect(screen.queryByRole('dialog', { name: 'Настройки столбцов' })).toBeNull();
  });
});
