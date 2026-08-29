import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SidebarLayoutShell } from './SidebarLayoutShell';
import { SidebarToggleButton } from './SidebarToggleButton';
import { SIDEBAR_VISIBILITY_STORAGE_PREFIX } from './usePersistentSidebarVisibility';

const originalInnerWidth = window.innerWidth;
const setViewportWidth = (width: number) => {
  Object.defineProperty(window, 'innerWidth', {
    configurable: true,
    value: width,
  });
  fireEvent(window, new Event('resize'));
};

afterEach(() => {
  cleanup();
  window.localStorage.clear();
  setViewportWidth(originalInnerWidth);
});

describe('SidebarLayoutShell', () => {
  it('places the header before a workspace containing the sidebar before the content', () => {
    const { container } = render(
      <SidebarLayoutShell
        header={<header data-testid="page-header">Header</header>}
        sidebar={<aside data-testid="page-sidebar">Sidebar</aside>}
        persistenceKey="layout-order"
      >
        <main data-testid="page-main">Content</main>
      </SidebarLayoutShell>,
    );

    const shell = container.querySelector<HTMLElement>('[data-sidebar-layout-shell="true"]');
    const workspace = container.querySelector<HTMLElement>('[data-sidebar-layout-workspace="true"]');
    const content = container.querySelector<HTMLElement>('[data-sidebar-layout-content="true"]');
    const header = screen.getByTestId('page-header');
    const sidebar = screen.getByTestId('page-sidebar');
    const main = screen.getByTestId('page-main');

    expect(shell).not.toBeNull();
    expect(workspace).not.toBeNull();
    expect(content).not.toBeNull();
    expect(shell?.firstElementChild).toBe(header);
    expect(header.nextElementSibling).toBe(workspace);
    expect(workspace?.firstElementChild).toBe(sidebar);
    expect(sidebar.nextElementSibling).toBe(content);
    expect(content?.firstElementChild).toBe(main);
  });

  it('passes custom classes and root div attributes without replacing layout attributes', () => {
    const handleDragEnter = vi.fn();
    const handleContentClick = vi.fn();
    const { container } = render(
      <SidebarLayoutShell
        id="sidebar-page"
        aria-label="Sidebar page"
        data-sidebar-layout-shell="overridden"
        className="custom-shell"
        workspaceClassName="custom-workspace"
        contentClassName="custom-content"
        contentProps={{
          'data-knowledge-transition-content': 'true',
          'data-sidebar-layout-content': 'overridden',
          onClick: handleContentClick,
        }}
        onDragEnter={handleDragEnter}
        header={<header>Header</header>}
        sidebar={<aside>Sidebar</aside>}
        persistenceKey="custom-attributes"
      >
        Content
      </SidebarLayoutShell>,
    );

    const shell = container.querySelector<HTMLElement>('[data-sidebar-layout-shell="true"]');
    const workspace = container.querySelector<HTMLElement>('[data-sidebar-layout-workspace="true"]');
    const content = container.querySelector<HTMLElement>('[data-sidebar-layout-content="true"]');

    expect(shell?.id).toBe('sidebar-page');
    expect(shell?.getAttribute('aria-label')).toBe('Sidebar page');
    expect(shell?.classList.contains('custom-shell')).toBe(true);
    expect(workspace?.classList.contains('custom-workspace')).toBe(true);
    expect(content?.classList.contains('custom-content')).toBe(true);
    expect(content?.getAttribute('data-knowledge-transition-content')).toBe('true');

    fireEvent.dragEnter(shell!);
    expect(handleDragEnter).toHaveBeenCalledTimes(1);
    fireEvent.click(content!);
    expect(handleContentClick).toHaveBeenCalledTimes(1);
  });

  it('keeps the sidebar mounted while the shared header button hides and shows it', () => {
    const { container } = render(
      <SidebarLayoutShell
        header={(
          <header>
            <SidebarToggleButton sidebarLabel="список проектов" />
          </header>
        )}
        sidebar={<aside data-testid="toggle-sidebar">Sidebar</aside>}
        persistenceKey="toggle-project-list"
      >
        <main>Content</main>
      </SidebarLayoutShell>,
    );

    const shell = container.querySelector<HTMLElement>('[data-sidebar-layout-shell="true"]');
    const sidebar = screen.getByTestId('toggle-sidebar');
    const hideButton = screen.getByRole('button', { name: 'Скрыть список проектов' });

    expect(shell?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('true');
    expect(hideButton.getAttribute('aria-expanded')).toBe('true');

    fireEvent.click(hideButton);

    expect(shell?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('false');
    expect(sidebar.isConnected).toBe(true);
    const showButton = screen.getByRole('button', { name: 'Показать список проектов' });
    expect(showButton.getAttribute('aria-expanded')).toBe('false');

    fireEvent.click(showButton);

    expect(shell?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('true');
    expect(screen.getByRole('button', { name: 'Скрыть список проектов' })).toBeTruthy();
  });

  it('restores visibility for the same page without affecting another page', () => {
    const renderShell = (persistenceKey: string) => render(
      <SidebarLayoutShell
        header={(
          <header>
            <SidebarToggleButton sidebarLabel="список" />
          </header>
        )}
        sidebar={<aside>Sidebar</aside>}
        persistenceKey={persistenceKey}
      >
        <main>Content</main>
      </SidebarLayoutShell>,
    );

    const firstRender = renderShell('knowledge-tree');
    fireEvent.click(screen.getByRole('button', { name: 'Скрыть список' }));

    expect(window.localStorage.getItem(
      `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}knowledge-tree`,
    )).toBe('false');

    firstRender.unmount();
    const restoredRender = renderShell('knowledge-tree');

    expect(screen.getByRole('button', { name: 'Показать список' })).toBeTruthy();
    expect(
      restoredRender.container
        .querySelector('[data-sidebar-layout-shell="true"]')
        ?.getAttribute('data-sidebar-layout-sidebar-visible'),
    ).toBe('false');

    restoredRender.unmount();
    const independentRender = renderShell('issues-project-list');

    expect(screen.getByRole('button', { name: 'Скрыть список' })).toBeTruthy();
    expect(
      independentRender.container
        .querySelector('[data-sidebar-layout-shell="true"]')
        ?.getAttribute('data-sidebar-layout-sidebar-visible'),
    ).toBe('true');
  });

  it('synchronizes visibility changes from another browser tab', () => {
    const persistenceKey = 'shared-project-list';
    const storageKey = `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}${persistenceKey}`;
    const { container } = render(
      <SidebarLayoutShell
        header={(
          <header>
            <SidebarToggleButton sidebarLabel="список проектов" />
          </header>
        )}
        sidebar={<aside>Sidebar</aside>}
        persistenceKey={persistenceKey}
      >
        <main>Content</main>
      </SidebarLayoutShell>,
    );

    fireEvent(window, new StorageEvent('storage', {
      key: storageKey,
      newValue: 'false',
      oldValue: 'true',
    }));

    expect(container.querySelector('[data-sidebar-layout-shell="true"]')
      ?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('false');
    expect(screen.getByRole('button', {
      name: 'Показать список проектов',
    })).toBeTruthy();

    fireEvent(window, new StorageEvent('storage', {
      key: storageKey,
      newValue: 'true',
      oldValue: 'false',
    }));

    expect(container.querySelector('[data-sidebar-layout-shell="true"]')
      ?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('true');
    expect(screen.getByRole('button', {
      name: 'Скрыть список проектов',
    })).toBeTruthy();
  });

  it('uses transient content-first visibility on compact screens', async () => {
    setViewportWidth(390);
    const renderShell = (resetKey: string) => (
      <SidebarLayoutShell
        header={(
          <header>
            <SidebarToggleButton sidebarLabel="список проектов" />
          </header>
        )}
        sidebar={<aside>Sidebar</aside>}
        persistenceKey="responsive-project-list"
        compactSidebarDefaultVisible={false}
        compactSidebarResetKey={resetKey}
      >
        <main>Content</main>
      </SidebarLayoutShell>
    );
    const view = render(renderShell('project-1'));
    const shell = () => view.container.querySelector<HTMLElement>(
      '[data-sidebar-layout-shell="true"]',
    );

    expect(shell()?.getAttribute('data-sidebar-layout-compact')).toBe('true');
    expect(shell()?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('false');
    fireEvent.click(screen.getByRole('button', { name: 'Показать список проектов' }));
    expect(shell()?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('true');
    expect(window.localStorage.getItem(
      `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}responsive-project-list`,
    )).toBeNull();

    view.rerender(renderShell('project-2'));
    await waitFor(() => expect(
      shell()?.getAttribute('data-sidebar-layout-sidebar-visible'),
    ).toBe('false'));

    setViewportWidth(1200);
    await waitFor(() => expect(shell()?.getAttribute('data-sidebar-layout-compact'))
      .toBe('false'));
    expect(shell()?.getAttribute('data-sidebar-layout-sidebar-visible')).toBe('true');
  });
});
