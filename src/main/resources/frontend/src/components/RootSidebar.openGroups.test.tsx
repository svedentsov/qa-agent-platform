import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../hooks/useRouter';
import { useSidebarStore } from '../state/useSidebarStore';
import { RootSidebar } from './RootSidebar';

vi.mock('./SystemMetricsWidget', () => ({
  SystemMetricsWidget: () => null,
}));

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

describe('RootSidebar open groups', () => {
  const originalResizeObserver = globalThis.ResizeObserver;
  const originalScrollIntoView = HTMLElement.prototype.scrollIntoView;

  beforeEach(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
    HTMLElement.prototype.scrollIntoView = () => {};
    window.localStorage.clear();
    useSidebarStore.setState({ isCollapsed: false, openGroupIds: [] });
    window.history.pushState({}, '', '/schedule');
  });

  afterEach(() => {
    cleanup();
    globalThis.ResizeObserver = originalResizeObserver;
    HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
  });

  it('keeps a second-level section open after navigating to a top-level item', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const feedButton = screen.getByRole('button', { name: 'Лента' });
    expect(feedButton.querySelector('svg')).toBeNull();
    expect(document.getElementById('schedule-items')).not.toBeNull();

    await user.click(screen.getByRole('button', { name: 'Задачи' }));

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Задачи' }).getAttribute('aria-current')).toBe('page');
    });

    const scheduleItems = document.getElementById('schedule-items');
    expect(scheduleItems).not.toBeNull();
    expect(within(scheduleItems as HTMLElement).getByRole('button', { name: 'Лента' })).toBeTruthy();
  });

  it('allows the active second-level section to be collapsed manually', async () => {
    const user = userEvent.setup();

    const { container } = render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    await waitFor(() => {
      expect(document.getElementById('schedule-items')).not.toBeNull();
    });

    const scheduleToggle = container.querySelector('[aria-controls="schedule-items"]');
    expect(scheduleToggle).not.toBeNull();
    expect(scheduleToggle?.getAttribute('aria-expanded')).toBe('true');

    await user.click(scheduleToggle as HTMLElement);

    await waitFor(() => {
      expect(scheduleToggle?.getAttribute('aria-expanded')).toBe('false');
      expect(document.getElementById('schedule-items')).toBeNull();
    });
  });

  it('hides active second-level items when collapsing the sidebar', async () => {
    const user = userEvent.setup();

    const { container } = render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    expect(document.getElementById('schedule-items')).not.toBeNull();

    const collapseControl = container.querySelector('[class*="logoBox"]');
    expect(collapseControl).not.toBeNull();

    await user.click(collapseControl as HTMLElement);

    await waitFor(() => {
      expect(useSidebarStore.getState().isCollapsed).toBe(true);
      expect(document.documentElement.classList.contains('sidebar-collapsed')).toBe(true);
      expect(document.getElementById('schedule-items')).toBeNull();
    });
  });
});
