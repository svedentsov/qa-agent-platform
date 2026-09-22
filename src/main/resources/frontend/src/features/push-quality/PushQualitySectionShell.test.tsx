import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';
import { SIDEBAR_VISIBILITY_STORAGE_PREFIX } from '../../components/containers/usePersistentSidebarVisibility';
import tooltipStyles from '../../components/shared/tooltip.module.css';
import { RouterProvider } from '../../hooks/useRouter';
import {
  PUSH_QUALITY_PROJECT_LIST_DEFAULT_VISIBLE,
  PUSH_QUALITY_PROJECT_LIST_PERSISTENCE_KEY,
  PushQualitySectionShell,
  removeOrphanedRechartsMeasurement,
  type PushQualitySection,
  type PushQualitySectionShellProps,
} from './PushQualitySectionShell';

vi.mock('../tms/components/ProjectListSidebar', () => ({
  ProjectListSidebar: () => (
    <aside data-testid="push-quality-project-list">Проекты</aside>
  ),
}));

vi.mock('../tms/components/ProjectPanel', () => ({
  ProjectPanel: () => null,
}));

const renderShell = (
  layout: 'standard' | 'detail-first',
  activeSection: PushQualitySection = 'profiles',
  children: ReactNode = <main>Содержимое раздела</main>,
  shellProps: Partial<Pick<
    PushQualitySectionShellProps,
    'title' | 'breadcrumbFileName' | 'breadcrumbFileHref'
      | 'breadcrumbTitleMeta' | 'breadcrumbTitleTooltip'
      | 'breadcrumbTitleAction'
      | 'breadcrumbTitleMetaAction'
  >> = {},
) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider>
        <PushQualitySectionShell
          activeSection={activeSection}
          layout={layout}
          projectId="project-1"
          onProjectChange={vi.fn()}
          {...shellProps}
        >
          {children}
        </PushQualitySectionShell>
      </RouterProvider>
    </QueryClientProvider>,
  );
};

const getShell = (container: HTMLElement) => (
  container.querySelector<HTMLElement>('[data-push-quality-section-shell="true"]')
);

beforeEach(() => {
  const tooltipRoot = document.createElement('div');
  tooltipRoot.id = 'tooltip-root';
  document.body.append(tooltipRoot);
});

afterEach(() => {
  cleanup();
  document.getElementById('tooltip-root')?.remove();
  window.localStorage.clear();
  window.history.replaceState({}, '', '/');
});

describe('PushQualitySectionShell project list preference', () => {
  it('uses one persistence key and one default across layouts', () => {
    expect(PUSH_QUALITY_PROJECT_LIST_DEFAULT_VISIBLE).toBe(true);

    const detailRender = renderShell('detail-first', 'evaluators');
    const detailShell = getShell(detailRender.container);

    expect(detailShell?.getAttribute('data-push-quality-focus-appearance'))
      .toBe('quiet');
    expect(detailShell?.getAttribute('data-push-quality-navigation-state'))
      .toBe('ready');
    expect(detailShell?.getAttribute('data-push-quality-route'))
      .toBe('/chat');
    expect(detailShell?.getAttribute('data-push-quality-project-id'))
      .toBe('project-1');
    expect(detailShell?.getAttribute('data-sidebar-layout-persistence-key'))
      .toBe(PUSH_QUALITY_PROJECT_LIST_PERSISTENCE_KEY);
    expect(detailShell?.getAttribute('data-sidebar-layout-sidebar-visible'))
      .toBe('true');
    expect(screen.getByRole('button', {
      name: 'Скрыть список проектов',
    })).toBeTruthy();

    detailRender.unmount();
    const standardRender = renderShell('standard', 'audits');
    const standardShell = getShell(standardRender.container);

    expect(standardShell?.getAttribute('data-sidebar-layout-persistence-key'))
      .toBe(PUSH_QUALITY_PROJECT_LIST_PERSISTENCE_KEY);
    expect(standardShell?.getAttribute('data-sidebar-layout-sidebar-visible'))
      .toBe('true');
  });

  it('keeps the selected value when moving between pages and subpages', () => {
    const storageKey = `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}${
      PUSH_QUALITY_PROJECT_LIST_PERSISTENCE_KEY
    }`;
    const standardRender = renderShell('standard', 'profiles');

    fireEvent.click(screen.getByRole('button', {
      name: 'Скрыть список проектов',
    }));
    expect(window.localStorage.getItem(storageKey)).toBe('false');
    standardRender.unmount();

    const detailRender = renderShell('detail-first', 'profiles');
    expect(getShell(detailRender.container)
      ?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('false');
    expect(screen.getByRole('button', {
      name: 'Показать список проектов',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Показать список проектов',
    }));
    expect(window.localStorage.getItem(storageKey)).toBe('true');
    detailRender.unmount();

    const returnRender = renderShell('standard', 'overview');
    expect(getShell(returnRender.container)
      ?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('true');
    expect(screen.getByRole('button', {
      name: 'Скрыть список проектов',
    })).toBeTruthy();
  });
});

describe('PushQualitySectionShell breadcrumbs', () => {
  it.each([
    ['Возрастная маркировка', '(проверка)'],
    ['Время для Exponenta 💪', '(строка)'],
  ])('keeps %s clickable and %s outside the link', (title, metadata) => {
    renderShell(
      'detail-first',
      'audits',
      <main>Содержимое проверки</main>,
      {
        title,
        breadcrumbFileName: 'Push-Sber-01.07.audit.csv',
        breadcrumbFileHref: '/ai-agent-testing/push-quality/run-1',
        breadcrumbTitleMeta: metadata,
      },
    );

    const breadcrumbs = screen.getByRole('navigation', {
      name: 'Хлебные крошки',
    });
    const currentPage = within(breadcrumbs).getByRole('link', {
      name: title,
    });
    const meta = breadcrumbs.querySelector<HTMLElement>(
      '[data-push-quality-breadcrumb-title-meta="true"]',
    );

    expect(currentPage.getAttribute('aria-current')).toBe('page');
    expect(currentPage.textContent).toBe(title);
    expect(meta?.textContent).toBe(metadata);
    expect(meta?.className).toContain('breadcrumbTitleMeta');
    expect(currentPage.contains(meta)).toBe(false);
    expect(meta?.closest('a')).toBeNull();
  });

  it('shows token-style details when the current breadcrumb is hovered', async () => {
    renderShell(
      'detail-first',
      'audits',
      <main>Содержимое строки</main>,
      {
        title: 'Сладкая минутка 🍦',
        breadcrumbFileName: 'Push-Sber-01.07.audit.csv',
        breadcrumbFileHref: '/ai-agent-testing/push-quality/run-1',
        breadcrumbTitleMeta: '(строка)',
        breadcrumbTitleTooltip: (
          <div>
            <strong>Пуш-сообщение</strong>
            <span>Мороженое и шоколад привезём</span>
          </div>
        ),
      },
    );

    const titleLink = screen.getByRole('link', {
      name: 'Сладкая минутка 🍦',
    });
    const tooltip = screen.getAllByRole('tooltip', { hidden: true }).find(
      item => item.classList.contains(tooltipStyles.tooltipBody),
    );
    expect(tooltip).toBeTruthy();
    fireEvent.mouseEnter(titleLink.parentElement!);

    await waitFor(() => {
      expect(tooltip?.getAttribute('aria-hidden')).toBe('false');
      expect(tooltip?.classList.contains(tooltipStyles.tooltipBody)).toBe(true);
    });
    expect(within(tooltip!).getByText('Пуш-сообщение')).toBeTruthy();
    expect(within(tooltip!).getByText('Мороженое и шоколад привезём')).toBeTruthy();
  });

  it('exposes the current breadcrumb title as a semantic action when requested', () => {
    const onClick = vi.fn();
    renderShell(
      'detail-first',
      'audits',
      <main>Содержимое строки</main>,
      {
        title: 'Сладкая минутка 🍦',
        breadcrumbFileName: 'Push-Sber-01.07.audit.csv',
        breadcrumbFileHref: '/ai-agent-testing/push-quality/run-1',
        breadcrumbTitleMeta: '(строка)',
        breadcrumbTitleAction: {
          ariaLabel: 'Копировать заголовок пуша «Сладкая минутка 🍦»',
          onClick,
        },
      },
    );

    const breadcrumbs = screen.getByRole('navigation', {
      name: 'Хлебные крошки',
    });
    const titleAction = within(breadcrumbs).getByRole('button', {
      name: 'Копировать заголовок пуша «Сладкая минутка 🍦»',
    });
    const meta = breadcrumbs.querySelector<HTMLElement>(
      '[data-push-quality-breadcrumb-title-meta="true"]',
    );

    expect(titleAction.textContent).toBe('Сладкая минутка 🍦');
    expect(titleAction.getAttribute('title'))
      .toBe('Копировать заголовок пуша «Сладкая минутка 🍦»');
    expect(titleAction.getAttribute('data-push-quality-breadcrumb-title-action'))
      .toBe('true');
    expect(titleAction.getAttribute('aria-current')).toBe('page');
    expect(meta?.textContent).toBe('(строка)');
    expect(titleAction.contains(meta)).toBe(false);
    fireEvent.click(titleAction);
    expect(onClick).toHaveBeenCalledTimes(1);
  });

  it('exposes breadcrumb metadata as a dialog trigger when requested', () => {
    const onClick = vi.fn();
    renderShell(
      'detail-first',
      'audits',
      <main>Содержимое проверки</main>,
      {
        title: 'Безопасность юмора',
        breadcrumbFileName: 'Push-Sber-01.07.audit.csv',
        breadcrumbFileHref: '/ai-agent-testing/push-quality/run-1',
        breadcrumbTitleMeta: '(проверка)',
        breadcrumbTitleMetaAction: {
          ariaLabel: 'Открыть проверку «Безопасность юмора»',
          expanded: false,
          onClick,
        },
      },
    );

    const breadcrumbs = screen.getByRole('navigation', {
      name: 'Хлебные крошки',
    });
    const trigger = within(breadcrumbs).getByRole('button', {
      name: 'Открыть проверку «Безопасность юмора»',
    });

    expect(trigger.textContent).toBe('(проверка)');
    expect(trigger.getAttribute('aria-haspopup')).toBe('dialog');
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(trigger.closest('a')).toBeNull();
    fireEvent.click(trigger);
    expect(onClick).toHaveBeenCalledTimes(1);
  });
});

describe('PushQualitySectionShell route geometry', () => {
  it('keeps the same section tabs after navigating from overview to audits', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality?projectId=project-1',
    );
    renderShell('standard', 'overview');

    const navigation = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    const labels = within(navigation).getAllByRole('tab')
      .map(tab => tab.textContent);

    fireEvent.click(within(navigation).getByRole('tab', { name: 'Аудиты' }));
    await waitFor(() => {
      expect(window.location.pathname).toBe('/ai-agent-testing/push-quality/audits');
    });
    expect(within(navigation).getAllByRole('tab').map(tab => tab.textContent))
      .toEqual(labels);
  });

  it('places dictionaries immediately after evaluators in section navigation', () => {
    renderShell('standard', 'overview');

    const navigation = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    expect(within(navigation).getAllByRole('tab').map(tab => tab.textContent))
      .toEqual([
        'Обзор',
        'Аудиты',
        'Профили проверки',
        'Проверки',
        'Справочники',
        'Датасеты',
        'Источники истины',
        'Персонализация',
      ]);
  });

  it('keeps datasets in its canonical slot and marks the active route', () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/datasets?projectId=project-1',
    );
    renderShell('standard', 'datasets');

    const navigation = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    const datasets = within(navigation).getByRole('tab', { name: 'Датасеты' });

    expect(datasets.getAttribute('href'))
      .toBe('/ai-agent-testing/push-quality/datasets?projectId=project-1');
    expect(datasets.getAttribute('aria-current')).toBe('location');
  });

  it('routes vertical wheel movement past the navigation row without shifting its tabs', () => {
    const { container } = renderShell(
      'standard',
      'profiles',
      <main data-push-quality-scroll-container="true">Содержимое раздела</main>,
    );
    const navigationRow = container.querySelector<HTMLElement>(
      '[data-push-quality-navigation-row="true"]',
    )!;
    const navigationScroller = container.querySelector<HTMLElement>(
      '[data-toggle-group-nav-scroller="true"]',
    )!;
    const scrollHost = container.querySelector<HTMLElement>(
      '[data-push-quality-scroll-container="true"]',
    )!;
    let scrollTop = 700;

    Object.defineProperties(navigationScroller, {
      clientWidth: { configurable: true, value: 220 },
      scrollLeft: { configurable: true, value: 0, writable: true },
      scrollWidth: { configurable: true, value: 640 },
    });
    Object.defineProperties(scrollHost, {
      clientHeight: { configurable: true, value: 300 },
      scrollHeight: { configurable: true, value: 1000 },
      scrollTop: {
        configurable: true,
        get: () => scrollTop,
        set: value => { scrollTop = Number(value); },
      },
    });

    fireEvent.wheel(navigationScroller, { deltaY: -120 });

    expect(scrollHost.scrollTop).toBe(580);
    expect(navigationScroller.scrollLeft).toBe(0);
  });

  it('removes a stale Recharts measurement node outside chart routes', () => {
    const routeBody = document.createElement('div');
    const measurement = document.createElement('span');
    measurement.id = 'recharts_measurement_span';
    document.body.append(measurement);

    removeOrphanedRechartsMeasurement(routeBody);

    expect(document.getElementById('recharts_measurement_span')).toBeNull();
  });

  it('keeps the measurement node while a chart is mounted', () => {
    const routeBody = document.createElement('div');
    const chart = document.createElement('div');
    chart.className = 'recharts-wrapper';
    routeBody.append(chart);
    const measurement = document.createElement('span');
    measurement.id = 'recharts_measurement_span';
    document.body.append(measurement);

    removeOrphanedRechartsMeasurement(routeBody);

    expect(document.getElementById('recharts_measurement_span')).toBe(measurement);
    measurement.remove();
  });
});
