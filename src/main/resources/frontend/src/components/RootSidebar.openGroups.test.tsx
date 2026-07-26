import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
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

  it('shows schedule as a direct top-level destination without nested items', () => {
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const scheduleButton = screen.getByRole('button', { name: 'Расписание' });
    expect(scheduleButton.getAttribute('aria-current')).toBe('page');
    expect(scheduleButton.getAttribute('aria-controls')).toBeNull();
    expect(document.getElementById('schedule-items')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Лента' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Сбои' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Надежность' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Сопоставления' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Список' })).toBeNull();
  });

  it('keeps schedule active for nested schedule routes', () => {
    window.history.replaceState({}, '', '/schedule/failures');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    expect(screen.getByRole('button', { name: 'Расписание' }).getAttribute('aria-current')).toBe('page');
    expect(document.getElementById('schedule-items')).toBeNull();
  });

  it('shows only the 13 unified metric workspaces in the global menu', async () => {
    window.history.replaceState({}, '', '/agentops/metric-catalog');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    await waitFor(() => {
      expect(document.getElementById('metrics-items')).not.toBeNull();
    });

    const metricsItems = within(document.getElementById('metrics-items') as HTMLElement);
    expect(metricsItems.getAllByRole('button')).toHaveLength(13);
    expect(metricsItems.getByRole('button', { name: 'Центр метрик' })).toBeTruthy();
    expect(metricsItems.getByRole('button', { name: 'Формулы и нормализация' })).toBeTruthy();
    expect(metricsItems.getByRole('button', { name: 'Тренды и аномалии' })).toBeTruthy();
    expect(metricsItems.queryByRole('button', { name: 'Профили оценки' })).toBeNull();
    expect(metricsItems.queryByRole('button', { name: 'Аномалии сигналов' })).toBeNull();
  });
});
