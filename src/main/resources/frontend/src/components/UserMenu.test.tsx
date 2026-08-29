import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { authApi } from '../features/auth/authApi';
import { RouterProvider } from '../hooks/useRouter';
import { useSettingsDialogStore } from '../state/useSettingsDialogStore';
import { useUserStore } from '../state/useUserStore';
import { UserMenu } from './UserMenu';

const createRect = (left: number, top: number, width: number, height: number) => ({
  x: left,
  y: top,
  left,
  top,
  width,
  height,
  right: left + width,
  bottom: top + height,
  toJSON: () => ({}),
}) as DOMRect;

const renderMenu = () => render(
  <RouterProvider>
    <UserMenu />
  </RouterProvider>,
);

describe('UserMenu', () => {
  beforeEach(() => {
    window.history.pushState({}, '', '/chat');
    useSettingsDialogStore.setState({ isOpen: false });
    useUserStore.setState({
      user: {
        id: 'qa-lead',
        username: 'qa.lead@example.test',
        name: 'QA Lead',
        email: 'qa.lead@example.test',
        initials: 'QL',
      },
      status: 'authenticated',
      authIssue: null,
      isAuthenticated: true,
    });
  });

  afterEach(() => {
    cleanup();
    window.localStorage.clear();
    vi.restoreAllMocks();
  });

  it('renders one compact account trigger in the global header slot', () => {
    renderMenu();

    const host = document.querySelector('[data-app-user-menu-host="true"]');
    const trigger = screen.getByRole('button', { name: 'Меню пользователя' });

    expect(host).not.toBeNull();
    expect(host?.contains(trigger)).toBe(true);
    expect(trigger.getAttribute('title')).toBe('QA Lead');
    expect(trigger.textContent).toBe('QL');
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('toggles the menu and exposes the user identity inside it', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    const trigger = screen.getByRole('button', { name: 'Меню пользователя' });
    await pointer.click(trigger);

    const menu = screen.getByRole('menu');
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    expect(trigger.getAttribute('aria-controls')).toBe(menu.id);
    expect(menu.getAttribute('aria-labelledby')).toBe(trigger.id);
    expect(screen.getByText('QA Lead')).toBeTruthy();
    expect(screen.getByText('qa.lead@example.test')).toBeTruthy();

    await pointer.click(trigger);

    expect(screen.queryByRole('menu')).toBeNull();
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('anchors the menu below the trigger and aligns their right edges', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    const trigger = screen.getByRole('button', { name: 'Меню пользователя' });
    vi.spyOn(trigger, 'getBoundingClientRect').mockReturnValue(createRect(900, 4, 40, 40));

    await pointer.click(trigger);

    const menu = screen.getByRole('menu');
    expect(getComputedStyle(menu).top).toBe('52px');
    expect(getComputedStyle(menu).left).toBe('716px');
  });

  it('keeps the fixed menu open while scrolling and closes it on an outside press', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    const trigger = screen.getByRole('button', { name: 'Меню пользователя' });
    await pointer.click(trigger);

    fireEvent.wheel(document);
    fireEvent.scroll(document);
    fireEvent.touchMove(document);

    expect(screen.getByRole('menu')).toBeTruthy();
    expect(trigger.getAttribute('aria-expanded')).toBe('true');

    fireEvent.mouseDown(document.body);

    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull());
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('repositions the menu when the viewport changes', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    const trigger = screen.getByRole('button', { name: 'Меню пользователя' });
    const rectSpy = vi.spyOn(trigger, 'getBoundingClientRect')
      .mockReturnValue(createRect(900, 4, 40, 40));
    await pointer.click(trigger);

    rectSpy.mockReturnValue(createRect(760, 4, 40, 40));
    fireEvent.resize(window);

    await waitFor(() => expect(getComputedStyle(screen.getByRole('menu')).left).toBe('576px'));
  });

  it('returns keyboard focus to the account trigger after Escape', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    const trigger = screen.getByRole('button', { name: 'Меню пользователя' });
    await pointer.click(trigger);
    expect(screen.getByRole('menu')).toBeTruthy();

    await pointer.keyboard('{Escape}');

    expect(screen.queryByRole('menu')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('opens global settings without changing the current route', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    await pointer.click(screen.getByRole('button', { name: 'Меню пользователя' }));

    expect(screen.queryByRole('menuitem', { name: 'Перейти на Pro' })).toBeNull();
    expect(screen.queryByRole('menuitem', { name: 'Оплата' })).toBeNull();
    await pointer.click(screen.getByRole('menuitem', { name: 'Настройки' }));

    expect(window.location.pathname).toBe('/chat');
    expect(useSettingsDialogStore.getState().isOpen).toBe(true);
    expect(screen.queryByRole('menu')).toBeNull();
  });

  it('keeps account actions in one visual group with uniform icons', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    await pointer.click(screen.getByRole('button', { name: 'Меню пользователя' }));

    const accountItem = screen.getByRole('menuitem', { name: 'Аккаунт' });
    const logoutItem = screen.getByRole('menuitem', { name: 'Выйти' });
    const menuItems = screen.getAllByRole('menuitem');

    expect(logoutItem.parentElement).toBe(accountItem.parentElement);
    expect(menuItems).toHaveLength(5);
    menuItems.forEach((item) => {
      const icon = item.querySelector('svg');
      expect(icon?.getAttribute('width')).toBe('16');
      expect(icon?.getAttribute('height')).toBe('16');
      expect(icon?.getAttribute('stroke-width')).toBe('2');
    });
  });

  it('renders logout confirmation actions side by side and supports cancellation', async () => {
    const pointer = userEvent.setup();
    renderMenu();

    await pointer.click(screen.getByRole('button', { name: 'Меню пользователя' }));
    const accountItem = screen.getByRole('menuitem', { name: 'Аккаунт' });
    const menuClassName = screen.getByRole('menu').className;
    await pointer.click(screen.getByRole('menuitem', { name: 'Выйти' }));

    const actionGroup = await screen.findByRole('group', { name: 'Действия подтверждения выхода' });
    const cancelItem = within(actionGroup).getByRole('menuitem', { name: 'Отмена' });
    const confirmItem = within(actionGroup).getByRole('menuitem', { name: 'Выйти' });

    expect(screen.getByRole('menu').className).toBe(menuClassName);
    expect(actionGroup.children).toHaveLength(2);
    expect(actionGroup.children[0]).toBe(confirmItem);
    expect(actionGroup.children[1]).toBe(cancelItem);
    expect(cancelItem.className).toBe(accountItem.className);

    await pointer.click(cancelItem);

    await waitFor(() => {
      expect(screen.queryByRole('group', { name: 'Действия подтверждения выхода' })).toBeNull();
    });
    expect(screen.getByRole('menuitem', { name: 'Выйти' })).toBeTruthy();
  });

  it('invalidates the server session, clears local identity and replaces the URL on logout', async () => {
    const logoutRequest = vi.spyOn(authApi, 'logout').mockResolvedValue();
    window.localStorage.setItem('user.roles', 'ADMIN');
    const pointer = userEvent.setup();
    renderMenu();

    await pointer.click(screen.getByRole('button', { name: 'Меню пользователя' }));
    await pointer.click(screen.getByRole('menuitem', { name: 'Выйти' }));
    await pointer.click(await screen.findByRole('menuitem', { name: 'Выйти' }));

    await waitFor(() => expect(window.location.pathname).toBe('/login'));
    expect(logoutRequest).toHaveBeenCalledTimes(1);
    expect(useUserStore.getState().status).toBe('anonymous');
    expect(window.localStorage.getItem('user.roles')).toBeNull();
  });
});
