import {
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import {
  project,
  renderPage,
} from './PushQualityPage.testHarness';

describe('PushQualityPage navigation shell', () => {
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
    const tabList = within(sectionNav).getByRole('tablist');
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
    const uploadButton = screen.getByRole('button', {
      name: 'Загрузить файлы',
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
    const rootBreadcrumb = within(breadcrumbs).getByRole('button', {
      name: 'Аудит push-контента',
    });
    const auditsBreadcrumb = within(breadcrumbs).getByRole('button', {
      name: 'Аудиты',
      current: 'page',
    });

    expect(container.querySelector(
      '[data-push-quality-page][data-history-view="true"]',
    )).toBeTruthy();
    expect(within(tabList).getAllByRole('tab')).toHaveLength(8);
    expect(within(tabList).queryByRole('tab', {
      name: 'Шаблоны проверок',
    })).toBeNull();
    expect(overviewTab.compareDocumentPosition(auditsTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(referencesTab.compareDocumentPosition(dictionariesTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(evaluatorsTab.compareDocumentPosition(datasetsTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(datasetsTab.compareDocumentPosition(referencesTab)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(profilesTab.getAttribute('aria-selected')).toBe('false');
    expect(evaluatorsTab.getAttribute('aria-selected')).toBe('false');
    expect(auditsTab.getAttribute('aria-selected')).toBe('true');
    expect(auditsTab.getAttribute('data-state')).toBe('active');
    expect(document.querySelector('[data-app-page-header]')?.contains(sectionNav))
      .toBe(false);
    expect(within(pageHeader).getAllByRole('button')).toEqual([
      sidebarToggle,
      rootBreadcrumb,
      auditsBreadcrumb,
    ]);
    expect(rootBreadcrumb.getAttribute('aria-current')).toBeNull();
    expect(rootBreadcrumb.compareDocumentPosition(auditsBreadcrumb)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(pageHeader).queryAllByRole('link')).toHaveLength(0);
    expect(
      sectionNav.compareDocumentPosition(historyHeading)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);
    expect(navigationRow?.getAttribute('data-push-quality-navigation-row'))
      .toBe('true');
    expect(navigationRow?.contains(sidebarToggle)).toBe(false);
    expect(navigationRow?.contains(uploadButton)).toBe(true);
    expect(uploadButton.querySelector('svg.lucide-upload')).toBeTruthy();
    expect(
      sectionNav.compareDocumentPosition(uploadButton)
      & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);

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
});
