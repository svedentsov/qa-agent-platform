import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { RouterProvider } from '../hooks/useRouter';
import { UserMenu } from './UserMenu';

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
});
