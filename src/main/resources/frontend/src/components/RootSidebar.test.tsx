import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../hooks/useRouter';
import { RootSidebar } from './RootSidebar';

vi.mock('./SystemMetricsWidget', () => ({
  SystemMetricsWidget: () => null,
}));

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

describe('RootSidebar keyboard navigation', () => {
  const originalResizeObserver = globalThis.ResizeObserver;
  const originalScrollIntoView = HTMLElement.prototype.scrollIntoView;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
    HTMLElement.prototype.scrollIntoView = () => {};
  });

  beforeEach(() => {
    window.localStorage.clear();
    window.history.pushState({}, '', '/chat');
  });

  afterEach(cleanup);

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
    HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
  });

  it('keeps focus in the main sidebar after click and moves it with vertical arrows', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const nav = screen.getByRole('navigation');
    const navButtons = within(nav).getAllByRole('button');

    await user.click(navButtons[0]);

    await waitFor(() => {
      expect(document.activeElement).toBe(navButtons[0]);
    });

    await user.keyboard('{ArrowDown}');
    expect(document.activeElement).toBe(navButtons[1]);

    await user.keyboard('{ArrowUp}');
    expect(document.activeElement).toBe(navButtons[0]);
  });

  it('shows the default local user profile in the sidebar footer', () => {
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    expect(screen.queryByText('Игорь Сведенцов')).not.toBeNull();
    expect(screen.queryByText('svedentsov@gmail.com')).not.toBeNull();
  });

  it('keeps AI-agent testing pages in their own sidebar group', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    await user.click(screen.getByRole('button', { name: /Метрики/i }));
    await user.click(screen.getByRole('button', { name: /Тестирование AI-агентов/i }));

    const metricsItems = document.getElementById('metrics-items');
    const aiTestingItems = document.getElementById('ai-agent-testing-items');

    expect(metricsItems).not.toBeNull();
    expect(aiTestingItems).not.toBeNull();

    expect(within(aiTestingItems as HTMLElement).getByText('Обзор')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Сценарии')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Качество поддержки')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Доказательства')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Инспектор запуска')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Трассируемость запусков')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Диагностика падений')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Наблюдаемость')).toBeTruthy();

    expect(within(metricsItems as HTMLElement).queryByText('Качество поддержки')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Панель оценки')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Доказательства')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Инспектор запуска')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Трассируемость запусков')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Диагностика падений')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Стоимость и производительность')).toBeNull();
  });

  it('opens AI-agent testing group for run failure diagnostics routes', () => {
    window.history.pushState({}, '', '/agentops/runs/run-2/failure-diagnostics');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const aiTestingItems = document.getElementById('ai-agent-testing-items');

    expect(aiTestingItems).not.toBeNull();
    expect(within(aiTestingItems as HTMLElement).getByText('Диагностика падений')).toBeTruthy();
  });
});
