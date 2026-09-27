import {
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  draft,
  getPushApi,
  project,
  renderPage,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage navigation shell', () => {
  beforeEach(() => {
    window.localStorage.clear();
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    document.getElementById('tooltip-root')?.remove();
  });

  it('renders shared section tabs above the table and keeps project context', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`,
    );
    const { container } = renderPage();
    const historyHeading = await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    });
    const sectionNav = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    const mobileNavigationSelect = screen.getByRole('combobox', {
      name: 'Разделы аудита push-контента',
    }) as HTMLSelectElement;
    expect(mobileNavigationSelect.value).toBe('audits');
    expect(mobileNavigationSelect.closest(
      '[data-mobile-section-navigation="true"]',
    )).not.toBeNull();
    const tabList = within(sectionNav).getByRole('tablist');
    const navigationScroller = sectionNav.querySelector(
      '[data-toggle-group-nav-scroller="true"]',
    );
    const overviewTab = within(tabList).getByRole('tab', { name: 'Обзор' });
    const auditsTab = within(tabList).getByRole('tab', { name: 'Аудиты' });
    const profilesTab = within(tabList).getByRole('tab', {
      name: 'Профили проверки',
    });
    const evaluatorsTab = within(tabList).getByRole('tab', {
      name: 'Проверки',
    });
    const datasetsTab = within(tabList).getByRole('tab', {
      name: 'Датасеты',
    });
    const referencesTab = within(tabList).getByRole('tab', {
      name: 'Источники истины',
    });
    const dictionariesTab = within(tabList).getByRole('tab', {
      name: 'Справочники',
    });
    const newAuditButton = screen.getByRole('button', {
      name: 'Новый аудит',
    });
    const navigationRow = sectionNav.parentElement;
    const pageHeader = document.querySelector(
      '[data-app-page-header="true"]',
    ) as HTMLElement;
    const sidebarToggle = screen.getByRole('button', {
      name: /список проектов/,
    });
    const breadcrumbs = within(pageHeader).getByRole('navigation', {
      name: 'Хлебные крошки',
    });
    const rootBreadcrumb = within(breadcrumbs).getByRole('link', {
      name: 'Аудит push-контента',
    });
    const auditsBreadcrumb = within(breadcrumbs).getByRole('link', {
      name: 'Аудиты',
      current: 'page',
    });

    expect(container.querySelector(
      '[data-push-quality-page][data-history-view="true"]',
    )).toBeTruthy();
    expect(within(tabList).getAllByRole('tab')).toHaveLength(8);
    expect(sectionNav.getAttribute('data-toggle-group-nav')).toBe('true');
    expect(navigationScroller).not.toBeNull();
    expect(sectionNav.querySelector('[aria-hidden="true"]')).not.toBeNull();
    expect(within(tabList).queryByRole('tab', {
      name: 'Шаблоны проверок',
    })).toBeNull();
    [
      'Диспетчерская',
      'Исследование',
      'Динамика групп',
      'Эффективность',
      'Стабильность',
      'Переходы качества',
      'Здоровье проверок',
      'Доверие к score',
      'Матрица проверок',
      'Связанные проблемы',
    ].forEach((label) => {
      expect(within(tabList).queryByRole('tab', { name: label })).toBeNull();
    });
    expect(overviewTab.compareDocumentPosition(auditsTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(evaluatorsTab.compareDocumentPosition(dictionariesTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(dictionariesTab.compareDocumentPosition(datasetsTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(datasetsTab.compareDocumentPosition(referencesTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(profilesTab.getAttribute('aria-selected')).toBe('false');
    expect(evaluatorsTab.getAttribute('aria-selected')).toBe('false');
    expect(auditsTab.getAttribute('aria-selected')).toBe('true');
    expect(auditsTab.getAttribute('data-state')).toBe('active');
    expect(document.querySelector('[data-app-page-header]')?.contains(sectionNav))
      .toBe(false);
    expect(within(pageHeader).getAllByRole('button')).toEqual([sidebarToggle]);
    expect(rootBreadcrumb.getAttribute('aria-current')).toBeNull();
    expect(rootBreadcrumb.getAttribute('href')).toContain(
      '/ai-agent-testing/push-quality?projectId=',
    );
    expect(auditsBreadcrumb.getAttribute('href')).toContain(
      '/ai-agent-testing/push-quality/audits?projectId=',
    );
    expect(rootBreadcrumb.compareDocumentPosition(auditsBreadcrumb)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(pageHeader).getAllByRole('link')).toHaveLength(2);
    expect(
      sectionNav.compareDocumentPosition(historyHeading)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);
    expect(navigationRow?.getAttribute('data-push-quality-navigation-row'))
      .toBe('true');
    expect(navigationRow?.contains(sidebarToggle)).toBe(false);
    expect(navigationRow?.contains(newAuditButton)).toBe(true);
    expect(newAuditButton.querySelector('svg.lucide-plus')).toBeTruthy();
    expect(
      sectionNav.compareDocumentPosition(newAuditButton)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);

    fireEvent.contextMenu(overviewTab);
    const overviewMenu = screen.getByRole('dialog', {
      name: 'Разделы обзора',
    });
    expect(within(overviewMenu).getAllByRole('radio')).toHaveLength(13);
    expect(within(overviewMenu).getByRole('radio', {
      name: 'Обзор',
    })).toBeTruthy();
    expect(within(overviewMenu).getByRole('radio', {
      name: 'Диспетчерская',
    })).toBeTruthy();
    expect(within(overviewMenu).getByRole('radio', {
      name: 'Исследование',
    })).toBeTruthy();
    expect(within(overviewMenu).getByRole('radio', {
      name: 'Матрица проверок',
    })).toBeTruthy();
    expect(within(overviewMenu).getByRole('radio', {
      name: 'Связанные проблемы',
    })).toBeTruthy();
    expect(within(overviewMenu).getByRole('radio', {
      name: 'Переходы качества',
    })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(screen.queryByRole('dialog', {
      name: 'Разделы обзора',
    })).toBeNull();

    fireEvent.keyDown(overviewTab, { key: 'F10', shiftKey: true });
    expect(screen.getByRole('dialog', {
      name: 'Разделы обзора',
    })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });

    fireEvent.click(overviewTab);
    await waitFor(() => {
      expect(window.location.pathname).toBe('/ai-agent-testing/push-quality');
      expect(new URLSearchParams(window.location.search).get('projectId'))
        .toBe(project.id);
    });

    fireEvent.click(referencesTab);
    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality/references',
      );
      expect(new URLSearchParams(window.location.search).get('projectId'))
        .toBe(project.id);
    });
  });

  it('keeps only the selected-file navigation and its start action on an uploaded draft', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/${draft.runId}?projectId=${project.id}`,
    );
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(draft);

    renderPage(draft.runId);

    const fileNavigation = await screen.findByRole('navigation', {
      name: 'Разделы выбранного файла',
    });

    expect(screen.queryByRole('navigation', {
      name: 'Разделы аудита push-контента',
    })).toBeNull();
    expect(within(fileNavigation).getAllByRole('link').map(link => (
      link.textContent?.trim()
    ))).toEqual(['Обзор']);
    const startAction = screen.getByRole('button', {
      name: 'Запустить аудит',
    });
    expect(startAction.closest(
      '[data-push-quality-file-context-navigation="true"]',
    )).toBe(fileNavigation.parentElement);
  });

  it('opens an overview destination from the shared option layer', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`
        + '&windowDays=7&compare=prevPeriod',
    );
    renderPage();
    await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    });

    const overviewTab = screen.getByRole('tab', { name: 'Обзор' });
    fireEvent.contextMenu(overviewTab);
    fireEvent.click(screen.getByRole('radio', { name: 'Диспетчерская' }));

    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality/control-room',
      );
      const parameters = new URLSearchParams(window.location.search);
      expect(parameters.get('projectId')).toBe(project.id);
      expect(parameters.get('windowDays')).toBe('7');
      expect(parameters.get('compare')).toBe('prevPeriod');
    });
    expect(screen.getByRole('tab', { name: 'Диспетчерская' })).toBeTruthy();
    expect(window.localStorage.getItem(
      `push-quality-overview-section:${project.id}`,
    )).toBe('control-room');
    expect(screen.queryByRole('dialog', {
      name: 'Разделы обзора',
    })).toBeNull();

    fireEvent.click(screen.getByRole('tab', { name: 'Аудиты' }));
    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality/audits',
      );
    });
    const rememberedOverviewTab = screen.getByRole('tab', {
      name: 'Диспетчерская',
    });
    fireEvent.contextMenu(rememberedOverviewTab);
    fireEvent.click(screen.getByRole('radio', { name: 'Обзор' }));
    await waitFor(() => {
      expect(window.location.pathname).toBe('/ai-agent-testing/push-quality');
      expect(screen.getByRole('tab', { name: 'Обзор' })).toBeTruthy();
    });
    expect(window.localStorage.getItem(
      `push-quality-overview-section:${project.id}`,
    )).toBe('overview');
  });

  it('opens the project-scoped investigation workspace', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`
        + '&windowDays=90&runScope=batch&metric=delta',
    );
    renderPage();
    await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    });

    fireEvent.contextMenu(screen.getByRole('tab', { name: 'Обзор' }));
    fireEvent.click(screen.getByRole('radio', { name: 'Исследование' }));

    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality/investigation',
      );
      const parameters = new URLSearchParams(window.location.search);
      expect(parameters.get('projectId')).toBe(project.id);
      expect(parameters.get('windowDays')).toBe('90');
      expect(parameters.get('runScope')).toBe('batch');
      expect(parameters.get('metric')).toBe('delta');
    });
    expect(window.localStorage.getItem(
      `push-quality-overview-section:${project.id}`,
    )).toBe('investigation');
  });

  it('restores the project overview destination after remounting', async () => {
    window.localStorage.setItem(
      `push-quality-overview-section:${project.id}`,
      'matrix',
    );
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/audits?projectId=${project.id}`,
    );
    renderPage();
    await screen.findByRole('heading', {
      name: 'Ранее проверенные файлы',
    });

    const rememberedOverviewTab = screen.getByRole('tab', {
      name: 'Матрица проверок',
    });
    expect(rememberedOverviewTab.getAttribute('href')).toContain(
      '/ai-agent-testing/push-quality/check-matrix',
    );

    fireEvent.click(rememberedOverviewTab);
    await waitFor(() => {
      expect(window.location.pathname).toBe(
        '/ai-agent-testing/push-quality/check-matrix',
      );
    });
  });
});
