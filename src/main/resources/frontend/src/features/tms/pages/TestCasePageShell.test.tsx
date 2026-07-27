import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { PageHeader } from '../components/shared/PageHeader';
import { TestCaseSkeleton } from '../components/shared/TestCaseSkeleton';
import { TestCasePageShell } from './TestCasePageShell';

describe('TestCasePageShell', () => {
  it('places the compact editor header above the project list and content', () => {
    const { container } = render(
      <TestCasePageShell
        header={<PageHeader title="Редактирование теста" />}
        sidebar={<aside data-testid="project-list">Проекты</aside>}
      >
        <main data-testid="test-case-editor">Редактор</main>
      </TestCasePageShell>,
    );

    const shell = container.querySelector<HTMLElement>('[data-sidebar-layout-shell="true"]');
    const workspace = container.querySelector<HTMLElement>('[data-sidebar-layout-workspace="true"]');
    const content = container.querySelector<HTMLElement>('[data-sidebar-layout-content="true"]');
    const heading = screen.getByRole('heading', { level: 1, name: 'Редактирование теста' });
    const header = heading.closest<HTMLElement>('[data-app-page-header="true"]');
    const sidebar = screen.getByTestId('project-list');

    expect(header?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header?.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(heading.getAttribute('data-app-page-header-title')).toBe('true');
    expect(shell?.firstElementChild).toBe(header);
    expect(header?.nextElementSibling).toBe(workspace);
    expect(workspace?.firstElementChild).toBe(sidebar);
    expect(sidebar.nextElementSibling).toBe(content);
    expect(content?.firstElementChild).toBe(screen.getByTestId('test-case-editor'));
  });

  it('keeps the loading header in the same global slot contract', () => {
    const { container } = render(
      <TestCasePageShell
        header={<TestCaseSkeleton part="header" />}
        sidebar={<aside data-testid="loading-project-list">Проекты</aside>}
      >
        <TestCaseSkeleton part="content" />
      </TestCasePageShell>,
    );

    const header = container.querySelector<HTMLElement>('[data-app-page-header="true"]');
    const workspace = container.querySelector<HTMLElement>('[data-sidebar-layout-workspace="true"]');

    expect(header?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header?.querySelector('[data-app-page-header-title="true"]')).toBeTruthy();
    expect(header?.querySelector('[data-app-page-header-actions="true"]')).toBeTruthy();
    expect(header?.nextElementSibling).toBe(workspace);
    expect(workspace?.firstElementChild).toBe(screen.getByTestId('loading-project-list'));
    expect(container.querySelectorAll('[data-app-page-header="true"]')).toHaveLength(1);
  });
});
