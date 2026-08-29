import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../hooks/useRouter';
import {
  ROOT_SIDEBAR_DEFAULT_WIDTH,
  useSidebarStore,
} from '../state/useSidebarStore';
import { useUserStore } from '../state/useUserStore';
import { RootSidebar } from './RootSidebar';

vi.mock('./SystemMetricsWidget', () => ({
  SystemMetricsWidget: () => (
    <button type="button" aria-label="Системная телеметрия" data-app-header-utility="system-metrics">
      Телеметрия
    </button>
  ),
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
    useSidebarStore.setState({
      isCollapsed: false,
      expandedWidth: ROOT_SIDEBAR_DEFAULT_WIDTH,
      openGroupIds: [],
    });
    useUserStore.setState({
      user: {
        id: 'qa-lead',
        username: 'qa.lead@example.test',
        name: 'QA Lead',
        email: 'qa.lead@example.test',
        initials: 'QL',
        roles: ['QA_LEAD'],
      },
      status: 'authenticated',
      authIssue: null,
      isAuthenticated: true,
    });
    window.history.pushState({}, '', '/chat');
  });

  afterEach(cleanup);

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
    HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
  });

  it('использует робота как главный знак системного меню', () => {
    const { container } = render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const brandIcon = container.querySelector('[data-sidebar-brand-icon="bot"]');
    expect(brandIcon).not.toBeNull();
    expect(brandIcon?.classList.contains('lucide-bot')).toBe(true);
    expect(container.querySelector('[data-platform-mark="true"]')).toBeNull();
  });

  it('использует общий нативный scrollbar как в DataTable', () => {
    const { container } = render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const scrollRoot = container.querySelector('[data-storybook-scroll-area="true"]');
    const scrollViewport = container.querySelector('[data-docs-sidebar-scroll-viewport="true"]');

    expect(scrollRoot).not.toBeNull();
    expect(scrollViewport?.parentElement).toBe(scrollRoot);
    expect(scrollViewport?.getAttribute('data-sidebar-scroll-behavior')).toBe('native');
    expect(scrollViewport?.getAttribute('data-sidebar-scroll-indicator')).toBeNull();
    expect(scrollRoot?.getAttribute('data-scrollbar-orientation')).toBe('vertical');
  });

  it('сохраняет фокус в основном боковом меню после клика и перемещает его вертикальными стрелками', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const nav = screen.getByRole('navigation');
    const navControls = Array.from(nav.querySelectorAll<HTMLElement>('[data-sidebar-nav-item="true"]'));

    await user.click(navControls[0]);

    await waitFor(() => {
      expect(document.activeElement).toBe(navControls[0]);
    });

    await user.keyboard('{ArrowDown}');
    expect(document.activeElement).toBe(navControls[1]);

    await user.keyboard('{ArrowUp}');
    expect(document.activeElement).toBe(navControls[0]);
  });

  it('показывает системные метрики слева от профиля в глобальной шапке', async () => {
    const user = userEvent.setup();
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const sidebar = screen.getByRole('navigation').closest('aside');
    const headerUtilities = screen.getByRole('group', { name: 'Системные и пользовательские действия' });
    const accountTrigger = screen.getByRole('button', { name: 'Меню пользователя' });
    const metricsTrigger = document.querySelector('[data-app-header-utility="system-metrics"]');

    expect(sidebar?.contains(accountTrigger)).toBe(false);
    expect(sidebar?.contains(metricsTrigger)).toBe(false);
    expect(headerUtilities.contains(metricsTrigger)).toBe(true);
    expect(headerUtilities.contains(accountTrigger)).toBe(true);
    expect(headerUtilities.children[0]?.contains(metricsTrigger)).toBe(true);
    expect(headerUtilities.children[1]?.contains(accountTrigger)).toBe(true);

    await user.click(accountTrigger);

    expect(screen.queryByText('QA Lead')).not.toBeNull();
    expect(screen.queryByText('qa.lead@example.test')).not.toBeNull();
  });

  it('не показывает удалённый раздел QA-помощника', () => {
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    expect(screen.queryByRole('button', { name: 'QA-помощник' })).toBeNull();
  });

  it('открывает группу основного меню по стандартному click', () => {
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const metricsButton = screen.getByRole('button', { name: 'Метрики' });
    expect(metricsButton.getAttribute('aria-controls')).toBeNull();
    fireEvent.click(metricsButton);

    expect(metricsButton.getAttribute('aria-controls')).toBe('metrics-items');
    expect(document.getElementById('metrics-items')).not.toBeNull();
  });

  it('не сворачивает панель обратно после долгого зажатия кнопки логотипа', () => {
    vi.useFakeTimers();

    try {
      render(
        <RouterProvider>
          <RootSidebar />
        </RouterProvider>
      );

      const collapseButton = screen.getByRole('button', { name: 'Свернуть панель' });

      fireEvent.pointerDown(collapseButton, { pointerType: 'mouse', button: 0 });

      expect(useSidebarStore.getState().isCollapsed).toBe(true);

      vi.advanceTimersByTime(1500);
      fireEvent.pointerUp(collapseButton, { pointerType: 'mouse', button: 0 });
      fireEvent.click(collapseButton);

      expect(useSidebarStore.getState().isCollapsed).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('переходит по пункту меню один раз после долгого зажатия', () => {
    vi.useFakeTimers();

    try {
      render(
        <RouterProvider>
          <RootSidebar />
        </RouterProvider>
      );

      const issuesButton = screen.getByRole('button', { name: 'Задачи' });

      fireEvent.pointerDown(issuesButton, { pointerType: 'mouse', button: 0 });

      expect(window.location.pathname).toBe('/issues');

      vi.advanceTimersByTime(1500);
      fireEvent.pointerUp(issuesButton, { pointerType: 'mouse', button: 0 });
      fireEvent.click(issuesButton);

      expect(window.location.pathname).toBe('/issues');
    } finally {
      vi.useRealTimers();
    }
  });

  it('не показывает настройки отдельным пунктом основного меню', () => {
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const nav = screen.getByRole('navigation');

    expect(within(nav).queryByRole('button', { name: 'Настройки' })).toBeNull();
  });

  it('оставляет страницы тестирования ИИ-агентов в отдельной группе бокового меню', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    await user.click(screen.getByRole('button', { name: /Метрики/i }));
    await user.click(screen.getByRole('button', { name: /Тестирование агентов/i }));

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
    expect(within(metricsItems as HTMLElement).getByText('Стоимость и скорость')).toBeTruthy();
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

  it('marks the design system as the active global section', () => {
    window.history.pushState({}, '', '/design-system');

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    expect(screen.getByRole('button', { name: 'Дизайн-система' }).getAttribute('aria-current')).toBe('page');
  });
});
