import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { RouterProvider } from '../hooks/useRouter';
import { ROOT_SIDEBAR_DEFAULT_WIDTH, useSidebarStore } from '../state/useSidebarStore';
import { RootSidebar } from './RootSidebar';

describe('RootSidebar compact overlay', () => {
  const originalInnerWidth = window.innerWidth;

  beforeEach(() => {
    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 800 });
    window.history.replaceState({}, '', '/chat');
    useSidebarStore.setState({
      isCollapsed: false,
      expandedWidth: ROOT_SIDEBAR_DEFAULT_WIDTH,
      openGroupIds: [],
    });
  });

  afterEach(() => {
    cleanup();
    Object.defineProperty(window, 'innerWidth', { configurable: true, value: originalInnerWidth });
  });

  it('starts closed, opens as a modal surface and restores focus after Escape', async () => {
    const user = userEvent.setup();
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>,
    );

    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Главное меню' })).toBeNull();
      expect(screen.getByRole('button', { name: 'Развернуть панель' })).toBeTruthy();
    });

    await user.click(screen.getByRole('button', { name: 'Развернуть панель' }));
    expect(screen.getByRole('dialog', { name: 'Главное меню' })).toBeTruthy();
    await user.keyboard('{Escape}');

    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Главное меню' })).toBeNull();
      expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Развернуть панель' }));
    });

    await user.click(screen.getByRole('button', { name: 'Развернуть панель' }));
    expect(screen.getByRole('dialog', { name: 'Главное меню' })).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Закрыть главное меню' }));
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Главное меню' })).toBeNull();
    });
  });

  it('restores an expanded sidebar after returning from a compact viewport', async () => {
    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 1920 });

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>,
    );

    expect(useSidebarStore.getState().isCollapsed).toBe(false);

    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 800 });
    fireEvent(window, new Event('resize'));
    await waitFor(() => expect(useSidebarStore.getState().isCollapsed).toBe(true));

    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 1920 });
    fireEvent(window, new Event('resize'));
    await waitFor(() => expect(useSidebarStore.getState().isCollapsed).toBe(false));
  });

  it('keeps a manually collapsed sidebar closed after a compact viewport cycle', async () => {
    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 1920 });
    useSidebarStore.setState({ isCollapsed: true });

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>,
    );

    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 800 });
    fireEvent(window, new Event('resize'));
    await waitFor(() => expect(useSidebarStore.getState().isCollapsed).toBe(true));

    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 1920 });
    fireEvent(window, new Event('resize'));
    await waitFor(() => expect(useSidebarStore.getState().isCollapsed).toBe(true));
  });
});
