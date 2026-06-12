import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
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

describe('Клавиатурная навигация RootSidebar', () => {
  const originalResizeObserver = globalThis.ResizeObserver;
  const originalScrollIntoView = HTMLElement.prototype.scrollIntoView;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
    HTMLElement.prototype.scrollIntoView = () => {};
  });

  beforeEach(() => {
    window.localStorage.clear();
    useSidebarStore.setState({ isCollapsed: false, openGroupIds: [] });
    window.history.pushState({}, '', '/chat');
  });

  afterEach(cleanup);

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
    HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
  });

  it('сохраняет фокус в основном боковом меню после клика и перемещает его вертикальными стрелками', async () => {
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

  it('показывает локальный профиль пользователя по умолчанию в нижней части бокового меню', () => {
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    expect(screen.queryByText('Игорь Сведенцов')).not.toBeNull();
    expect(screen.queryByText('svedentsov@gmail.com')).not.toBeNull();
  });

  it('оставляет страницы тестирования ИИ-агентов в отдельной группе бокового меню', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    await user.click(screen.getByRole('button', { name: /Метрики/i }));
    await user.click(screen.getByRole('button', { name: /Тестирование ИИ-агентов/i }));

    const metricsItems = document.getElementById('metrics-items');
    const aiTestingItems = document.getElementById('ai-agent-testing-items');

    expect(metricsItems).not.toBeNull();
    expect(aiTestingItems).not.toBeNull();

    expect(within(aiTestingItems as HTMLElement).getByText('Обзор')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Сценарии')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Новый сценарий')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Библиотека и покрытие')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).getByText('Доменные оценки')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).queryByText('Доказательства')).toBeNull();
    expect(within(aiTestingItems as HTMLElement).queryByText('Инспектор запуска')).toBeNull();
    expect(within(aiTestingItems as HTMLElement).queryByText('Трассируемость запусков')).toBeNull();
    expect(within(aiTestingItems as HTMLElement).queryByText('Диагностика падений')).toBeNull();
    expect(within(aiTestingItems as HTMLElement).queryByText('Наблюдаемость')).toBeNull();

    expect(within(metricsItems as HTMLElement).queryByText('Качество поддержки')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Панель оценки')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Доказательства')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Инспектор запуска')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Трассируемость запусков')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Диагностика падений')).toBeNull();
    expect(within(metricsItems as HTMLElement).queryByText('Стоимость и производительность')).toBeNull();
  });

  it('помечает сгенерированные сценарии как активную страницу тестирования ИИ-агентов', () => {
    window.history.pushState({}, '', '/ai-agent-testing/scenarios');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const aiTestingItems = document.getElementById('ai-agent-testing-items');

    expect(aiTestingItems).not.toBeNull();
    expect(within(aiTestingItems as HTMLElement).getByRole('button', { name: 'Сценарии' }).getAttribute('aria-current')).toBe('page');
  });

  it('помечает библиотеку сценариев как активную страницу тестирования ИИ-агентов', () => {
    window.history.pushState({}, '', '/ai-agent-testing/scenario-library');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const aiTestingItems = document.getElementById('ai-agent-testing-items');

    expect(aiTestingItems).not.toBeNull();
    expect(within(aiTestingItems as HTMLElement).getByRole('button', { name: 'Библиотека и покрытие' }).getAttribute('aria-current')).toBe('page');
  });

  it('помечает матрицу покрытия как активную страницу тестирования ИИ-агентов', () => {
    window.history.pushState({}, '', '/ai-agent-testing/scenario-coverage-matrix');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const aiTestingItems = document.getElementById('ai-agent-testing-items');

    expect(aiTestingItems).not.toBeNull();
    expect(within(aiTestingItems as HTMLElement).getByRole('button', { name: 'Библиотека и покрытие' }).getAttribute('aria-current')).toBe('page');
  });

  it('открывает группу тестирования ИИ-агентов для маршрутов диагностики падений', () => {
    window.history.pushState({}, '', '/agentops/runs/run-2/failure-diagnostics');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const aiTestingItems = document.getElementById('ai-agent-testing-items');

    expect(aiTestingItems).not.toBeNull();
    expect(within(aiTestingItems as HTMLElement).getByText('Обзор')).toBeTruthy();
    expect(within(aiTestingItems as HTMLElement).queryByText('Диагностика падений')).toBeNull();
  });
});
