import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { RouterProvider } from '../hooks/useRouter';
import { useSidebarStore } from '../state/useSidebarStore';
import { useSettingsDialogStore } from '../state/useSettingsDialogStore';
import { useUserStore } from '../state/useUserStore';
import { UserMenu } from './UserMenu';
import { authApi } from '../features/auth/authApi';

vi.mock('../api', () => ({
  api: {
    getSystemMetrics: vi.fn(),
  },
}));

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

describe('UserMenu', () => {
  const originalResizeObserver = globalThis.ResizeObserver;
  let tooltipRoot: HTMLDivElement;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
  });

  beforeEach(() => {
    tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    window.localStorage.setItem('systemMetricsWidget_collapsed', 'true');
    window.history.pushState({}, '', '/chat');
    useSidebarStore.setState({ isCollapsed: false, openGroupIds: [] });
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
    vi.mocked(api.getSystemMetrics).mockResolvedValue({
      cpuUsage: 12.5,
      memory: {
        usedMb: 512,
        totalMb: 2048,
        usagePercent: 25,
      },
      gpu: null,
    });
  });

  afterEach(() => {
    cleanup();
    tooltipRoot.remove();
    window.localStorage.clear();
    vi.clearAllMocks();
  });

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
  });

  it('toggles the user menu when the sidebar footer area is clicked again', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <UserMenu />
      </RouterProvider>
    );

    const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]');
    expect(footerTrigger).not.toBeNull();

    await user.click(footerTrigger as HTMLElement);

    expect(screen.getByRole('menu')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Меню пользователя' }).getAttribute('aria-expanded')).toBe('true');

    await user.click(footerTrigger as HTMLElement);

    expect(screen.queryByRole('menu')).toBeNull();
    expect(screen.getByRole('button', { name: 'Меню пользователя' }).getAttribute('aria-expanded')).toBe('false');
  });

  it('opens the user menu on pointer press without double toggling on click', () => {
    vi.useFakeTimers();

    try {
      render(
        <RouterProvider>
          <UserMenu />
        </RouterProvider>
      );

      const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement;

      fireEvent.pointerDown(footerTrigger, { pointerType: 'mouse', button: 0 });

      expect(screen.getByRole('menu')).toBeTruthy();

      vi.advanceTimersByTime(1500);

      fireEvent.pointerUp(footerTrigger, { pointerType: 'mouse', button: 0 });
      fireEvent.click(footerTrigger);

      expect(screen.getByRole('menu')).toBeTruthy();
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the user menu open while scrolling and closes it on an outside click', () => {
    vi.useFakeTimers();

    try {
      render(
        <RouterProvider>
          <UserMenu />
        </RouterProvider>
      );

      const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement;
      const userButton = footerTrigger.querySelector('button[aria-haspopup="menu"]') as HTMLButtonElement;

      fireEvent.pointerDown(footerTrigger, { pointerType: 'mouse', button: 0 });
      act(() => {
        vi.advanceTimersByTime(0);
      });

      expect(screen.getByRole('menu')).toBeTruthy();

      fireEvent.mouseDown(document.body);
      fireEvent.wheel(document);
      fireEvent.scroll(document);
      fireEvent.touchMove(document);

      expect(screen.getByRole('menu')).toBeTruthy();
      expect(userButton.getAttribute('aria-expanded')).toBe('true');

      fireEvent.click(document.body);

      expect(screen.queryByRole('menu')).toBeNull();
      expect(userButton.getAttribute('aria-expanded')).toBe('false');
    } finally {
      vi.useRealTimers();
    }
  });

  it('positions the user menu above the footer and inside the sidebar bounds', () => {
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

    render(
      <RouterProvider>
        <aside>
          <UserMenu />
        </aside>
      </RouterProvider>
    );

    const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement;
    const userButton = screen.getByRole('button', { name: 'Меню пользователя' });
    const sidebar = userButton.closest('aside') as HTMLElement;

    vi.spyOn(userButton, 'getBoundingClientRect').mockReturnValue(createRect(8, 700, 199, 32));
    vi.spyOn(sidebar, 'getBoundingClientRect').mockReturnValue(createRect(0, 0, 247, 800));

    fireEvent.pointerDown(footerTrigger, { pointerType: 'mouse', button: 0 });

    const menu = screen.getByRole('menu');
    expect(getComputedStyle(menu).left).toBe('8px');
    expect(getComputedStyle(menu).top).toBe(`${700 - 162}px`);
  });

  it('shows either metrics or the user menu, never both at once', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <aside>
          <UserMenu />
        </aside>
      </RouterProvider>
    );

    const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement;
    const metricsButton = footerTrigger.querySelector('[data-sidebar-footer-action="metrics-toggle"]') as HTMLElement;
    await user.click(metricsButton);
    const metricsPanel = document.querySelector('#system-metrics-panel') as HTMLElement;
    expect(metricsButton.getAttribute('aria-expanded')).toBe('true');
    expect(metricsPanel.getAttribute('aria-hidden')).toBe('false');
    expect(screen.queryByRole('menu')).toBeNull();

    await user.click(footerTrigger);
    expect(screen.getByRole('menu')).toBeTruthy();
    expect(metricsButton.getAttribute('aria-expanded')).toBe('false');
    expect(metricsPanel.getAttribute('aria-hidden')).toBe('true');

    await user.click(metricsButton);
    expect(screen.queryByRole('menu')).toBeNull();
    expect(metricsButton.getAttribute('aria-expanded')).toBe('true');
    expect(metricsPanel.getAttribute('aria-hidden')).toBe('false');
  });

  it('closes the user menu when the sidebar collapsed state changes', () => {
    render(
      <RouterProvider>
        <aside>
          <UserMenu />
        </aside>
      </RouterProvider>
    );

    const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement;

    fireEvent.pointerDown(footerTrigger, { pointerType: 'mouse', button: 0 });

    expect(screen.getByRole('menu')).toBeTruthy();

    act(() => {
      useSidebarStore.setState({ isCollapsed: true });
    });

    expect(screen.queryByRole('menu')).toBeNull();
    expect(screen.getByRole('button', { name: 'Меню пользователя' }).getAttribute('aria-expanded')).toBe('false');
  });

  it('keeps the metrics footer button handling its own panel', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <UserMenu />
      </RouterProvider>
    );

    const metricsButton = screen.getByTitle('Развернуть');

    await user.click(metricsButton);

    await waitFor(() => {
      expect(metricsButton.getAttribute('aria-expanded')).toBe('true');
    });
    expect(screen.queryByRole('menu')).toBeNull();
  });

  it('shows settings in the user menu without Pro and billing actions', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <UserMenu />
      </RouterProvider>
    );

    const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement;

    await user.click(footerTrigger);

    expect(screen.queryByRole('menuitem', { name: 'Перейти на Pro' })).toBeNull();
    expect(screen.queryByRole('menuitem', { name: 'Оплата' })).toBeNull();

    const settingsItem = screen.getByRole('menuitem', { name: 'Настройки' });
    await user.click(settingsItem);

    expect(window.location.pathname).toBe('/chat');
    expect(useSettingsDialogStore.getState().isOpen).toBe(true);
    expect(screen.queryByRole('menu')).toBeNull();
  });

  it('renders logout in the same visual group as the other menu items', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <UserMenu />
      </RouterProvider>
    );

    await user.click(document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement);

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

  it('renders logout confirmation actions with icons side by side', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <UserMenu />
      </RouterProvider>
    );

    await user.click(document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement);

    const accountItem = screen.getByRole('menuitem', { name: 'Аккаунт' });
    const menuClassName = screen.getByRole('menu').className;
    await user.click(screen.getByRole('menuitem', { name: 'Выйти' }));

    const actionGroup = await screen.findByRole('group', { name: 'Действия подтверждения выхода' });
    const cancelItem = within(actionGroup).getByRole('menuitem', { name: 'Отмена' });
    const confirmItem = within(actionGroup).getByRole('menuitem', { name: 'Выйти' });

    expect(screen.getByRole('menu').className).toBe(menuClassName);
    expect(actionGroup.children).toHaveLength(2);
    expect(actionGroup.children[0]).toBe(confirmItem);
    expect(actionGroup.children[1]).toBe(cancelItem);
    expect(cancelItem.className).toBe(accountItem.className);
    accountItem.classList.forEach((className) => {
      expect(confirmItem.classList.contains(className)).toBe(true);
    });

    [confirmItem, cancelItem].forEach((item) => {
      const icon = item.querySelector('svg');
      expect(icon?.getAttribute('width')).toBe('16');
      expect(icon?.getAttribute('height')).toBe('16');
      expect(icon?.getAttribute('stroke-width')).toBe('2');
    });

    await user.click(cancelItem);

    await waitFor(() => {
      expect(screen.queryByRole('group', { name: 'Действия подтверждения выхода' })).toBeNull();
    });
    expect(screen.getByRole('menu')).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Выйти' })).toBeTruthy();
  });

  it('blurs the footer user button when Escape closes the menu', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <UserMenu />
      </RouterProvider>
    );

    const footerTrigger = document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement;
    const userButton = footerTrigger.querySelector('button[aria-haspopup="menu"]') as HTMLButtonElement;

    await user.click(userButton);

    expect(screen.getByRole('menu')).toBeTruthy();
    expect(document.activeElement).toBe(userButton);

    await user.keyboard('{Escape}');

    expect(screen.queryByRole('menu')).toBeNull();
    expect(document.activeElement).not.toBe(userButton);
  });

  it('invalidates the server session, clears local identity and replaces the URL on logout', async () => {
    const logoutRequest = vi.spyOn(authApi, 'logout').mockResolvedValue();
    window.localStorage.setItem('user.roles', 'ADMIN');
    const user = userEvent.setup();
    render(
      <RouterProvider>
        <UserMenu />
      </RouterProvider>
    );

    await user.click(document.querySelector('[data-sidebar-footer-trigger="true"]') as HTMLElement);
    await user.click(screen.getByRole('menuitem', { name: 'Выйти' }));
    await user.click(screen.getByRole('menuitem', { name: 'Выйти' }));

    await waitFor(() => expect(window.location.pathname).toBe('/login'));
    expect(logoutRequest).toHaveBeenCalledTimes(1);
    expect(useUserStore.getState().status).toBe('anonymous');
    expect(window.localStorage.getItem('user.roles')).toBeNull();
  });
});
